# Compliance review: GDPR, EU rules, IT policy

Status: audit of 2026-12-23 (main = 31364fd, after #57); findings H1-H3, M1-M4, L2, L3 fixed in the governance PR (Phase 19b).

> This is an engineering review, not legal advice. Before SupportFlow is sold or run for a paying customer,
> have a lawyer (Czech/EU data protection) check this page and the legal texts it produced.

## 1. What is being assessed, and who is responsible

| Deployment | Who uses it | Controller (GDPR Art. 4(7)) | Notes |
|---|---|---|---|
| **Public demo** (`supportflow-ai.duckdns.org`, Oracle VM, Frankfurt) | Recruiters and visitors | **Ashik Selvarajan Prasanna**, contact testsupportai@gmail.com | Non-commercial portfolio. Visitors' data is wiped every night (`scripts/demo-reset.sh`). |
| **Showcase site** (`supportflow-showcase.vercel.app`) | Anyone | Same | Static site, no forms, no analytics, no cookies. Vercel sees IP addresses in its request logs. |
| **A company running SupportFlow** (future, Phase 20 download) | Its staff and its customers | **That company** | Ashik is neither controller nor processor for a self-hosted install. If Ashik ever hosts it for a customer, Ashik becomes a **processor** and needs a DPA (Art. 28) with that customer. |

GDPR applies to the demo: it is a public website that collects e-mail addresses, so the "purely personal or
household activity" exemption (Art. 2(2)(c)) does not apply. Being non-commercial lowers other duties (consumer
law, e-commerce identification for paid services, the European Accessibility Act), but not GDPR.

## 2. Personal data the system holds

| Data | Where | Why | Legal basis (Art. 6) | Kept |
|---|---|---|---|---|
| Name, username, e-mail, password hash, role, tier | `identity.user_accounts`, `directory_users` (every Java service), Kafka `supportflow.users` (compacted) | Accounts | (b) contract / using the service | Until the person or an admin deletes the account (anonymised; the topic forgets them within 7 days) |
| Sign-up e-mail codes with **IP address** | `identity.email_codes` | Verify e-mail, per-IP abuse limit | (f) legitimate interest: abuse prevention | 7 days |
| Security alerts (IP, user agent, username) | `identity.security_alerts`, owner's mailbox | Detect account takeover | (f) security | 90 days |
| Refresh tokens, password resets, OAuth grants | `identity.*` | Sessions, MCP access | (b) | Until expiry |
| TOTP secrets (admins only) | `identity.user_accounts.totp_secret` | Second factor | (f) security | While the admin exists |
| Tickets, messages, attachments, CSAT | `ticket`, `conversation`, RustFS bucket, Kafka `supportflow.tickets` / `.conversations` (customer text: event-carried state) | The help desk itself | (b) for the customer; (f) for staff work | 2 years after resolved/closed (`supportflow.retention.closed-tickets`); Kafka 7 days |
| AI read models: ticket text copies, drafts, summaries, history | `intelligence` DB, `assist` tables | AI drafts, triage, suggestions | (f) faster support; staff decide | Same as tickets (`TicketPurged`) |
| Audit log (actor, action, target) | `audit_entries` | Accountability, security | (c)/(f) | 1 year (`supportflow.retention.audit`) |
| AI usage (tokens per feature, no text) | `ai_usage` | Budget | (f) | Kept (no personal data in it) |
| Application logs (may contain usernames, IPs) | Container logs (`local` driver, size-rotated) | Operations | (f) | 14 days (journald, `cloud-init.yaml`) |
| Database backups | OCI Object Storage, Frankfurt | Disaster recovery | (f) | **30 days** (lifecycle rule); erased data leaves the backups within 30 days |

Good already: passwords are bcrypt hashes; no analytics, trackers, third-party fonts or ad scripts anywhere;
TLS everywhere; tenants isolated (Hibernate `@TenantId`, per-service databases); the demo runs on shared
accounts and resets nightly, so visitors' data lives at most about a day (plus 30 days in backups).

## 3. Who else receives data (processors and transfers)

| Recipient | What | Where | Transfer basis | Action |
|---|---|---|---|---|
| Oracle Cloud (VM, backups) | Everything | Frankfurt (EU) | None needed | Oracle's DPA applies to the account |
| **Groq** (LLM) | Ticket subject, conversation, customer's earlier ticket subjects | USA | Groq DPA with Standard Contractual Clauses ([DPA](https://console.groq.com/docs/legal/customer-data-processing-addendum)) | Keeps data **30 days** by default: **turn on Zero Data Retention** in GroqCloud → Data Controls ([your data](https://console.groq.com/docs/your-data)). Redact e-mail addresses and phone numbers before the prompt. |
| **Google Gemini** (embeddings) | Help-centre articles only (company content, normally no personal data) | USA | Google's terms; for users in the EEA the paid-service data terms apply even on the free quota ([terms](https://ai.google.dev/gemini-api/terms), [logging policy](https://ai.google.dev/gemini-api/docs/logs-policy)) | Low risk. Name it in the notice. |
| Brevo (e-mail) | E-mail address, code or alert text | France (EU) | None needed | — |
| Vercel (showcase) | Visitors' IP in request logs | USA/global | Vercel DPA / EU-US Data Privacy Framework | Name it in the showcase privacy note |
| DuckDNS, Let's Encrypt | No personal data of users | — | — | — |
| Google / Microsoft (SSO, if switched on) | Sign-in identity | USA | Their terms | Name them in the notice only when enabled |
| Cloudflare Turnstile (if switched on) | Browser signals, IP | USA | Cloudflare DPA | Off in the demo; name it when enabled |

## 4. Findings

### High

**H1. No privacy notice, legal notice or terms (Art. 12-14).** Sign-up asks for an e-mail address without saying
who processes it, why, for how long, or which rights the visitor has.
*Fix:* `/privacy`, `/legal` (operator, contact, "portfolio demo, not a commercial service") and `/terms` pages in
the app, linked from the landing card, the sign-up form and the app footer; the same note on the showcase site.
*Status:* Fixed: `/privacy`, `/terms`, `/legal` (frontend `LegalPages.tsx`), operator from `supportflow.legal.*`.

**H2. No way to delete or export a person's data (Art. 15, 17, 20).** Accounts can only be suspended, and the
compacted `supportflow.users` topic keeps every user's last record forever, so even a manual database delete
would come back through the directories.
*Fix:* "Delete my account" (customers) and "Delete user" (admins): anonymise the account (name → "Deleted
user", e-mail/username removed, sessions revoked), publish `UserDeleted` and a **tombstone** on
`supportflow.users` so every directory forgets the person; tickets stay for the company but lose the identity.
"Download my data": JSON with profile, tickets and messages. Super admin can do both on request (Art. 12(3): one month).
*Status:* Fixed: `DELETE /api/me`, `DELETE /api/users/{id}`, `GET /api/me/data` + `/api/me/tickets` + `/api/me/messages`; Account page; `GdprTests`, `e2e/privacy.spec.ts`. Anonymised republish instead of a tombstone, so old tickets still resolve their author id.

**H3. Data is kept forever (Art. 5(1)(e) storage limitation).** E-mail codes with IPs, security alerts, the audit
log, expired tokens and closed tickets never expire. (The demo's nightly reset hides this; a real install would not.)
*Fix:* one scheduled retention job (ShedLock, like the event retry) with configurable periods: e-mail codes 7 d,
security alerts 90 d, expired tokens/resets at expiry, audit 365 d, closed tickets + their AI copies 730 d
(Intelligence purges its read model on a `TicketPurged` event).
*Status:* Fixed: `IdentityRetention`, `AuditRetention`, `TicketRetention` (nightly, ShedLock) + `TicketPurged` handled by Conversation, Reporting, Intelligence and webhooks. Approval requests have no personal text and are kept.

### Medium

**M1. Ticket text goes to a US LLM with names and contact details in it (Art. 5(1)(c), Chapter V).**
*Fix:* turn on Groq ZDR (a setting, no code); redact e-mail addresses and phone numbers in the Intelligence prompt
builder; list Groq as a recipient in the notice.
*Status:* Fixed in code (`intelligence/llm.py redact()`). **Still to do by hand: turn on Groq ZDR** (docs/deployment.md step 1).

**M2. AI involvement is not disclosed to customers.** Customers never talk to the AI directly and staff approve
every draft and action, so the AI Act's chatbot rule (Art. 50(1)) does not bite, but GDPR transparency still
asks to say that AI helps staff read and answer tickets.
*Fix:* a sentence in the privacy notice; keep the "AI draft / AI suggestion" labels in the staff UI (present) and
add "Generated by AI, check before sending" on drafts.
*Status:* Fixed: privacy notice, AI labels on drafts/triage/summary, Help → About the AI.

**M3. Logs have no time limit.** *Fix:* in `cloud-init.yaml` set journald `MaxRetentionSec=14day` and keep the
`local` driver's size cap; never log ticket text (checked: services log ids, not bodies).
*Status:* Fixed: journald driver with `MaxRetentionSec=14day`.

**M4. No breach procedure (Art. 33-34).** *Fix:* `docs/incident-response.md`: who decides, 72-hour report to the
Czech authority ÚOOÚ, how to rotate keys (signing-key rotation already exists), template notice to users.
*Status:* Fixed: [incident-response.md](incident-response.md).

### Low

**L1. Cookies (ePrivacy).** Only the HttpOnly refresh cookie, strictly necessary for staying signed in: no banner
needed. Turnstile, if enabled later, must be named in the notice. No change.

**L2. EU AI Act.** Support triage, drafting and summaries are not high-risk (not in Annex III). Article 50
transparency duties apply since 2 August 2026, but they target systems that talk to people directly or publish
generated content; here a person reviews every output before it reaches a customer. Art. 4 (AI literacy) applies
to companies that deploy it: the Help page and docs should explain what the AI does and its limits. *Fix:* an
"About the AI" section on the Help page; mention in `/terms` that AI output can be wrong.
*Status:* Fixed: Help → About the AI; terms say AI can be wrong.

**L3. Accessibility.** The European Accessibility Act exempts microenterprises providing services, and the demo is
non-commercial, but WCAG 2.1 AA basics are cheap. *Fix:* run axe in the Playwright e2e suite on the main pages and
fix what it finds.
*Status:* Fixed: `e2e/accessibility.spec.ts` (axe, WCAG 2.1 AA) on public pages, ticket list and account page; muted text contrast raised to 4.5:1.

**L4. Records of processing (Art. 30).** Section 2 of this page is the record; keep it updated per phase.

**L5. Children.** Terms: not for anyone under 16 (Czech digital-consent age is 15; 16 keeps one rule EU-wide).
*Status:* Fixed: terms and sign-up note.

**L6. Third-party licences (IT policy, matters for the Phase 20 download).** Generate a licence report for Java
(Gradle), npm, Python and Go dependencies and ship `THIRD_PARTY_NOTICES`; check none is copyleft-incompatible
with the restrictive licence.
*Status:* Open: Phase 20.

**L7. Names and brands.** The demo company and people are fictional; Google/Microsoft names appear only on SSO
buttons (allowed by their brand guidelines). Keep it that way: no real company logos in seed data or screenshots.

## 5. The "demo" labelling

Labels do not switch off GDPR, but they do keep the demo out of rules for commercial services and set the right
expectations. Add:

1. **A thin banner across the app:** "Demo: a portfolio project, not a real support service. Don't enter real
   personal data. Everything is deleted every night." with a link to `/privacy`.
2. **Under the sign-up form:** "We use your e-mail only to send the sign-in code. Deleted within 24 hours.
   Privacy notice."
3. **`/legal`:** operator Ashik Selvarajan Prasanna, testsupportai@gmail.com, "non-commercial portfolio
   project; no services are sold; no warranty".
4. **Showcase footer:** "Portfolio project by Ashik Selvarajan Prasanna. Not a commercial offering. Privacy."
5. **AI output:** "Generated by AI, check before sending" on drafts and suggestions.

## 6. IT policy checklist (already in place)

Least-privilege service accounts and per-service databases; RS256 tokens with key rotation; TOTP for admins;
rate limits at the gateway; secrets only in env files (gitleaks in CI and on every showcase release); Trivy image
scan in Jenkins; nightly encrypted backups with a write-only upload link and 30-day expiry; Terraform state in a
private bucket; Grafana and Jenkins reachable only through SSH tunnels; audit log for admin and AI actions.
Still missing: a dependency-licence report (L6, Phase 20).
