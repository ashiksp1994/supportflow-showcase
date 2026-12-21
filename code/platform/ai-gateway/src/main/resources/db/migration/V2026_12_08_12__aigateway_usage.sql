CREATE TABLE ai_usage (
    id            UUID PRIMARY KEY,
    tenant_id     UUID         NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    feature       VARCHAR(50)  NOT NULL,
    model         VARCHAR(100) NOT NULL,
    input_tokens  BIGINT       NOT NULL,
    output_tokens BIGINT       NOT NULL,
    at            TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ai_usage_tenant_at_idx ON ai_usage (tenant_id, at);
