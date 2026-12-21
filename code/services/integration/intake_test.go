package main

// The service end to end, against a real Redis (Testcontainers) and an in-process Kafka broker (kfake speaks the
// real protocol). The Java side of these events is tested in system-tests (EmailIntakeTests).

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/redis/go-redis/v9"
	"github.com/testcontainers/testcontainers-go"
	tcredis "github.com/testcontainers/testcontainers-go/modules/redis"
	"github.com/twmb/franz-go/pkg/kfake"
	"github.com/twmb/franz-go/pkg/kgo"
)

const chris, priya = "c0000000-0000-0000-0000-000000000001", "a0000000-0000-0000-0000-000000000002"

func startRedis(t *testing.T) *redis.Client {
	testcontainers.SkipIfProviderIsNotHealthy(t)
	container, err := tcredis.Run(t.Context(), "docker.io/library/redis:8.6-alpine")
	testcontainers.CleanupContainer(t, container)
	if err != nil {
		t.Fatal(err)
	}
	address, _ := container.ConnectionString(t.Context())
	opts, _ := redis.ParseURL(address)
	return redis.NewClient(opts)
}

func TestEmailsBecomeTicketsAndRepliesOnceAndOnlyFromCustomers(t *testing.T) {
	ctx := t.Context()
	cluster, err := kfake.NewCluster(kfake.AllowAutoTopicCreation())
	if err != nil {
		t.Fatal(err)
	}
	defer cluster.Close()
	brokers := cluster.ListenAddrs()
	client, _ := kgo.NewClient(kgo.SeedBrokers(brokers...), kgo.AllowAutoTopicCreation(), kgo.ConsumeTopics(topic))
	defer client.Close()
	for id, user := range map[string]string{
		chris: `{"tenantId":"t1","userId":"` + chris + `","email":"Chris@Example.test","name":"Chris","role":"CUSTOMER"}`,
		priya: `{"tenantId":"t1","userId":"` + priya + `","email":"priya@example.test","name":"Priya","role":"AGENT"}`,
	} {
		client.ProduceSync(ctx, &kgo.Record{Topic: "supportflow.users", Key: []byte(id), Value: []byte(user)})
	}

	dir := NewDirectory()
	go dir.Follow(ctx, brokers)
	for deadline := time.Now().Add(20 * time.Second); !dir.Ready(); time.Sleep(100 * time.Millisecond) {
		if time.Now().After(deadline) {
			t.Fatal("directory never caught up")
		}
	}
	in := &Intake{dir: dir, redis: startRedis(t), kafka: client}

	email := func(from, subject, id, body string) []byte {
		return []byte("From: " + from + "\r\nSubject: " + subject + "\r\nMessage-Id: <" + id + "@mail.test>\r\n\r\n" + body)
	}
	for _, step := range []struct {
		raw  []byte
		want Outcome
	}{
		{email("Chris <chris@example.test>", "Card declined", "m1", "My card was declined twice."), NewTicket},
		{email("Chris <chris@example.test>", "Card declined", "m1", "My card was declined twice."), Duplicate},
		{email("priya@example.test", "Hi", "m2", "Staff don't write in"), UnknownSender},
		{email("stranger@evil.test", "Hi", "m3", "Who am I?"), UnknownSender},
		{email("chris@example.test", "Re: Card declined [#7]", "m4", "Still declined.\r\n\r\nOn Mon, SupportFlow wrote:\r\n> Sorry!"), Reply},
	} {
		if got, err := in.Accept(ctx, step.raw); err != nil || got != step.want {
			t.Fatalf("%s: got %q, %v; want %q", step.raw, got, err, step.want)
		}
	}

	poll, cancel := context.WithTimeout(ctx, 10*time.Second)
	defer cancel()
	var events []*kgo.Record
	for len(events) < 2 && poll.Err() == nil {
		client.PollFetches(poll).EachRecord(func(r *kgo.Record) { events = append(events, r) })
	}
	if len(events) != 2 {
		t.Fatalf("want 2 events, got %d", len(events))
	}
	var opened, replied map[string]any
	json.Unmarshal(events[0].Value, &opened)
	json.Unmarshal(events[1].Value, &replied)
	if got := (recordHeaders{events[0]}).Get("eventType"); got != "EmailTicketRequested" || opened["requesterId"] != chris ||
		opened["subject"] != "Card declined" || opened["body"] != "My card was declined twice." || opened["tenantId"] != "t1" {
		t.Errorf("new ticket: %s %v", got, opened)
	}
	if got := (recordHeaders{events[1]}).Get("eventType"); got != "EmailReplyReceived" || replied["authorId"] != chris ||
		replied["ticketNumber"] != float64(7) || replied["body"] != "Still declined." {
		t.Errorf("reply: %s %v", got, replied)
	}
}

func TestAFailedWebhookIsRetriedLaterThenGivenUp(t *testing.T) {
	ctx := t.Context()
	var calls, failing atomic.Int32
	failing.Store(1)
	receiver := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		calls.Add(1)
		body, _ := io.ReadAll(r.Body)
		if r.Header.Get("X-SupportFlow-Signature") != Sign([]byte("s3cret"), r.Header.Get("X-SupportFlow-Timestamp"), body) {
			t.Error("bad signature")
		}
		if failing.Load() == 1 {
			w.WriteHeader(http.StatusServiceUnavailable)
		}
	}))
	defer receiver.Close()

	now := time.Unix(1_800_000_000, 0)
	dir := NewDirectory()
	dir.settings["webhookUrl"] = receiver.URL
	rdb := startRedis(t)
	hooks := &Webhooks{dir: dir, redis: rdb, secret: []byte("s3cret"), client: receiver.Client(), now: func() time.Time { return now }}

	hooks.deliverOrQueue(ctx, Delivery{Body: json.RawMessage(`{"id":"e1"}`)}) // fails: queued for 1 minute later
	hooks.RetryDue(ctx)                                                       // not due yet
	if calls.Load() != 1 || rdb.ZCard(ctx, retryQueue).Val() != 1 {
		t.Fatalf("calls %d, queued %d", calls.Load(), rdb.ZCard(ctx, retryQueue).Val())
	}
	now = now.Add(time.Minute)
	failing.Store(0)
	hooks.RetryDue(ctx) // due and the receiver is back
	if calls.Load() != 2 || rdb.ZCard(ctx, retryQueue).Val() != 0 {
		t.Fatalf("calls %d, queued %d", calls.Load(), rdb.ZCard(ctx, retryQueue).Val())
	}

	failing.Store(1)
	hooks.deliverOrQueue(ctx, Delivery{Body: json.RawMessage(`{"id":"e2"}`)})
	for _, wait := range backoff {
		now = now.Add(wait)
		hooks.RetryDue(ctx)
	}
	if int(calls.Load()) != 2+1+len(backoff) || rdb.ZCard(ctx, retryQueue).Val() != 0 || rdb.LLen(ctx, deadList).Val() != 1 {
		t.Fatalf("calls %d, queued %d, dead %d", calls.Load(), rdb.ZCard(ctx, retryQueue).Val(), rdb.LLen(ctx, deadList).Val())
	}
	if dead := rdb.LIndex(ctx, deadList, 0).Val(); !strings.Contains(dead, `"e2"`) {
		t.Errorf("dead letter: %s", dead)
	}
}
