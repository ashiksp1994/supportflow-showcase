# Kafka contracts

Events are JSON (UTF-8), times are ISO-8601 UTC strings, ids are UUID strings. The `eventType` header (raw UTF-8)
names the event; consumers ignore types they don't know and fields they don't know, so adding a field is safe.
Removing or renaming one is a breaking change: add a new field (or event) instead.

## `supportflow.tickets`: produced by Ticket (Java), key = ticketId

| eventType | Fields |
|---|---|
| `TicketCreated` | tenantId, ticketId, number, requesterId, subject, **description**, priority, tier (the client's support plan then: ENTERPRISE, BUSINESS, STANDARD; missing in events before Phase 18), at |
| `StatusChanged` | tenantId, ticketId, number, actorId, from, to, at |
| `PriorityChanged` | tenantId, ticketId, number, actorId, from, to, at |
| `Assigned` | tenantId, ticketId, number, actorId, assigneeId (nullable) |
| `CsatSubmitted` | tenantId, ticketId, number, actorId, rating (1-5), at (the comment stays in Ticket) |
| `TicketMerged` | tenantId, ticketId (the duplicate, now CLOSED), number, intoTicketId, intoNumber, actorId, at |
| `TicketPurged` | tenantId, ticketId, number, at: retention deleted the ticket (resolved/closed > 2 years); **every consumer deletes its copy** |

Carries customer text (event-carried state transfer), so the topic's retention is also a privacy setting.
Consumers: Conversation (group `conversation`: its copy of who may write and whether the ticket is closed; `TicketMerged` adds an internal note to the continuing ticket),
AI Intelligence (group `intelligence`), Integration (group `integration-webhooks`: webhooks), Ticket's reporting
read model (group `ticket-reporting`). Messages Intelligence can't read go to `supportflow.tickets.dlt` with headers
`error` and `source` (topic[partition]@offset).

**Dead letters, every topic:** a Java consumer that still fails after 3 retries (1 s, 2 s, 4 s) copies the message to
`<topic>.dlt` and moves on. Spring adds `kafka_dlt-original-consumer-group`, `-topic`, `-partition`, `-offset` and
`kafka_dlt-exception-message` headers, so Java and Python consumers can share one dead-letter topic per source topic.
The Operations page counts each `*.dlt` topic.

## `supportflow.conversations`: produced by Conversation (Java), key = ticketId

| eventType | Fields |
|---|---|
| `MessagePosted` | tenantId, ticketId, number, messageId, authorId, byStaff, internal, **body** (null when internal), at |

Same shape as before Phase 9, when Ticket published it on `supportflow.tickets`. The two topics aren't ordered against
each other; a message can only be posted after Conversation has seen the ticket's `TicketCreated`.
Consumers: Ticket's reporting read model (group `ticket-reporting`: first response time), Ticket (group `ticket`: first staff reply NEW→OPEN, customer reply reopens PENDING/RESOLVED, SLA clock,
"agent replied" email; duplicates skipped by messageId), AI Intelligence (group `intelligence`: drafts replies).

## `supportflow.users`: produced by Identity (Java), key = userId, **compacted**

| eventType | Fields |
|---|---|
| `UserUpserted` | tenantId, userId, username, email, name, role, tier (missing = STANDARD) |

Compacted: Kafka keeps at least the newest message per user, so a new consumer group reading from the beginning gets
every user (a full copy, no "export users" job). Holds personal data (email). **Erasure** (GDPR Art. 17) republishes the
user anonymised (name "Deleted user", username `deleted-<id>`, no email), so directories keep the id for old tickets but
forget the person; the topic rolls a segment daily and compacts within 7 days (`max.compaction.lag.ms`), so the older
messages with the email are physically gone a week later. Consumers: the user directory of Ticket and Conversation (groups `ticket-directory`,
`conversation-directory`): author names, assignee checks, email recipients.

## `supportflow.identity`: produced by Identity (Java), key = tenantId

| eventType | Fields |
|---|---|
| `UserRegistered` | tenantId, userId, username, role |
| `LoginSucceeded` | tenantId, userId, username, role, ip, userAgent (`SSO google · …` / `SSO microsoft · …` for single sign-on) |
| `LoginFailed` | tenantId, username, accountLocked, ip |
| `DemoCodeRequested` | tenantId, codeId, email (the code itself is created when the email is sent) |
| `DemoSignupVerified` | tenantId, userId, email, role, newAccount, ip, userAgent |
| `PasswordChanged` | tenantId, userId |
| `RefreshTokenReuseDetected` | tenantId, userId |
| `AccountCreated` | tenantId, actorId (the admin), userId, username, role |
| `PlatformSettingsSaved` | tenantId, actorId |
| `AccountSuspended` | tenantId, actorId, userId, username, suspended (false = reactivated) |
| `AccountDeleted` | tenantId, actorId, userId, formerUsername: GDPR erasure; the audit trail removes details that named the person |
| `SessionsRevoked` | tenantId, actorId, userId, username ("sign out everywhere") |
| `TierChanged` | tenantId, actorId, userId, username, tier |

Consumers: Ticket's audit trail (group `ticket-audit`).

## `supportflow.mcp`: produced by the MCP server (Java), key = userId

| eventType | Fields |
|---|---|
| `ToolCalled` | tenantId, userId (the person the assistant acts for), tool, ticketNumber (or null), client (the assistant's registered name), at |

Sent directly, not through an outbox (the MCP server has no database): a broker outage loses entries (logged).
Consumers: Ticket's audit trail (group `ticket-audit`), as `mcp.tool_called`.

## `supportflow.sla`: produced by Ticket's SLA module (Java), key = ticketId

| eventType | Fields |
|---|---|
| `SlaMet` | tenantId, ticketId, ticketNumber, kind (`FIRST_RESPONSE`, `RESOLUTION`), dueAt, metAt (on time if metAt ≤ dueAt) |
| `SlaBreached` | tenantId, ticketId, ticketNumber, kind, dueAt |

Consumers: Ticket's reporting read model (group `ticket-reporting`). A reopened ticket can be met again; a breach stays.

## `supportflow.platform`: produced by Identity (Java), key = tenantId, **compacted**

| eventType | Fields |
|---|---|
| `PlatformSettingsChanged` | tenantId, companyName, supportEmail, timeZone, integrations {emailInboundAddress, webhookUrl, ...} |

Sent on every save and on every Identity start (as are all users on `supportflow.users`), so a lost broker or a new
service still gets the current state. Never secrets. Consumers: Integration (no group: reads from the start each time).

## `supportflow.integration`: produced by Integration (Go)

| eventType | Key | Fields |
|---|---|---|
| `EmailTicketRequested` | requestId | tenantId, requestId, requesterId, subject (≤200), body (≤20000), at |
| `EmailReplyReceived` | `ticket-<number>` | tenantId, requestId, authorId, ticketNumber, body (quoted history removed), at |

Only for emails whose From address belongs to a customer. `requestId` is a UUID v5 of the email's Message-ID, so a
re-delivered email carries the same id: Integration drops repeats for 7 days (Redis), and the consumers skip it too.
Consumers: Ticket (group `ticket-email`: opens the ticket as that customer, idempotent by requestId), Conversation
(group `conversation-email-replies`: posts the reply if the ticket is the sender's and not closed; message id = requestId).

## `supportflow.ai`: produced by AI Intelligence (Python), key = ticketId

| eventType | Fields |
|---|---|
| `ReplyDraftSuggested` | tenantId, ticketId, triggerId (messageId it answers; ticketId for the opening description), outcome (`DRAFTED`, `NO_MATCH`, `NO_ANSWER`), reply (nullable), citations [{n, articleId, title, heading}], model (null if no model call), inputTokens, outputTokens, at |

| `TicketAnalyzed` | tenantId, ticketId, triggerId, summary (AI-4), actions [{type (`SET_PRIORITY`, `SET_PENDING`, `ESCALATE`, `SERVICE_CREDIT`), priority (SET_PRIORITY only), percent (SERVICE_CREDIT only, 1-50), reason, citations [{n, articleId, title, heading}]}], model, inputTokens, outputTokens, at |

Both come once per fresh customer message. `TicketAnalyzed` proposals are already checked against the catalogue
(unknown types, out-of-range values and credits without a cited policy are dropped); nothing in them runs by itself.
The prompts include the same customer's last 3 tickets (subject + summary only: no names or emails; AI-7).
Consumers: Ticket, `assist` module (group `ticket`): stores each once per (ticketId, triggerId) and meters the
tokens as AI usage features `reply-draft` and `ticket-analysis`. A credit or escalation already applied or waiting
on the ticket is not stored again.

## `supportflow.ai-actions`: produced by Ticket's `assist` module (Java), key = ticketId

| eventType | Fields |
|---|---|
| `AiActionApplied` | tenantId, ticketId, ticketNumber, actionId, type, priority (nullable), percent (nullable), actorId (who applied it), approverId (who allowed it; = actorId when no approval was needed), at |

Consumers: Integration (group `integration-webhooks`: webhooks, e.g. to a billing system for `SERVICE_CREDIT`).
