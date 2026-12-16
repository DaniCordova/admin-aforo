-- Ejecutar como propietario conectado a aforo_platform. Crear roles LOGIN por canal seguro antes.
begin;
do $$ begin
 if current_database() <> 'aforo_platform' then raise exception 'Base incorrecta'; end if;
end $$;
create schema if not exists aforoadm;
revoke all on schema aforoadm from public;
grant usage,create on schema aforoadm to aforo_admin_migrator;
grant usage on schema aforoadm to aforo_admin_runtime;
alter default privileges for role aforo_admin_migrator in schema aforoadm
grant select,insert,update,delete on tables to aforo_admin_runtime;
alter default privileges for role aforo_admin_migrator in schema aforoadm
grant usage on sequences to aforo_admin_runtime;
commit;
