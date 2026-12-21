CREATE TABLE sla_policies (
    id                     UUID PRIMARY KEY,
    tenant_id              UUID        NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    priority               VARCHAR(20) NOT NULL,
    first_response_minutes INT         NOT NULL CHECK (first_response_minutes > 0),
    resolution_minutes     INT         NOT NULL CHECK (resolution_minutes > 0),
    UNIQUE (tenant_id, priority)
);

CREATE TABLE sla_timers (
    id             UUID PRIMARY KEY,
    tenant_id      UUID        NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    ticket_id      UUID        NOT NULL REFERENCES tickets (id) ON DELETE CASCADE,
    ticket_number  BIGINT      NOT NULL,
    kind           VARCHAR(20) NOT NULL,
    started_at     TIMESTAMPTZ NOT NULL,
    target_minutes INT         NOT NULL,
    paused_seconds BIGINT      NOT NULL,
    paused_at      TIMESTAMPTZ,
    warn_at        TIMESTAMPTZ NOT NULL,
    due_at         TIMESTAMPTZ NOT NULL,
    met_at         TIMESTAMPTZ,
    warned_at      TIMESTAMPTZ,
    breached_at    TIMESTAMPTZ,
    UNIQUE (ticket_id, kind)          -- also makes a re-delivered TicketCreated harmless
);
-- The scanner's two queries only ever look at running clocks: partial indexes keep them tiny.
CREATE INDEX sla_timers_warn_idx ON sla_timers (warn_at) WHERE met_at IS NULL AND paused_at IS NULL AND warned_at IS NULL;
CREATE INDEX sla_timers_due_idx ON sla_timers (due_at) WHERE met_at IS NULL AND paused_at IS NULL AND breached_at IS NULL;
