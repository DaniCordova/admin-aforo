create table landing_sections(key text primary key,capacity int not null check(capacity>0),layout text not null,display_order int unique not null);
insert into landing_sections values ('HERO',3,'CAROUSEL',1),('FEATURED',6,'LARGE_CARDS',2),('UPCOMING',10,'GRID',3);
create table landing_drafts(id int primary key check(id=1), revision bigint default 0,updated_by uuid references platform_users);
insert into landing_drafts(id) values(1);
create table landing_draft_placements(draft_id int references landing_drafts,organization_id uuid,event_id uuid,section text references landing_sections,position int check(position>0),primary key(draft_id,organization_id,event_id),unique(draft_id,section,position));
create table landing_versions(id uuid primary key default gen_random_uuid(),version bigint generated always as identity unique,snapshot jsonb not null,published_by uuid references platform_users,published_at timestamptz default now());
create table landing_state(id int primary key check(id=1),published_version_id uuid references landing_versions,epoch bigint not null default 0);
insert into landing_state(id) values(1);
create table event_visibility_overrides(organization_id uuid,event_id uuid,hidden boolean not null,reason text not null,revision bigint not null,actor uuid references platform_users,updated_at timestamptz default now(),primary key(organization_id,event_id));
create table promotions(id uuid primary key default gen_random_uuid(),organization_id uuid not null,event_id uuid not null,
 tier text not null check(tier in ('PREMIUM','FEATURED')),origin text not null, position int not null check(position>0),
 starts_at timestamptz not null,ends_at timestamptz not null,amount numeric(14,2) not null,currency text not null check(currency='MXN'),
 payment_status text not null,operational_status text default 'ENABLED' not null check(operational_status in ('ENABLED','PAUSED','CANCELLED')),
 revision bigint not null default 1,notes text,check(starts_at<ends_at),
 check((origin='PAID' and amount>0 and payment_status in ('PENDING','PAID')) or (origin='EDITORIAL' and amount=0 and payment_status='EXEMPT')));
create index promo_period on promotions(operational_status,starts_at,ends_at);
create index promo_event on promotions(organization_id,event_id);
create table promotion_payment_records(id uuid primary key default gen_random_uuid(),promotion_id uuid references promotions,status text not null,reference text not null,paid_at timestamptz not null,actor uuid references platform_users,created_at timestamptz default now());
create function reject_admin_mutation() returns trigger language plpgsql as $$ begin raise exception 'Immutable history'; end $$;
create trigger immutable_audit before update or delete on platform_audit_logs for each row execute function reject_admin_mutation();
create trigger immutable_versions before update or delete on landing_versions for each row execute function reject_admin_mutation();
create trigger immutable_payments before update or delete on promotion_payment_records for each row execute function reject_admin_mutation();
