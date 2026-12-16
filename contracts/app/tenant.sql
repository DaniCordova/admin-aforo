-- Contrato SQL para la serie tenant de APP.
create table recibos_operacion (
 operation_id uuid primary key, tipo text not null check(tipo in ('USUARIO','EVENTO')),
 entidad_id uuid not null, version bigint not null check(version>0),
 huella text not null, applied_at timestamptz not null default now(),
 unique(tipo,entidad_id,version)
);
