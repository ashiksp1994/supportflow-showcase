package main

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"mime"
	"mime/multipart"
	"mime/quotedprintable"
	"net/mail"
	"regexp"
	"strconv"
	"strings"
	"time"

	"github.com/emersion/go-smtp"
	"github.com/google/uuid"
	"github.com/redis/go-redis/v9"
	"github.com/twmb/franz-go/pkg/kgo"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/propagation"
	"go.opentelemetry.io/otel/trace"
)

const (
	topic        = "supportflow.integration"
	maxEmail     = 1 << 20 // 1 MiB: text, not attachments
	maxSubject   = 200     // same limits as the web form
	maxBody      = 20000
	rememberMail = 7 * 24 * time.Hour
)

var (
	ticketRef = regexp.MustCompile(`\[#(\d+)\]`) // "Re: Card declined [#123]": a reply to ticket 123
	quoteLine = regexp.MustCompile(`(?m)^(>|On .+wrote:\s*$)`)
	// requestId = UUID v5 of the Message-ID: the same email always gets the same id, so Java can skip repeats too.
	emailNamespace = uuid.MustParse("6f1c9a52-6a43-4ad0-9d0e-5b3c63c1f0a4")
	tracer         = otel.Tracer("integration")
)

// Intake decides what an email becomes. Separate from the SMTP plumbing so tests can call it directly.
type Intake struct {
	dir   *Directory
	redis *redis.Client
	kafka *kgo.Client
}

// Outcome of one email, for logs and tests.
type Outcome string

const (
	NewTicket     Outcome = "new-ticket"
	Reply         Outcome = "reply"
	UnknownSender Outcome = "unknown-sender"
	Duplicate     Outcome = "duplicate"
)

// Accept turns a raw email into an event. An error means "try again later" (SMTP 451): nothing was published.
//
// Security: the sender is the From header. Checking that it wasn't forged (SPF, DKIM, DMARC) is the job of the mail
// provider in front of this receiver; this service must not be reachable from the internet on its own.
func (in *Intake) Accept(ctx context.Context, raw []byte) (Outcome, error) {
	ctx, span := tracer.Start(ctx, "email receive", trace.WithSpanKind(trace.SpanKindServer))
	defer span.End()
	msg, err := mail.ReadMessage(bytes.NewReader(raw))
	if err != nil {
		return "", &smtp.SMTPError{Code: 554, EnhancedCode: smtp.EnhancedCode{5, 6, 0}, Message: "Not a readable email"}
	}
	from, err := mail.ParseAddress(msg.Header.Get("From"))
	if err != nil {
		return "", &smtp.SMTPError{Code: 554, EnhancedCode: smtp.EnhancedCode{5, 1, 7}, Message: "No valid From address"}
	}
	customer, ok := in.dir.Customer(from.Address)
	if !ok {
		// Accepted and dropped, the same answer as for a customer: the reply doesn't reveal who is one.
		slog.InfoContext(ctx, "email from an unknown sender dropped")
		return UnknownSender, nil
	}
	subject, _ := new(mime.WordDecoder).DecodeHeader(msg.Header.Get("Subject"))
	body, err := textBody(msg.Header, msg.Body)
	if err != nil {
		return "", &smtp.SMTPError{Code: 554, EnhancedCode: smtp.EnhancedCode{5, 6, 0}, Message: "Unreadable body"}
	}
	id := msg.Header.Get("Message-Id")
	if id == "" {
		sum := sha256.Sum256(raw)
		id = string(sum[:])
	}
	requestID := uuid.NewSHA1(emailNamespace, []byte(id)).String()
	span.SetAttributes(attribute.String("supportflow.request_id", requestID))

	// Seen in the last 7 days (the sender's server retried, or the same email arrived twice): drop it.
	key := "integration:email:" + requestID
	if fresh, err := in.redis.SetNX(ctx, key, 1, rememberMail).Result(); err != nil {
		return "", fmt.Errorf("redis: %w", err)
	} else if !fresh {
		return Duplicate, nil
	}

	event := map[string]any{"tenantId": customer.TenantID, "requestId": requestID, "at": time.Now().UTC().Format(time.RFC3339)}
	outcome, eventType, partitionKey := NewTicket, "EmailTicketRequested", requestID
	if m := ticketRef.FindStringSubmatch(subject); m != nil {
		number, _ := strconv.ParseInt(m[1], 10, 64)
		outcome, eventType, partitionKey = Reply, "EmailReplyReceived", "ticket-"+m[1] // one ticket's replies stay in order
		event["authorId"], event["ticketNumber"], event["body"] = customer.UserID, number, cut(withoutQuote(body), maxBody)
	} else {
		event["requesterId"], event["subject"], event["body"] = customer.UserID, cut(subject, maxSubject), cut(body, maxBody)
	}
	value, _ := json.Marshal(event)
	record := &kgo.Record{Topic: topic, Key: []byte(partitionKey), Value: value,
		Headers: []kgo.RecordHeader{{Key: "eventType", Value: []byte(eventType)}}}
	otel.GetTextMapPropagator().Inject(ctx, recordHeaders{record}) // the ticket's trace starts with this email
	if err := in.kafka.ProduceSync(ctx, record).FirstErr(); err != nil {
		in.redis.Del(context.WithoutCancel(ctx), key) // not sent: let the retry through
		return "", fmt.Errorf("kafka: %w", err)
	}
	slog.InfoContext(ctx, "email accepted", "outcome", outcome, "requestId", requestID)
	return outcome, nil
}

// textBody finds the plain-text part of an email (multipart emails also carry HTML; we keep the text version).
// ponytail: assumes UTF-8 text; other charsets (ISO-8859-1, ...) would need golang.org/x/text decoding.
func textBody(h mail.Header, body io.Reader) (string, error) {
	mediaType, params, err := mime.ParseMediaType(h.Get("Content-Type"))
	if err != nil {
		mediaType = "text/plain" // no Content-Type: plain text by definition
	}
	if strings.HasPrefix(mediaType, "multipart/") {
		parts := multipart.NewReader(body, params["boundary"])
		for {
			part, err := parts.NextPart() // also undoes quoted-printable
			if errors.Is(err, io.EOF) {
				return "", nil
			} else if err != nil {
				return "", err
			}
			if text, err := textBody(mail.Header(part.Header), part); err == nil && text != "" {
				return text, nil
			}
		}
	}
	if mediaType != "text/plain" {
		return "", nil
	}
	switch strings.ToLower(h.Get("Content-Transfer-Encoding")) {
	case "base64":
		body = base64.NewDecoder(base64.StdEncoding, body)
	case "quoted-printable":
		body = quotedprintable.NewReader(body)
	}
	text, err := io.ReadAll(io.LimitReader(body, maxEmail))
	return strings.TrimSpace(strings.ReplaceAll(string(text), "\r\n", "\n")), err
}

// withoutQuote drops the quoted earlier message under a reply ("On Mon, Ana wrote:" and "> ..." lines).
func withoutQuote(body string) string {
	if loc := quoteLine.FindStringIndex(body); loc != nil {
		body = body[:loc[0]]
	}
	return strings.TrimSpace(body)
}

// cut keeps the first max characters (not bytes, so a character is never split).
func cut(s string, max int) string {
	n := 0
	for i := range s { // i: the byte offset where each character starts
		if n == max {
			return s[:i]
		}
		n++
	}
	return s
}

// NewMailServer is the SMTP receiver. In dev anything sent to localhost:2525 arrives; in production a mail provider
// forwards to it (or the MX record points at it, behind the provider's spam and forgery checks).
func NewMailServer(addr string, in *Intake) *smtp.Server {
	s := smtp.NewServer(backend{in})
	s.Addr, s.Domain = addr, "supportflow.local"
	s.MaxMessageBytes, s.MaxRecipients = maxEmail, 10
	s.ReadTimeout, s.WriteTimeout = time.Minute, time.Minute
	return s
}

type backend struct{ in *Intake }

func (b backend) NewSession(*smtp.Conn) (smtp.Session, error) { return &session{in: b.in}, nil }

// session is one SMTP conversation: MAIL FROM, RCPT TO (one or more), DATA.
type session struct{ in *Intake }

func (s *session) Mail(string, *smtp.MailOptions) error { return nil }

// Rcpt accepts only the company's inbound address, once the platform admin has set one (dev: anything).
func (s *session) Rcpt(to string, _ *smtp.RcptOptions) error {
	if inbound := s.in.dir.Setting("emailInboundAddress"); inbound != "" && !strings.EqualFold(to, inbound) {
		return &smtp.SMTPError{Code: 550, EnhancedCode: smtp.EnhancedCode{5, 1, 1}, Message: "No such mailbox"}
	}
	return nil
}

func (s *session) Data(r io.Reader) error {
	if !s.in.dir.Ready() {
		return &smtp.SMTPError{Code: 451, EnhancedCode: smtp.EnhancedCode{4, 3, 0}, Message: "Starting up, try again later"}
	}
	raw, err := io.ReadAll(r)
	if err != nil {
		return err
	}
	_, err = s.in.Accept(context.Background(), raw)
	var smtpErr *smtp.SMTPError
	if err != nil && !errors.As(err, &smtpErr) {
		slog.Error("email not accepted", "error", err)
		return &smtp.SMTPError{Code: 451, EnhancedCode: smtp.EnhancedCode{4, 3, 0}, Message: "Try again later"}
	}
	return err
}

func (s *session) Reset()        {}
func (s *session) Logout() error { return nil }

// recordHeaders lets OpenTelemetry read and write the trace (traceparent) in Kafka record headers.
type recordHeaders struct{ r *kgo.Record }

var _ propagation.TextMapCarrier = recordHeaders{}

func (h recordHeaders) Get(key string) string {
	for _, x := range h.r.Headers {
		if x.Key == key {
			return string(x.Value)
		}
	}
	return ""
}

func (h recordHeaders) Set(key, value string) {
	h.r.Headers = append(h.r.Headers, kgo.RecordHeader{Key: key, Value: []byte(value)})
}

func (h recordHeaders) Keys() []string {
	keys := make([]string, len(h.r.Headers))
	for i, x := range h.r.Headers {
		keys[i] = x.Key
	}
	return keys
}
