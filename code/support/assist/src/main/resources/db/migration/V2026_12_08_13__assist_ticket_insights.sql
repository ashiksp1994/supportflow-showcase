CREATE TABLE ticket_insights (
    ticket_id          UUID PRIMARY KEY REFERENCES tickets (id) ON DELETE CASCADE,
    tenant_id          UUID         NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    summary            VARCHAR(500) NOT NULL,
    category           VARCHAR(30)  NOT NULL,
    suggested_priority VARCHAR(20)  NOT NULL,
    reason             VARCHAR(500) NOT NULL,
    created_at         TIMESTAMPTZ  NOT NULL
);
