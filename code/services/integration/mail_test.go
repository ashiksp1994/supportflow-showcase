package main

import (
	"net/mail"
	"strings"
	"testing"
)

func TestTextBodyFindsThePlainTextInEveryCommonShape(t *testing.T) {
	cases := map[string]string{
		"plain": "From: a@b.c\r\nSubject: x\r\n\r\nMy card was declined.\r\n",
		"quoted-printable": "Content-Type: text/plain; charset=utf-8\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\n" +
			"My card was declin=\r\ned.\r\n",
		"base64": "Content-Type: text/plain\r\nContent-Transfer-Encoding: base64\r\n\r\nTXkgY2FyZCB3YXMg\r\nZGVjbGluZWQu\r\n",
		"multipart, HTML first": "Content-Type: multipart/alternative; boundary=XX\r\n\r\n--XX\r\nContent-Type: text/html\r\n\r\n" +
			"<p>ignored</p>\r\n--XX\r\nContent-Type: text/plain\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\n" +
			"My card was declined.\r\n--XX--\r\n",
	}
	for name, raw := range cases {
		msg, err := mail.ReadMessage(strings.NewReader(raw))
		if err != nil {
			t.Fatal(name, err)
		}
		if got, err := textBody(msg.Header, msg.Body); err != nil || got != "My card was declined." {
			t.Errorf("%s: got %q, %v", name, got, err)
		}
	}
}

func TestARepliesQuotedHistoryIsLeftOut(t *testing.T) {
	body := "Still declined today.\n\nOn Mon, 7 Dec 2026, SupportFlow wrote:\n> We're looking into it."
	if got := withoutQuote(body); got != "Still declined today." {
		t.Errorf("got %q", got)
	}
	if got := withoutQuote("Thanks!\n> old"); got != "Thanks!" {
		t.Errorf("got %q", got)
	}
}

func TestTheTicketNumberComesFromTheSubject(t *testing.T) {
	if m := ticketRef.FindStringSubmatch("Re: Card declined [#123]"); m == nil || m[1] != "123" {
		t.Errorf("got %v", m)
	}
	if ticketRef.MatchString("Order #123 is late") {
		t.Error("a bare #123 is not a ticket reference")
	}
}

func TestCutCountsCharactersNotBytes(t *testing.T) {
	if got := cut("héllo", 2); got != "hé" {
		t.Errorf("got %q", got)
	}
	if got := cut("hi", 5); got != "hi" {
		t.Errorf("got %q", got)
	}
}
