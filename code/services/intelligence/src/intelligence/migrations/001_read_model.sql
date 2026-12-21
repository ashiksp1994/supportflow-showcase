-- Local read model: this service's own copy of conversations, built only from supportflow.tickets events.
-- Read-only for us and possibly a moment behind the Ticket service; we never ask Ticket for it.
create table ticket (
    ticket_id  uuid primary key,
    tenant_id  uuid not null,
    number     bigint not null,
    subject    text not null,
    created_at timestamptz not null
);

-- Public messages only (internal notes never reach this service). The opening description uses the ticket id.
create table message (
    id         uuid primary key,
    ticket_id  uuid not null references ticket,
    by_staff   boolean not null,
    body       text not null,
    at         timestamptz not null,
    drafted_at timestamptz  -- set once a draft (or "no match") was published: redelivered events skip the LLM
);
create index message_ticket_idx on message (ticket_id, at);
