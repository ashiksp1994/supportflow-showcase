-- The thread of each ticket. ticket_id points into the Ticket service's database: no foreign key across services.
CREATE TABLE messages (
    id         UUID PRIMARY KEY,
    tenant_id  UUID        NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    ticket_id  UUID        NOT NULL,
    author_id  UUID        NOT NULL,
    body       TEXT        NOT NULL,
    internal   BOOLEAN     NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX messages_ticket_idx ON messages (ticket_id, created_at);

-- What Conversation needs to know about tickets (from supportflow.tickets): who may write, and whether it's closed.
CREATE TABLE conversation_tickets (
    id           UUID PRIMARY KEY,
    tenant_id    UUID        NOT NULL CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    number       BIGINT      NOT NULL,
    requester_id UUID        NOT NULL,
    status       VARCHAR(20) NOT NULL
);
