-- SL-1: the client's tier, copied from Identity's UserUpserted. Older messages have no tier: STANDARD.
alter table directory_users add column tier varchar(20) not null default 'STANDARD';
