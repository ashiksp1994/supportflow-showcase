CREATE TABLE ticket_counters (
    tenant_id   UUID PRIMARY KEY CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    last_number BIGINT NOT NULL
);

CREATE TABLE tickets (
    id           UUID PRIMARY KEY,
    tenant_id    UUID         NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    number       BIGINT       NOT NULL,
    subject      VARCHAR(200) NOT NULL,
    description  TEXT         NOT NULL,
    status       VARCHAR(20)  NOT NULL,
    priority     VARCHAR(20)  NOT NULL,
    requester_id UUID         NOT NULL,
    assignee_id  UUID,
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL,
    resolved_at  TIMESTAMPTZ,
    version      BIGINT       NOT NULL,
    UNIQUE (tenant_id, number)
);
-- Shaped after the queries: the queue (tenant + status, newest first), "my tickets", and assignee filters.
CREATE INDEX tickets_queue_idx ON tickets (tenant_id, status, created_at DESC);
CREATE INDEX tickets_requester_idx ON tickets (tenant_id, requester_id, created_at DESC);
CREATE INDEX tickets_assignee_idx ON tickets (tenant_id, assignee_id);
