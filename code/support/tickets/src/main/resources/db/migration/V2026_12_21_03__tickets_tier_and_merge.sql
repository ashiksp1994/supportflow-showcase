-- SL-1: the requester's tier when the ticket was opened (a later tier change doesn't move promised deadlines).
alter table tickets add column tier varchar(20) not null default 'STANDARD';
-- TK-8: a duplicate points at the ticket it was merged into (and is CLOSED).
alter table tickets add column merged_into_id uuid references tickets (id);
alter table tickets add column merged_into_number bigint;
