package main

import (
	"bytes"
	"context"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"log/slog"
	"net/http"
	"net/url"
	"strconv"
	"time"

	"github.com/redis/go-redis/v9"
	"github.com/twmb/franz-go/pkg/kgo"
	"go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/trace"
)

const (
	retryQueue = "integration:webhooks:retry" // sorted set: delivery → when to try next
	deadList   = "integration:webhooks:dead"  // the last 1000 that gave up, for a look by hand
)

// After a failed delivery, wait this long before each next try; after the last one, give up.
var backoff = []time.Duration{time.Minute, 5 * time.Minute, 30 * time.Minute, 2 * time.Hour, 6 * time.Hour}

// Webhooks sends ticket and conversation events to the company's webhook URL (platform settings → webhookUrl).
type Webhooks struct {
	dir    *Directory
	redis  *redis.Client
	secret []byte
	client *http.Client
	now    func() time.Time // tests replace the clock
}

// Delivery is one webhook call; it is also what waits in Redis for a retry.
type Delivery struct {
	Body    json.RawMessage `json:"body"`
	Attempt int             `json:"attempt"`
}

func webhookClient() *http.Client {
	// otelhttp: each delivery is a span, and the receiver gets our traceparent header.
	return &http.Client{Timeout: 10 * time.Second, Transport: otelhttp.NewTransport(http.DefaultTransport)}
}

// Follow reads the ticket and conversation events (consumer group "integration-webhooks") and delivers each one.
// A new installation starts at the end: history isn't replayed to a freshly set URL.
func (w *Webhooks) Follow(ctx context.Context, brokers []string) {
	client, err := kgo.NewClient(kgo.SeedBrokers(brokers...),
		kgo.ConsumerGroup("integration-webhooks"),
		kgo.ConsumeTopics("supportflow.tickets", "supportflow.conversations", "supportflow.ai-actions"),
		kgo.ConsumeResetOffset(kgo.NewOffset().AtEnd()),
		kgo.DisableAutoCommit(), // commit after delivering (or queueing the retry), never before
		kgo.MetadataMaxAge(30*time.Second))
	if err != nil {
		fail("kafka webhooks client", err)
	}
	defer client.Close()
	for ctx.Err() == nil {
		fetches := client.PollFetches(ctx)
		fetches.EachError(func(topic string, _ int32, err error) {
			if ctx.Err() == nil {
				slog.Warn("reading events for webhooks", "topic", topic, "error", err)
			}
		})
		fetches.EachRecord(func(r *kgo.Record) {
			if body, ok := webhookBody(r); ok {
				parent := otel.GetTextMapPropagator().Extract(ctx, recordHeaders{r})
				spanCtx, span := tracer.Start(parent, r.Topic+" process", trace.WithSpanKind(trace.SpanKindConsumer))
				w.deliverOrQueue(spanCtx, Delivery{Body: body})
				span.End()
			}
		})
		if err := client.CommitUncommittedOffsets(ctx); err != nil && ctx.Err() == nil {
			slog.Warn("committing webhook offsets", "error", err)
		}
	}
}

// webhookBody is what the receiver gets: {"id", "type", "data"}. Internal notes never leave SupportFlow.
func webhookBody(r *kgo.Record) (json.RawMessage, bool) {
	eventType := recordHeaders{r}.Get("eventType")
	var e struct {
		Internal bool `json:"internal"`
	}
	if eventType == "" || json.Unmarshal(r.Value, &e) != nil || e.Internal {
		return nil, false
	}
	body, _ := json.Marshal(map[string]any{
		"id":   fmt.Sprintf("%s-%d-%d", r.Topic, r.Partition, r.Offset), // the same event keeps its id on retries
		"type": eventType,
		"data": json.RawMessage(r.Value),
	})
	return body, true
}

func (w *Webhooks) deliverOrQueue(ctx context.Context, d Delivery) {
	target := w.dir.Setting("webhookUrl")
	if target == "" {
		return // no URL set: webhooks are simply off
	}
	err := w.deliver(ctx, target, d.Body)
	if err == nil {
		return
	}
	d.Attempt++
	if d.Attempt > len(backoff) {
		slog.WarnContext(ctx, "webhook given up", "attempts", d.Attempt, "error", err)
		item, _ := json.Marshal(d)
		w.redis.LPush(ctx, deadList, item)
		w.redis.LTrim(ctx, deadList, 0, 999)
		return
	}
	slog.InfoContext(ctx, "webhook failed, will retry", "attempt", d.Attempt, "in", backoff[d.Attempt-1], "error", err)
	item, _ := json.Marshal(d)
	due := w.clock().Add(backoff[d.Attempt-1])
	if err := w.redis.ZAdd(ctx, retryQueue, redis.Z{Score: float64(due.Unix()), Member: item}).Err(); err != nil {
		slog.ErrorContext(ctx, "webhook retry not stored: delivery lost", "error", err)
	}
}

// deliver POSTs the body, signed: X-SupportFlow-Signature = "sha256=" + hex(HMAC-SHA256(secret, timestamp + "." + body)).
// The receiver recomputes it with the shared secret and rejects old timestamps (replays).
func (w *Webhooks) deliver(ctx context.Context, target string, body []byte) error {
	if u, err := url.Parse(target); err != nil || (u.Scheme != "https" && u.Scheme != "http") {
		return fmt.Errorf("webhook URL must be http(s): %q", target)
	}
	timestamp := strconv.FormatInt(w.clock().Unix(), 10)
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, target, bytes.NewReader(body))
	if err != nil {
		return err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("User-Agent", "SupportFlow-Webhooks/1")
	req.Header.Set("X-SupportFlow-Timestamp", timestamp)
	req.Header.Set("X-SupportFlow-Signature", Sign(w.secret, timestamp, body))
	res, err := w.client.Do(req)
	if err != nil {
		return err
	}
	res.Body.Close()
	if res.StatusCode/100 != 2 {
		return fmt.Errorf("receiver answered %d", res.StatusCode)
	}
	return nil
}

func Sign(secret []byte, timestamp string, body []byte) string {
	mac := hmac.New(sha256.New, secret)
	mac.Write([]byte(timestamp + "."))
	mac.Write(body)
	return "sha256=" + hex.EncodeToString(mac.Sum(nil))
}

// RetryLoop tries the due deliveries every 15 s. ZRem decides who owns an item, so two copies of this service
// never send the same retry twice.
func (w *Webhooks) RetryLoop(ctx context.Context) {
	tick := time.NewTicker(15 * time.Second)
	defer tick.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-tick.C:
			w.RetryDue(ctx)
		}
	}
}

func (w *Webhooks) RetryDue(ctx context.Context) {
	due, err := w.redis.ZRangeByScore(ctx, retryQueue, &redis.ZRangeBy{
		Min: "-inf", Max: strconv.FormatInt(w.clock().Unix(), 10), Count: 100}).Result()
	if err != nil {
		slog.Warn("reading webhook retries", "error", err)
		return
	}
	for _, item := range due {
		var d Delivery
		if w.redis.ZRem(ctx, retryQueue, item).Val() == 1 && json.Unmarshal([]byte(item), &d) == nil {
			w.deliverOrQueue(ctx, d)
		}
	}
}

func (w *Webhooks) clock() time.Time {
	if w.now != nil {
		return w.now()
	}
	return time.Now()
}
