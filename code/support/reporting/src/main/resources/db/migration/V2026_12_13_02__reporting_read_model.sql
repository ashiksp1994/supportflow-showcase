-- RP-1 read model, filled only from Kafka (supportflow.tickets, .conversations, .sla). Rebuildable: empty the tables and
-- reset the consumer group "<app>-reporting" to the earliest offset (see docs/development.md).
-- Every column may arrive in any order (the topics aren't ordered against each other), so all are nullable.
CREATE TABLE reporting_tickets (
    ticket_id         UUID PRIMARY KEY,
    tenant_id         UUID NOT NULL,
    number            BIGINT,
    status            VARCHAR(20),
    priority          VARCHAR(20),
    assignee_id       UUID,
    created_at        TIMESTAMPTZ,
    first_response_at TIMESTAMPTZ,   -- first public staff reply
    resolved_at       TIMESTAMPTZ,   -- last move to RESOLVED (cleared when reopened)
    resolved_by       UUID,
    rating            SMALLINT,
    rated_at          TIMESTAMPTZ
);
CREATE INDEX reporting_tickets_tenant_status_idx ON reporting_tickets (tenant_id, status);

-- One outcome per ticket and SLA clock: MET (on time) or BREACHED. A breach is final.
CREATE TABLE reporting_sla (
    ticket_id  UUID        NOT NULL,
    kind       VARCHAR(20) NOT NULL,
    tenant_id  UUID        NOT NULL,
    outcome    VARCHAR(10) NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (ticket_id, kind)
);
CREATE INDEX reporting_sla_tenant_time_idx ON reporting_sla (tenant_id, decided_at);
