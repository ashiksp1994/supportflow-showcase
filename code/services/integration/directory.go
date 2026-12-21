package main

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/twmb/franz-go/pkg/kgo"
)

// Directory is this service's copy of who the customers are (supportflow.users) and the company's settings
// (supportflow.platform). Both topics are compacted, so reading them from the start gives the current state.
//
// ponytail: kept in memory and re-read on every start; fine for one company's users (thousands). Move to Redis if
// start-up reading gets slow.
type Directory struct {
	mu       sync.RWMutex
	byEmail  map[string]Person // lower-case email → person
	emailOf  map[string]string // userId → email, to forget an old address when it changes
	settings map[string]string // integration settings (webhookUrl, emailInboundAddress, ...)
	ready    atomic.Bool       // true once the topics have been read up to now
}

type Person struct {
	TenantID string `json:"tenantId"`
	UserID   string `json:"userId"`
	Email    string `json:"email"`
	Name     string `json:"name"`
	Role     string `json:"role"`
}

func NewDirectory() *Directory {
	return &Directory{byEmail: map[string]Person{}, emailOf: map[string]string{}, settings: map[string]string{}}
}

// Customer finds the customer who owns an email address. Staff and admins never open tickets by email.
func (d *Directory) Customer(email string) (Person, bool) {
	d.mu.RLock()
	defer d.mu.RUnlock()
	p, ok := d.byEmail[strings.ToLower(email)]
	return p, ok && p.Role == "CUSTOMER"
}

func (d *Directory) Setting(name string) string {
	d.mu.RLock()
	defer d.mu.RUnlock()
	return d.settings[name]
}

func (d *Directory) Ready() bool { return d.ready.Load() }

// Follow reads both topics from the beginning, then keeps up with changes until ctx ends. No consumer group:
// every start reads everything again (that is the point of a compacted topic).
func (d *Directory) Follow(ctx context.Context, brokers []string) {
	client, err := kgo.NewClient(kgo.SeedBrokers(brokers...),
		kgo.ConsumeTopics("supportflow.users", "supportflow.platform"),
		kgo.ConsumeResetOffset(kgo.NewOffset().AtStart()),
		kgo.MetadataMaxAge(30*time.Second)) // notice topics created after we started within 30 s (default 5 min)
	if err != nil {
		fail("kafka directory client", err)
	}
	defer client.Close()
	for ctx.Err() == nil {
		// A poll that finds nothing for 5 s means we've caught up: from then on, mail can be accepted.
		poll, cancel := context.WithTimeout(ctx, 5*time.Second)
		fetches := client.PollFetches(poll)
		cancel()
		fetches.EachError(func(topic string, _ int32, err error) {
			if !errors.Is(err, context.DeadlineExceeded) && !errors.Is(err, context.Canceled) {
				slog.Warn("reading directory", "topic", topic, "error", err)
			}
		})
		n := 0
		fetches.EachRecord(func(r *kgo.Record) { d.apply(r); n++ })
		if n == 0 && ctx.Err() == nil && !d.ready.Swap(true) {
			slog.Info("directory up to date", "people", d.count())
		}
	}
}

func (d *Directory) apply(r *kgo.Record) {
	d.mu.Lock()
	defer d.mu.Unlock()
	switch r.Topic {
	case "supportflow.users":
		userID := string(r.Key)
		delete(d.byEmail, d.emailOf[userID]) // changed address, or deleted user (tombstone: no value)
		delete(d.emailOf, userID)
		var p Person
		if len(r.Value) == 0 || json.Unmarshal(r.Value, &p) != nil || p.Email == "" {
			return // admins have no email; they never write in
		}
		email := strings.ToLower(p.Email)
		d.byEmail[email], d.emailOf[userID] = p, email
	case "supportflow.platform":
		var s struct {
			Integrations map[string]string `json:"integrations"`
		}
		if json.Unmarshal(r.Value, &s) == nil && s.Integrations != nil {
			d.settings = s.Integrations // one company per installation: the newest settings win
		}
	}
}

func (d *Directory) count() int {
	d.mu.RLock()
	defer d.mu.RUnlock()
	return len(d.byEmail)
}
