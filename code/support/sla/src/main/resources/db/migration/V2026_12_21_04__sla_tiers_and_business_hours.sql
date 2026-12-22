-- SL-1: targets per customer tier × priority. Existing rows become the STANDARD tier's.
alter table sla_policies add column tier varchar(20) not null default 'STANDARD';
alter table sla_policies drop constraint sla_policies_tenant_id_priority_key;
alter table sla_policies add constraint sla_policies_tenant_tier_priority_key unique (tenant_id, tier, priority);
-- SL-5: a policy counts either 24/7 or in the company's business hours.
alter table sla_policies add column business_hours boolean not null default false;

-- SL-5: the company's working week (one row per tenant; none = Mon-Fri 09:00-17:00 UTC).
create table sla_schedules (
    id         uuid primary key,
    tenant_id  uuid        not null unique CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    time_zone  varchar(64) not null,
    work_days  varchar(80) not null,   -- e.g. MONDAY,TUESDAY,WEDNESDAY,THURSDAY,FRIDAY
    start_time time        not null,
    end_time   time        not null CHECK (start_time < end_time)
);

-- The tier the timer was opened with (SL-1) and its calendar (SL-5).
alter table sla_timers add column tier varchar(20) not null default 'STANDARD';
alter table sla_timers add column business_hours boolean not null default false;
