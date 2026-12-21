// Integration Service: SupportFlow's door to the outside world.
//   - Email in: an SMTP receiver turns customers' emails into tickets and replies (events on supportflow.integration).
//   - Webhooks out: ticket and conversation events are POSTed, signed, to the company's webhook URL.
//
// Same rules as the other services: no calls to other services, only Kafka; its own state lives in Redis.
package main

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"

	"github.com/emersion/go-smtp"
	"github.com/redis/go-redis/v9"
	"github.com/twmb/franz-go/pkg/kgo"
)

func main() {
	// ctx is cancelled on Ctrl+C or "compose stop" (SIGTERM): every loop below watches it and ends.
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	shutdown := setupTelemetry(ctx)
	defer shutdown(context.Background())

	brokers := strings.Split(env("SUPPORTFLOW_KAFKA_BOOTSTRAP_SERVERS", "localhost:9092"), ",")
	redisOpts, err := redis.ParseURL(env("SUPPORTFLOW_REDIS_URL", "redis://localhost:6379/0"))
	if err != nil {
		fail("bad SUPPORTFLOW_REDIS_URL", err)
	}
	rdb := redis.NewClient(redisOpts)
	producer, err := kgo.NewClient(kgo.SeedBrokers(brokers...), kgo.AllowAutoTopicCreation())
	if err != nil {
		fail("kafka client", err)
	}
	defer producer.Close()

	dir := NewDirectory()
	go dir.Follow(ctx, brokers)

	mailServer := NewMailServer(env("SUPPORTFLOW_SMTP_ADDR", ":2525"), &Intake{dir: dir, redis: rdb, kafka: producer})
	go func() {
		slog.Info("SMTP receiver listening", "addr", mailServer.Addr)
		if err := mailServer.ListenAndServe(); err != nil && !errors.Is(err, smtp.ErrServerClosed) {
			fail("smtp", err)
		}
	}()

	if secret := os.Getenv("SUPPORTFLOW_WEBHOOK_SECRET"); secret == "" {
		slog.Warn("webhooks off: SUPPORTFLOW_WEBHOOK_SECRET is not set (deliveries must be signed)")
	} else {
		hooks := &Webhooks{dir: dir, redis: rdb, secret: []byte(secret), client: webhookClient()}
		go hooks.Follow(ctx, brokers)
		go hooks.RetryLoop(ctx)
	}

	// One route: the standard library's router is enough (no web framework needed).
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/integration/health", func(w http.ResponseWriter, r *http.Request) {
		status, code := "UP", http.StatusOK
		if !dir.Ready() || rdb.Ping(r.Context()).Err() != nil {
			status, code = "DOWN", http.StatusServiceUnavailable
		}
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(code)
		json.NewEncoder(w).Encode(map[string]string{"status": status})
	})
	web := &http.Server{Addr: env("SUPPORTFLOW_HTTP_ADDR", ":8084"), Handler: mux, ReadHeaderTimeout: 5 * time.Second}
	go func() {
		if err := web.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			fail("http", err)
		}
	}()

	<-ctx.Done()
	slog.Info("stopping")
	done, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	web.Shutdown(done)
	mailServer.Shutdown(done)
}

func env(key, fallback string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return fallback
}

func fail(what string, err error) {
	slog.Error(what, "error", err)
	os.Exit(1)
}
