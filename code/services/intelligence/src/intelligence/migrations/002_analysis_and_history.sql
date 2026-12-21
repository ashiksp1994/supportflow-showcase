-- AI-7: whose ticket it is, so earlier tickets of the same customer (same tenant) can be used as history.
-- Tickets read before this migration keep a null requester and simply have no history.
alter table ticket add column requester_id uuid;
-- AI-4: the newest summary, kept as the history line for this customer's later tickets.
alter table ticket add column summary text;
create index ticket_requester_idx on ticket (tenant_id, requester_id, created_at desc);

-- Set once TicketAnalyzed was published for this message (like drafted_at for drafts).
alter table message add column analyzed_at timestamptz;
