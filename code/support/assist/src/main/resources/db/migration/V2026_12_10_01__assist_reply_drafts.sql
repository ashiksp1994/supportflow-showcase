-- AI-2: reply drafts from the AI Intelligence service (Kafka topic supportflow.ai). Suggestions only:
-- an agent uses (then edits and sends) or dismisses each one.
CREATE TABLE reply_drafts (
    id             UUID PRIMARY KEY,
    tenant_id      UUID         NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    ticket_id      UUID         NOT NULL REFERENCES tickets (id) ON DELETE CASCADE,
    trigger_id     UUID         NOT NULL,   -- the customer message it answers (ticket id = the opening description)
    outcome        VARCHAR(20)  NOT NULL,   -- DRAFTED, NO_MATCH, NO_ANSWER
    reply          TEXT,
    citations      TEXT         NOT NULL,   -- JSON array of {n, articleId, title, heading}
    model          VARCHAR(100),
    status         VARCHAR(20)  NOT NULL,   -- SUGGESTED, USED, DISMISSED (feeds the eval set later)
    created_at     TIMESTAMPTZ  NOT NULL,
    decided_at     TIMESTAMPTZ,
    decided_by     UUID,
    UNIQUE (ticket_id, trigger_id)          -- Kafka is at-least-once: a redelivered draft is ignored
);
CREATE INDEX reply_drafts_ticket_idx ON reply_drafts (ticket_id, created_at DESC);
