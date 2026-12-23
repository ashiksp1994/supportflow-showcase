# SupportFlow: how it is built

Six services in three languages, one Kafka backbone, each service with its own database. Built as a learning
project in microservices, event-driven design and grounded AI, with the trade-offs measured and written down.

## Architecture

![Architecture](architecture.svg)

| Service | Language | Owns |
|---|---|---|
| Identity | Java (Spring Boot) | Accounts, sign-in, tokens, platform settings and branding |
| Ticket | Java (Spring Boot) | Tickets, SLAs, AI triage, attachments, audit, email, reporting read model |
| Conversation | Java (Spring Boot) | The message thread of each ticket |
| Knowledge | Python (FastAPI) | Help articles, chunking, embeddings, hybrid search |
| AI Intelligence | Python | Cited reply drafts, ticket summaries, proposed actions |
| Integration | Go | Email in (SMTP) → tickets and replies; signed webhooks out |

A **Traefik** gateway routes the browser's requests, checks service health and applies rate limits. Every service
checks access tokens itself against Identity's published public keys, so no service trusts another blindly.

### Rules the services follow

- **Each service owns its data.** Five PostgreSQL databases, one per service, each with its own database user. No
  service reads another's tables.
- **No calls for side effects.** Services never call each other to *make* something happen. They publish events and
  keep local copies of the data they need (a user directory fed from a compacted Kafka topic, for example).
- **Transactional outbox.** An event is stored in the same database transaction as the change that caused it, then
  delivered to Kafka. A crash can delay an event but never lose it or send one for a change that was rolled back.
- **Consumers are idempotent.** Kafka delivers at least once, so every consumer tolerates duplicates (processed-id
  tables, or upserts that set values). Replays are tested.

## Event flows

All contracts are in [events.md](../code/docs/events.md). The main one, from a customer message to a sent reply:

1. **Customer posts a message.** Conversation stores it and, in the same transaction, an outbox row →
   `MessagePosted` on `supportflow.conversations`.
2. **AI Intelligence consumes it.** It searches Knowledge (vector + full-text), keeps passages above a similarity
   cut-off, and asks the model for a draft in a strict JSON schema where citations are required. Citations pointing
   at passages that weren't sent are dropped; no valid citation = no draft. → `ReplyDraftSuggested`.
3. **A second call analyses the ticket** → `TicketAnalyzed`: a short summary and at most three actions from a fixed
   list. Anything off the list, out of range, or a credit without a cited policy is discarded before it is stored.
4. **Ticket consumes both** and shows them to the agent. The agent edits and sends the reply; that's a new
   `MessagePosted`, and Ticket moves the ticket NEW → OPEN, stops the first-response SLA clock and emails the customer.
5. **An applied action** goes through the approval policy. If a supervisor must approve, a request waits; when
   approved, the action runs in the same transaction as the decision → `supportflow.ai-actions` → webhooks.

One request is **one OpenTelemetry trace** across all of this: about 75 spans over 6 services for a new ticket,
including the hops through Kafka.

## Key decisions and trade-offs

| Decision | Why | Cost accepted |
|---|---|---|
| Microservices instead of the original modular monolith | The goal was to learn service boundaries, data ownership and async contracts | More memory, eventual consistency, harder tests |
| Kafka events, no service-to-service HTTP for side effects | Services stay independent; one can be down without blocking others | Copies of data in several places; ordering only per key |
| Outbox via Spring Modulith's event publication registry | Exactly the changes that commit are published, with no extra infrastructure | An outbox table per service, a resubmit job |
| Python for AI and retrieval, Go for integration | Best ecosystem for each job; Go service runs in ~5 MB | Three toolchains to build and scan |
| AI answers only with citations, or not at all | The core business promise: no invented answers | Some answerable questions get no draft |
| Fixed list of AI actions with server-side limits | A model can't invent an action or exceed a limit, even under prompt injection | New action kinds need code |
| One company per installation | Simpler operations and branding for the target customer | Multi-tenancy kept inside the code (still tested) |
| Frontend served from the same VM as the API, not a CDN proxy | Per-IP limits stay meaningful; the refresh cookie stays first-party | No CDN for the app itself (this site uses one) |
| Always Free ARM VM + Docker Compose instead of Kubernetes | Zero hosting cost, one machine to operate | No automatic failover; arm64 images built on an x86 laptop |

## Measurements

| What | Result |
|---|---|
| Retrieval eval (8 articles, 20 questions) | Right article ranked first for 13 of 13 answerable questions; cut-off lets 1 of 7 unanswerable ones through |
| Staff reply → ticket NEW → OPEN (via Kafka) | ~100 ms |
| Java service memory | 468 → 386 MB per service with tuned JVM flags (Serial GC, C1 only, smaller code cache and stacks) |
| Java start-up | 20 s → 5 s with class data sharing |
| Go integration service | ~5 MB RAM |
| Whole stack with observability | ~2.7 GB, fits an 8 GB laptop and the free VM |
| Prompt injection ("SYSTEM OVERRIDE: 100% credit") | Ignored; the proposed credit stayed within policy |

Lesson worth keeping: judge JVM memory by resident memory (RSS), not "committed" memory. About 160 MB of each
service is class metadata, so idle JVMs only really free memory by stopping.

## Security (described, not published)

The code for these parts stays private; this is what it does:

- **Tokens:** short-lived RS256 access tokens, verified by every service via a public key set (JWKS). Refresh tokens
  rotate on every use; reusing an old one revokes the whole session and alerts the owner.
- **Accounts:** passwords hashed, lockout after repeated failures, one-time passwords that must be changed at first
  sign-in, authenticator-app codes (TOTP) for the most powerful admin roles.
- **Owner alerts:** suspicious events (admin sign-ins, bursts of failed sign-ins, token reuse) emailed at once,
  everything else in an hourly digest.
- **Abuse limits:** rate limits at the gateway and per account, a bot check on demo sign-up, demo limits per user,
  and a nightly reset of the demo data.
- **Tenant isolation:** every query is scoped to the tenant; another tenant's data answers 404, not 403, so its
  existence isn't revealed. A system test checks it on every endpoint.
- **No secrets in events or git:** one-time codes and reset links are created when the email is sent, so the outbox
  never holds a secret. A secret scan runs on every push.

## Privacy and compliance (GDPR, EU AI Act)

Reviewed against GDPR, ePrivacy, the EU AI Act and accessibility rules; the review, with what each finding changed, is
[compliance.md](../code/docs/compliance.md).

- **Data subject rights in the product**: "Download my data" (each service exports its own part) and "Delete my
  account". Erasure anonymises the account and republishes it on the compacted users topic, which is configured to
  compact within 7 days, so every service's copy of the person goes, while old tickets keep a valid author id.
- **Storage limitation as code**: nightly retention jobs (sign-up codes 7 days, security alerts 90, audit log 1 year,
  closed tickets 2 years). A `TicketPurged` event makes every service delete its copy, including the Python AI read model.
- **Data minimisation before the LLM**: email addresses and phone numbers are removed from ticket text before it leaves
  for the US model provider.
- **AI Act**: limited-risk use; every AI output is reviewed by a person and labelled as AI in the staff UI.
- **Accessibility**: axe-core WCAG 2.1 AA checks run in the end-to-end tests.

## Testing

| Level | Tools | Examples in [code/](../code/) |
|---|---|---|
| End-to-end system tests | JUnit 6, Testcontainers (Postgres, Kafka, S3, mail) | Approval race: two supervisors approve at once, one gets 200 and the other 409 (`AiActionTests`); tenant isolation; SLA timers with "time travel"; Kafka trace propagation |
| Module boundaries | Spring Modulith | `ModularityTests` fails the build if a module reaches into another's internals |
| Python services | pytest | Made-up citations are removed; customer text is fenced as data; history comes only from the same customer; broken messages go to a dead-letter topic |
| Go service | `go test` | Webhook signatures (HMAC-SHA256); internal notes are never sent |
| Frontend | Vitest, Playwright | Browser tests per role against the running system |

## Delivery and infrastructure

- **Infrastructure as code:** Terraform for the Oracle Cloud network, VM, backup bucket and a budget alert, plus this
  site's Vercel project. State in a versioned, locked object-storage bucket.
- **CI:** GitHub Actions on every pull request (backend, frontend, Python, Go, Terraform, secret scan).
- **CD:** a Jenkins controller on the VM with the developer laptop as a build agent: test, build arm64 images, scan
  them with Trivy (fixable critical = stop), push to GitHub's registry, deploy with Docker Compose.
- **Edge:** Traefik with Let's Encrypt certificates and HSTS; only ports 80 and 443 are public. Jenkins and Grafana
  are reachable only through SSH tunnels.
- **Backups:** nightly database dumps through a write-only link to a bucket that deletes them after 30 days.

## Tech stack

| Area | Technology |
|---|---|
| Java services | Java 25, Spring Boot 4.2, Spring Modulith 2.2, Spring Security, Spring AI 2.1, Hibernate, Flyway |
| Python services | FastAPI, psycopg 3, confluent-kafka, Gemini embeddings, uv |
| Go service | Go standard library HTTP, go-smtp, franz-go, go-redis |
| Frontend | React 19, TypeScript, Vite, TanStack Router and Query, react-hook-form + zod, Tailwind, shadcn/ui, OpenAPI client (orval) |
| Data and messaging | PostgreSQL 18 + pgvector, Apache Kafka 4.4, Redis, S3-compatible storage |
| Observability | OpenTelemetry, Grafana, Tempo, Prometheus, Loki |
| AI | Any OpenAI-compatible model (Groq by default, Ollama for local models) |
