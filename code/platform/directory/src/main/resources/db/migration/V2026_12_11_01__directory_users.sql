-- A copy of Identity's users (topic supportflow.users). Identity owns the data; this table is rebuilt from Kafka.
create table directory_users (
    id        uuid primary key,
    tenant_id uuid         not null CHECK (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    username  varchar(320) not null,
    email     varchar(320) not null,
    name      varchar(200) not null,
    role      varchar(20)  not null
);
create index directory_users_tenant_role on directory_users (tenant_id, role);
