-- SL-1 / AI-7: the customer's support plan when the ticket was opened (ENTERPRISE, BUSINESS, STANDARD).
-- Tickets read before this migration keep null: the prompt then says nothing about a plan.
alter table ticket add column tier varchar(20);
