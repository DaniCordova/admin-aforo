create table platform_users(
 id uuid primary key default gen_random_uuid(), email_normalized varchar(320) unique not null,
 full_name varchar(200) not null, password_hash text, status text not null check(status in ('INVITED','ACTIVE','DISABLED')),
 revision bigint not null default 1, security_version bigint not null default 1,
 created_at timestamptz not null default now()
);
create table roles(name text primary key);
create table permissions(name text primary key);
create table role_permissions(role text references roles,permission text references permissions,primary key(role,permission));
create table user_roles(user_id uuid primary key references platform_users, role text not null references roles);
insert into roles values ('PLATFORM_ADMIN'),('CONTENT_MANAGER'),('AUDITOR');
insert into permissions values ('dashboard:read'),('catalog:read'),('landing:read'),('landing:write'),('landing:publish'),('promotions:read'),('promotions:write'),('promotions:payment_write'),('iam:read'),('iam:write'),('audit:read');
insert into role_permissions select r.name,p.name from roles r cross join permissions p
where r.name='PLATFORM_ADMIN' or p.name in ('dashboard:read','catalog:read','landing:read','promotions:read')
or (r.name='CONTENT_MANAGER' and p.name in ('landing:write','landing:publish','promotions:write'))
or (r.name='AUDITOR' and p.name='audit:read');
create table user_mfa(user_id uuid primary key references platform_users,encrypted_secret text not null,last_step bigint not null default -1,enabled_at timestamptz);
create table recovery_codes(user_id uuid references platform_users,code_hash text primary key,used_at timestamptz);
create table auth_tokens(token_hash text primary key,purpose text not null,user_id uuid not null references platform_users,expires_at timestamptz not null,consumed_at timestamptz, security_version bigint not null);
create table spring_session(primary_id char(36) primary key,session_id char(36) unique not null,creation_time bigint not null,last_access_time bigint not null,max_inactive_interval integer not null,expiry_time bigint not null,principal_name varchar(100));
create index session_expiry on spring_session(expiry_time);
create index adm_session_principal on spring_session(principal_name);
create table spring_session_attributes(session_primary_id char(36) references spring_session on delete cascade,attribute_name varchar(200),attribute_bytes bytea not null,primary key(session_primary_id,attribute_name));
create table platform_audit_logs(id bigint generated always as identity primary key,actor_id uuid references platform_users,action text not null,entity_type text not null,entity_id text,before_json jsonb,after_json jsonb,request_id text not null,created_at timestamptz default now());
create index audit_time on platform_audit_logs(created_at desc,actor_id);
create table idempotency_records(actor uuid references platform_users,operation text,key text,request_hash text not null,result jsonb not null,expires_at timestamptz not null,primary key(actor,operation,key));
