-- Contrato SQL para la próxima migración de plataforma de APP. No ejecutar desde ADMIN.
create table aforoadm.empresas (
 id uuid primary key references public.organizations(id),
 name varchar(200) not null, slug varchar(100) not null unique,
 email varchar(320) not null, phone varchar(20), status varchar(32) not null,
 datasource_key varchar(100) not null unique,
 created_at timestamptz not null, updated_at timestamptz not null, deleted_at timestamptz
);
create table aforoadm.usuarios (
 id uuid primary key, empresa_id uuid not null references aforoadm.empresas,
 full_name varchar(200) not null, email varchar(320) not null unique,
 phone varchar(20), role varchar(32) not null, status varchar(32) not null, created_by uuid,
 created_at timestamptz not null, updated_at timestamptz not null, deleted_at timestamptz,
 version bigint not null default 1 check(version>0),
 sync_status text not null default 'PENDING' check(sync_status in ('PENDING','APPLIED','FAILED')),
 synced_at timestamptz, check(email=lower(btrim(email)) and email<>''),
 unique(empresa_id,id),
 foreign key(empresa_id,created_by) references aforoadm.usuarios(empresa_id,id) deferrable initially deferred
);
create table aforoadm.eventos (
 id uuid primary key, empresa_id uuid not null references aforoadm.empresas,
 slug varchar(255) not null unique check(slug=lower(btrim(slug)) and slug<>''),
 title text not null, event_date timestamptz not null, event_timezone text not null,
 sales_starts_at timestamptz,sales_ends_at timestamptz,status text not null,
 banner_url text,currency varchar(3) not null,updated_at timestamptz not null,deleted_at timestamptz,
 version bigint not null default 1 check(version>0),
 sync_status text not null default 'PENDING' check(sync_status in ('PENDING','APPLIED','FAILED')),
 synced_at timestamptz, unique(empresa_id,id)
);
create index usuarios_tenant_estado on aforoadm.usuarios(empresa_id,sync_status,status);
create index eventos_tenant_estado on aforoadm.eventos(empresa_id,sync_status,status,event_date);
create function aforoadm.fijar_identidad() returns trigger language plpgsql as $$
begin
 if new.id<>old.id or new.empresa_id<>old.empresa_id then raise exception 'Identidad inmutable'; end if;
 return new;
end $$;
create trigger identidad_usuario before update on aforoadm.usuarios for each row execute function aforoadm.fijar_identidad();
create trigger identidad_evento before update on aforoadm.eventos for each row execute function aforoadm.fijar_identidad();
create table aforoadm.operaciones_tenant (
 operation_id uuid primary key, empresa_id uuid not null references aforoadm.empresas,
 tipo text not null check(tipo in ('USUARIO','EVENTO')), entidad_id uuid not null,
 version bigint not null check(version>0), operacion text not null, clave text not null, huella text not null,
 estado text not null default 'PENDING' check(estado in ('PENDING','PROCESSING','APPLIED','FAILED')),
 intentos int not null default 0 check(intentos>=0), proximo_intento timestamptz default now(),
 lease_until timestamptz, error_code text, created_at timestamptz default now(), updated_at timestamptz default now(),
 unique(empresa_id,operacion,clave),unique(tipo,entidad_id,version),
 usuario_id uuid generated always as (case when tipo='USUARIO' then entidad_id end) stored,
 evento_id uuid generated always as (case when tipo='EVENTO' then entidad_id end) stored,
 foreign key(empresa_id,usuario_id) references aforoadm.usuarios(empresa_id,id),
 foreign key(empresa_id,evento_id) references aforoadm.eventos(empresa_id,id)
);
create index pendientes_tenant on aforoadm.operaciones_tenant(estado,proximo_intento);
create unique index version_pendiente on aforoadm.operaciones_tenant(tipo,entidad_id) where estado<>'APPLIED';
create table aforoadm.conciliaciones_tenant (
 id uuid primary key,empresa_id uuid not null references aforoadm.empresas,
 inicio timestamptz not null, fin timestamptz,conteos jsonb not null,diferencias jsonb not null,resultado text not null
);
