package main

import (
	"testing"

	"github.com/twmb/franz-go/pkg/kgo"
)

func TestTheSignatureIsHmacSha256OfTimestampDotBody(t *testing.T) {
	// Fixed vector, computed independently: printf '1765360800.{"a":1}' | openssl dgst -sha256 -hmac secret
	got := Sign([]byte("secret"), "1765360800", []byte(`{"a":1}`))
	if want := "sha256=" + "fabd129d36c9d04858e820e2f4efda881b4e763a6eeebffcbcab73bb140ca6d4"; got != want {
		t.Errorf("got %s, want %s", got, want)
	}
}

func TestInternalNotesAreNeverSent(t *testing.T) {
	record := func(value string) *kgo.Record {
		return &kgo.Record{Topic: "supportflow.conversations", Value: []byte(value),
			Headers: []kgo.RecordHeader{{Key: "eventType", Value: []byte("MessagePosted")}}}
	}
	if _, ok := webhookBody(record(`{"internal":true,"body":null}`)); ok {
		t.Error("an internal note was sent")
	}
	body, ok := webhookBody(record(`{"internal":false,"body":"Hello"}`))
	if !ok || string(body) != `{"data":{"internal":false,"body":"Hello"},"id":"supportflow.conversations-0-0","type":"MessagePosted"}` {
		t.Errorf("got %s", body)
	}
}
