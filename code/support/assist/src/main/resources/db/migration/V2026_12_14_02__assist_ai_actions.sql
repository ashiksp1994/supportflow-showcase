-- AI-4 + AP-1: TicketAnalyzed events from the AI Intelligence service (summary + proposed actions).
CREATE TABLE ticket_analyses (
    id          UUID PRIMARY KEY,
    tenant_id   UUID         NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    ticket_id   UUID         NOT NULL REFERENCES tickets (id) ON DELETE CASCADE,
    trigger_id  UUID         NOT NULL,   -- the customer message it was made for
    summary     TEXT         NOT NULL,
    model       VARCHAR(100),
    created_at  TIMESTAMPTZ  NOT NULL,
    UNIQUE (ticket_id, trigger_id)       -- Kafka is at-least-once: a redelivered analysis is ignored
);
CREATE INDEX ticket_analyses_ticket_idx ON ticket_analyses (ticket_id, created_at DESC);

-- One proposed action. Nothing runs until a person applies it; the approval policy decides who must agree.
CREATE TABLE ai_actions (
    id           UUID PRIMARY KEY,
    tenant_id    UUID         NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    ticket_id    UUID         NOT NULL REFERENCES tickets (id) ON DELETE CASCADE,
    analysis_id  UUID         NOT NULL REFERENCES ticket_analyses (id) ON DELETE CASCADE,
    type         VARCHAR(30)  NOT NULL,   -- SET_PRIORITY, SET_PENDING, ESCALATE, SERVICE_CREDIT
    priority     VARCHAR(20),             -- SET_PRIORITY only
    percent      INTEGER CHECK (percent BETWEEN 1 AND 50),   -- SERVICE_CREDIT only; the database also refuses more
    reason       VARCHAR(300) NOT NULL,
    citations    TEXT         NOT NULL,   -- JSON array of {n, articleId, title, heading}
    status       VARCHAR(20)  NOT NULL,   -- PROPOSED, WAITING_APPROVAL, APPLIED, REJECTED, DISMISSED
    applied_by   UUID,                    -- who clicked Apply
    approval_id  UUID,
    decided_by   UUID,                    -- who approved / rejected / dismissed
    decided_at   TIMESTAMPTZ,
    created_at   TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ai_actions_ticket_idx ON ai_actions (ticket_id, created_at DESC);
