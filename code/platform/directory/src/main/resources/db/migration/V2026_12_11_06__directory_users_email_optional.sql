-- Admin accounts have no email (Identity, Phase 10).
alter table directory_users alter column email drop not null;
