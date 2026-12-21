CREATE TABLE stored_files (
    id           UUID PRIMARY KEY,
    tenant_id    UUID         NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    owner_type   VARCHAR(50)  NOT NULL,
    owner_id     VARCHAR(100) NOT NULL,
    file_name    VARCHAR(120) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes   BIGINT       NOT NULL,
    storage_key  VARCHAR(400) NOT NULL UNIQUE,
    status       VARCHAR(20)  NOT NULL,
    uploaded_by  UUID,
    created_at   TIMESTAMPTZ  NOT NULL,
    version      BIGINT       NOT NULL
);
CREATE INDEX stored_files_owner_idx ON stored_files (tenant_id, owner_type, owner_id);
