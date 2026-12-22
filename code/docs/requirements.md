# SupportFlow — Business Requirements (v2 rebuild)

Status: **AGREED** · Phase 0 · 2026-12-08

---

## 1. Vision

SupportFlow is a multi-tenant customer-support platform (SaaS) where companies handle their
customers' issues in one place, meet their response deadlines, and use AI that only answers from
the company's own verified knowledge, with a human approving anything risky.

**One-line pitch:** *"A helpdesk whose AI never makes things up and never acts without permission."*

## 2. The problem

Small and mid-size companies handle support through shared inboxes and chat. As a result:

| Pain | Business cost |
|---|---|
| Requests get lost or duplicated | Unhappy customers, churn |
| Nobody clearly owns an issue | Slow responses, blame |
| Deadlines (SLAs) promised in contracts are missed silently | Penalties, service credits, lost renewals |
| Agents re-answer the same questions | Wasted agent time (the biggest support cost) |
| Generic AI chatbots invent answers | Wrong information, legal risk, loss of trust |

## 3. Glossary (read this first)

| Term | Meaning |
|---|---|
| **Tenant** | A company that *pays for* SupportFlow (e.g. "Acme Ltd"). Its data is fully isolated from other tenants. |
| **Customer** | A person or company that *Acme supports*: Acme's end user. Not a SupportFlow buyer. |
| **Ticket** | One customer issue, tracked from opening to closing. |
| **SLA** | Service Level Agreement: a promised deadline, e.g. "first reply within 1 hour". |
| **Breach** | An SLA deadline was missed. |
| **Knowledge base (KB)** | The tenant's help articles. The AI may only use these as sources. |
| **RAG** | Retrieval-Augmented Generation: find the relevant KB passages first, then let the AI answer *from them*, with citations. |
| **Human-in-the-loop** | The AI may *propose* an action; a person must approve it before it runs. |

## 4. Personas

| Persona | Who | Goals | Frustrations |
|---|---|---|---|
| **Customer** (Chris) | End user of a tenant's product | Get help fast; see progress without chasing | Repeating themselves; no updates |
| **Agent** (Priya) | Front-line support person | Clear queue; answer quickly and correctly | Searching docs; context switching |
| **Supervisor** (Sam) | Team lead | Hit SLAs; balance workload; control risky actions | No visibility until a customer complains |
| **Tenant Admin** (Alex) | Sets up SupportFlow for their company | Configure team, SLAs, KB; control costs | Complex setup |
| **Platform Operator** (us) | Runs SupportFlow itself | Onboard tenants; keep the system healthy | Noisy tenants affecting others |

## 5. User stories

Format: **As a** *persona*, **I want** *something*, **so that** *benefit*.
Acceptance criteria use **Given / When / Then**, which become automated tests later.
Priority uses **MoSCoW**: **M**ust / **S**hould / **C**ould / **W**on't (this release).

### 5.1 Onboarding & access (modules: identity, tenancy)

| ID | Story | Pri |
|---|---|---|
| ON-1 | As Alex, I want to sign up my company and become its admin, so that my team can start using SupportFlow. (Changed 2026-12-10: one company per installation, set up at first start; a super admin creates the platform admin, who configures the company and branding, and the ticket admin, who creates the team and clients. No public sign-up.) | M |
| ON-2 | As Alex, I want to add agents, supervisors and clients myself and hand them a one-time password they must change at first sign-in, so that only people I choose get access. (Changed 2026-12-08: replaces email invitations and customer self-signup; sign-in is by username, customers use their email.) | M |
| ON-3 | As Chris, I want to sign up / log in to Acme's support portal, so that I can raise and track issues. An account is **required**: every ticket belongs to a known customer. | M |
| ON-4 | As any user, I want to reset my password, so that I'm not locked out. | S |
| ON-5 | As Alex, I want users to log in with Google/Microsoft (SSO), so that we don't manage passwords. | C |

**ON-3 acceptance:**
- Given Chris signs up on Acme's portal, Then Chris becomes a Customer of **Acme only** and can never pick another tenant.
- Given Chris is logged in, When Chris requests any data of another tenant, Then the response is `404` (not `403`, so other tenants' existence isn't revealed).

### 5.2 Tickets (modules: tickets, customers, conversations, files)

| ID | Story | Pri |
|---|---|---|
| TK-1 | As Chris, I want to raise a ticket with subject, description and attachments, so that my issue is recorded. | M |
| TK-2 | As Chris, I want to see my tickets and their status, so that I don't need to chase. | M |
| TK-3 | As Priya, I want a queue of tickets filtered by status, priority and assignee, so that I know what to work on. | M |
| TK-4 | As Priya, I want to reply publicly or add an internal note, so that I can talk to Chris and to my team separately. | M |
| TK-5 | As Priya, I want to change status, priority and assignee, so that the ticket reflects reality. | M |
| TK-6 | As Chris, I want an email when an agent replies, so that I don't have to keep checking. | M |
| TK-7 | As Chris, I want to email support@acme and have it become a ticket, so that I don't need the portal. | S |
| TK-8 | As Priya, I want to merge duplicate tickets, so that one issue is handled once. | C |

**Ticket lifecycle:**

```
NEW ──assign──▶ OPEN ──reply asks customer──▶ PENDING (waiting on customer)
                 ▲  │                              │
                 └──┼──── customer replies ────────┘
                    ▼
                RESOLVED ──7 days no reply──▶ CLOSED
                    │
                    └── customer replies ──▶ OPEN (reopened)
```

**TK-4 acceptance:** Given an internal note exists, When Chris views the ticket (UI **or** API), Then the note is never returned.

### 5.3 SLAs (module: sla)

| ID | Story | Pri |
|---|---|---|
| SL-1 | As Alex, I want to define SLA policies per customer tier (e.g. Enterprise: first reply 1h, resolve 8h), so that deadlines match contracts. | M |
| SL-2 | As Priya, I want to see time remaining on each ticket, so that I work on the most urgent first. | M |
| SL-3 | As Sam, I want an alert *before* a breach (e.g. at 80% of time used), so that I can intervene. | M |
| SL-4 | As Sam, I want the SLA clock to pause while a ticket is PENDING, so that agents aren't penalised for waiting on the customer. | S |
| SL-5 | As Alex, I want SLAs counted in business hours only, so that weekends don't count. | C |

**Default tiers (configurable):**

| Tier | First response | Resolution |
|---|---|---|
| Enterprise | 1 h | 8 h |
| Business | 4 h | 24 h |
| Standard | 24 h | 72 h |

### 5.4 Knowledge base & AI (modules: knowledge, ai, support-ai)

| ID | Story | Pri |
|---|---|---|
| AI-1 | As Alex, I want to add and edit KB articles, so that the AI and agents have verified answers. | M |
| AI-2 | As Priya, I want AI to suggest a reply **with citations to KB articles**, so that I answer faster and correctly. | M |
| AI-3 | As Priya, I want AI to suggest category and priority for new tickets, so that triage is faster. | S |
| AI-4 | As Priya, I want a summary of a long ticket, so that I can pick it up quickly. | S |
| AI-5 | As Chris, I want suggested KB articles while I type my ticket, so that I might solve it myself (deflection). | C |
| AI-6 | As Alex, I want to see AI usage and cost per month, so that spend is controlled. | S |
| AI-7 | As Priya, I want AI suggestions to take the customer's history into account (past tickets, tier, products), so that replies are personalised. | S |
| AI-8 | As Alex, I want to choose the AI provider (Claude, OpenAI, Gemini, … or a self-hosted model such as Llama), so that we control cost, quality and data location. | S |

**AI-2 acceptance (the core promise):**
- Given no KB passage is relevant enough, Then the AI says it doesn't know, and suggests no reply text, rather than guessing.
- Every factual sentence in a suggestion links to a KB article the agent can open.
- An AI suggestion is **never sent automatically**; an agent must send it.
- The UI always shows that a suggestion is AI-generated.

**AI-7 acceptance:** Customer history used by the AI comes **only from the same tenant and the same customer**,
and personal data sent to the AI provider is limited to what the suggestion needs (data minimisation, GDPR).

### 5.5 Approvals (module: approvals)

| ID | Story | Pri |
|---|---|---|
| AP-1 | As Priya, I want AI to propose actions (e.g. "issue 15% service credit", "escalate to engineering"), so that I don't have to look up policy. | S |
| AP-2 | As Sam, I want risky actions to wait for my approval, so that nothing costly happens by mistake. | S |
| AP-3 | As Alex, I want to choose which actions need approval, so that it fits our policy. | C |

### 5.6 Reporting & audit (modules: audit, support analytics)

| ID | Story | Pri |
|---|---|---|
| RP-1 | As Sam, I want a dashboard (open tickets, SLA compliance %, workload per agent), so that I can manage the team. | M |
| RP-2 | As Alex, I want an audit log of who did what (logins, changes, approvals), so that we can investigate issues. | M |
| RP-3 | As Sam, I want CSAT: a 1–5 rating customers give after resolution, so that I can measure quality. | C |

### 5.7 Platform operator

| ID | Story | Pri |
|---|---|---|
| OP-1 | As Operator, I want to see all tenants and suspend one, so that I can handle abuse or non-payment. | S |
| OP-2 | As Operator, I want health and metrics dashboards, so that I spot problems before tenants do. | S |

## 6. MVP scope

**MVP = all "M" stories.** That's enough for a real company to run support on it.

| In MVP | After MVP |
|---|---|
| Sign-up, invites, roles | SSO, password reset (S) |
| Tickets, replies, internal notes, attachments | Email-to-ticket (TK-7) |
| SLA policies, timers, pre-breach alerts | SLA pause, business hours |
| Email notifications (outbound) | CSAT, merge duplicates |
| KB articles + AI reply with citations | Triage, summaries, AI proposals + approvals |
| Dashboard, audit log | Operator console, AI cost dashboard |

**Won't do (this release):** live chat, phone/voice, social media channels, billing/payments,
mobile apps, public marketplace/integrations.

## 7. Non-functional requirements

| Area | Requirement |
|---|---|
| **Isolation** | No tenant can ever read or change another tenant's data. Tested automatically on every endpoint. |
| **Scale target** | 500 tenants · 5,000 agents · 1M tickets · 50 requests/sec sustained. |
| **Performance** | API p95 < 300 ms (excluding AI calls); AI suggestion < 10 s. |
| **Availability** | 99.5% (portfolio hosting); architecture must allow 99.9% later. |
| **Horizontal scale** | App is stateless; running N copies must work (no in-memory sessions, locks or rate limits). |
| **Security** | OWASP Top 10 addressed; passwords hashed; all traffic HTTPS; secrets never in git. |
| **Privacy** | Customer data can be exported and deleted on request (GDPR). AI provider must not train on tenant data. |
| **Auditability** | Security-relevant and AI actions logged, kept 1 year. |
| **AI cost** | Per-tenant monthly AI budget; hard stop when exceeded. |
| **Accessibility** | UI meets WCAG 2.1 AA basics (keyboard navigation, contrast, labels). |

## 8. Business model (if sold)

- **SaaS, per-agent seat pricing** (the industry standard, as used by Zendesk and Freshdesk).
- Indicative: Free (1 agent, no AI) · Team €15/agent/mo · Pro €35/agent/mo (AI + approvals).
- AI usage beyond a fair-use quota billed per 1,000 suggestions.
- **Differentiator vs. competitors:** grounded AI with citations + approval gates + full audit,
  aimed at regulated or contract-heavy B2B support (SaaS, fintech, IT services).

## 9. Story → module map

| Module | Kind | Stories |
|---|---|---|
| identity | generic | ON-1..5 |
| tenancy | generic | ON-1, ON-3, OP-1 |
| audit | generic | RP-2 |
| notifications | generic | TK-6, SL-3 |
| files | generic | TK-1 |
| ai | generic | AI-2..8 |
| knowledge | generic | AI-1, AI-2, AI-5 |
| approvals | generic | AP-1..3 |
| customers / tickets / conversations | product | TK-1..8 |
| sla | product | SL-1..5 |
| support-ai | product | AI-2..4, AI-7, AP-1 |
| support analytics | product | RP-1, RP-3 |

## 10. Decisions (resolved 2026-12-08)

| # | Question | Decision |
|---|---|---|
| 1 | Customer accounts? | **Account required.** Every ticket is tied to a known customer, so history can be tracked and used for personalised AI replies (AI-7). |
| 2 | Supervisor a separate role? | **Yes.** Roles: `CUSTOMER`, `AGENT`, `SUPERVISOR`, `TENANT_ADMIN`, plus `PLATFORM_OPERATOR`. |
| 3 | SLA clock | **24/7 for MVP**; business hours added in Phase 18 (SL-5), chosen per policy. |
| 4 | LLM provider | **Provider-agnostic** (AI-8). Must support hosted APIs (Claude, OpenAI, Gemini, …) and self-hosted open models (e.g. Llama via Ollama/vLLM). Options evaluated in Phase 6. |
| 5 | Keep pricing section? | **Yes.** |
