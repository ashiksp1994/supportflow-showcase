-- AP-3: per kind of action, does it run at once, wait for approval, or is it off?
CREATE TABLE approval_policies (
    id         UUID PRIMARY KEY,
    tenant_id  UUID        NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    kind       VARCHAR(50) NOT NULL,
    mode       VARCHAR(20) NOT NULL,   -- DIRECT, APPROVAL, OFF
    updated_by UUID        NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    UNIQUE (tenant_id, kind)
);

-- AP-2: one request per thing waiting for an OK. Decided once: PENDING -> APPROVED or REJECTED.
CREATE TABLE approval_requests (
    id           UUID PRIMARY KEY,
    tenant_id    UUID         NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    kind         VARCHAR(50)  NOT NULL,
    subject_id   UUID         NOT NULL,   -- what it is about, in the asking module's terms (an AI action proposal)
    description  VARCHAR(300) NOT NULL,
    requested_by UUID         NOT NULL,
    requested_at TIMESTAMPTZ  NOT NULL,
    status       VARCHAR(20)  NOT NULL,
    decided_by   UUID,
    decided_at   TIMESTAMPTZ,
    note         VARCHAR(500)
);
CREATE INDEX approval_requests_pending_idx ON approval_requests (tenant_id, status, requested_at);
