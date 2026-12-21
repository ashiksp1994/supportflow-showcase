-- Dev creates the extension as superuser (compose/postgres-init); this is a no-op there.
create extension if not exists vector;

create table article (
    id         uuid primary key,
    tenant_id  uuid not null,
    title      text not null,
    body       text not null,
    created_by uuid not null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index article_tenant_idx on article (tenant_id, updated_at desc);

-- One searchable piece of an article. Rewritten whenever the article changes.
create table chunk (
    id         bigint generated always as identity primary key,
    article_id uuid not null references article on delete cascade,
    tenant_id  uuid not null,
    position   int not null,
    heading    text,
    content    text not null,
    -- Full-text side of hybrid search; Postgres keeps it in sync.
    tsv        tsvector generated always as (to_tsvector('english', coalesce(heading, '') || ' ' || content)) stored,
    -- Meaning side; null until the embedding worker fills it.
    embedding  vector(768),
    claimed_at timestamptz
);
create index chunk_tsv_idx on chunk using gin (tsv);
create index chunk_embedding_idx on chunk using hnsw (embedding vector_cosine_ops);
create index chunk_pending_idx on chunk (id) where embedding is null;
create index chunk_article_idx on chunk (article_id);
