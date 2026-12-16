do $$ begin
 if exists(select 1 from pg_roles where rolname='aforo_admin_runtime') then
  revoke all on flyway_admin_history from aforo_admin_runtime;
  revoke update, delete on platform_audit_logs, landing_versions, promotion_payment_records from aforo_admin_runtime;
  revoke insert,update,delete on roles,permissions,role_permissions,landing_sections from aforo_admin_runtime;
 end if;
end $$;
