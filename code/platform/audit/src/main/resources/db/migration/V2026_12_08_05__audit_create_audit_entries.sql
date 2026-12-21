CREATE TABLE audit_entries (
    id          UUID PRIMARY KEY,
    tenant_id   UUID         NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    occurred_at TIMESTAMPTZ  NOT NULL,
    actor_id    UUID,
    action      VARCHAR(100) NOT NULL,
    target_type VARCHAR(50),
    target_id   VARCHAR(100),
    details     TEXT
);
CREATE INDEX audit_entries_tenant_time_idx ON audit_entries (tenant_id, occurred_at DESC);
