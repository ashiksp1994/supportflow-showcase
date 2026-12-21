# SupportFlow for business

**A help desk whose AI never makes things up and never acts without permission.**

## The problem

Small and mid-size companies often run support from shared inboxes and chat. That costs them:

| Pain | Business cost |
|---|---|
| Requests get lost or duplicated | Unhappy customers, churn |
| Nobody clearly owns an issue | Slow responses, blame |
| Deadlines (SLAs) promised in contracts are missed without anyone noticing | Penalties, service credits, lost renewals |
| Agents answer the same questions again and again | Wasted agent time, the biggest support cost |
| Generic AI chatbots invent answers | Wrong information, legal risk, lost trust |

## What SupportFlow does

- **One queue for every request.** Customers open tickets on the portal or by email and follow every reply. Agents
  filter, assign, reply publicly or in internal notes, and attach files.
- **Deadlines that can't slip quietly.** First-response and resolution clocks run per priority, pause while the
  team waits on the customer, and alert the supervisor *before* a breach as well as when one happens.
- **AI that cites its sources.** For each customer message the AI searches the company's own help articles and
  drafts a reply that links every claim to an article. When no article is relevant it says so instead of guessing.
  An agent reviews and sends every reply; nothing goes out automatically.
- **AI actions with approvals.** The AI summarises each ticket and proposes next steps from a fixed list: change
  priority, wait on the customer, escalate, or offer a service credit backed by a quoted policy. The company decides
  which actions need a supervisor's approval.
- **Customers help themselves.** While a customer types a new ticket, matching help articles appear.
- **Visibility for leads.** A supervisor dashboard (SLA %, workload, first response, opened vs. resolved), customer
  satisfaction ratings after resolution, and a full audit log of who did what.
- **Fits into existing tools.** Ticket events go out as signed webhooks to any system the company already uses.
- **Your brand.** Each installation shows the company's name, logo and sign-in page.

## Who uses it

| Role | What they do |
|---|---|
| Client | Opens tickets, follows replies, rates the help they got |
| Agent | Answers tickets with AI drafts and suggested actions |
| Supervisor | Watches the queue and SLAs, approves risky actions, curates help articles |
| Ticket admin | Runs the help desk: team and client accounts, SLA policies, AI budget, which actions need approval |
| Platform admin | Sets up the installation: company details, branding, integrations |
| Super admin | Creates the admin accounts |

## User stories

Priorities use MoSCoW (Must, Should, Could). Acceptance criteria are written as Given / When / Then and checked by
automated tests.

| ID | Story | Priority | Status |
|---|---|---|---|
| ON-1 | An installation is set up for one company with its admins | M | Done |
| ON-2 | Admins add agents, supervisors and clients with a one-time password | M | Done |
| ON-3 | Every ticket belongs to a known customer account | M | Done |
| ON-4 | Password reset by email | S | Done |
| ON-5 | Sign in with Google or Microsoft (SSO) | C | Planned |
| TK-1 | Raise a ticket with subject, description and attachments | M | Done |
| TK-2 | Customers see their tickets and status | M | Done |
| TK-3 | Agents get a queue filtered by status, priority and assignee | M | Done |
| TK-4 | Public replies and internal notes (notes never reach the customer, by UI or API) | M | Done |
| TK-5 | Change status, priority and assignee | M | Done |
| TK-6 | Email to the customer when an agent replies | M | Done |
| TK-7 | Email to support becomes a ticket | S | Done |
| TK-8 | Merge duplicate tickets | C | Planned |
| SL-1 | SLA policies per priority (per customer tier planned) | M | Done / tiers planned |
| SL-2 | Time remaining shown on each ticket | M | Done |
| SL-3 | Alert before a breach | M | Done |
| SL-4 | Clock pauses while waiting on the customer | S | Done |
| SL-5 | SLAs in business hours only | C | Planned |
| AI-1 | Help articles the AI and agents rely on | M | Done |
| AI-2 | Reply drafts with citations; no relevant article = no draft | M | Done |
| AI-3 | Suggested category and priority for new tickets | S | Done |
| AI-4 | Summary of a long ticket | S | Done |
| AI-5 | Suggested articles while a customer types | C | Done |
| AI-6 | AI usage and cost per month, with a budget | S | Done |
| AI-7 | Suggestions use the same customer's earlier tickets | S | Done |
| AI-8 | Choice of AI provider, hosted or self-hosted | S | Done |
| AP-1 | AI proposes actions such as a service credit or escalation | S | Done |
| AP-2 | Risky actions wait for a supervisor | S | Done |
| AP-3 | The company chooses which actions need approval | C | Done |
| RP-1 | Supervisor dashboard | M | Done |
| RP-2 | Audit log of logins, changes and approvals | M | Done |
| RP-3 | Customer satisfaction rating after resolution | C | Done |
| OP-1 | Operator console | S | Planned |
| OP-2 | Health and metrics dashboards | S | Done |

The full requirements (personas, acceptance criteria, non-functional targets) are in
[requirements.md](../code/docs/requirements.md).

## Why it is different

Most help desks bolt on a chatbot. SupportFlow is built around three promises for contract-heavy B2B support
(SaaS, fintech, IT services):

1. **Grounded:** the AI answers only from the company's verified articles, with citations.
2. **Controlled:** the AI proposes, people approve, and the company sets the rules.
3. **Accountable:** every sign-in, change, AI suggestion used or dismissed, and approval is in the audit log.

## Business model (if sold)

Per-agent seat pricing, the industry standard: Free (1 agent, no AI), Team about €15 per agent a month, Pro about
€35 per agent a month (AI and approvals). AI use beyond a fair-use quota billed per 1,000 suggestions.
