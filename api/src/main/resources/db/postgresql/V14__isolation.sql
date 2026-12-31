-- Identity and agent enrollment lookups bootstrap the scope before domain data is read.
-- A missing transaction-local tenant must yield no rows.
ALTER TABLE audit ENABLE ROW LEVEL SECURITY;
CREATE POLICY audit_tenant_scope ON audit USING (tenant=current_setting('cloudscale.tenant',true));
ALTER TABLE workload ENABLE ROW LEVEL SECURITY;
CREATE POLICY workload_tenant_scope ON workload USING (
    cluster_id IN (SELECT id FROM cluster WHERE tenant=current_setting('cloudscale.tenant',true))
);
DO $$
DECLARE rel text;
BEGIN
  FOREACH rel IN ARRAY ARRAY['scaling_policy','recommendation','prediction','incident'] LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY',rel);
    EXECUTE format('CREATE POLICY tenant_scope ON %I USING (workload_id IN (SELECT id FROM workload))',rel);
  END LOOP;
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname='cloudscale_app') THEN
    REVOKE UPDATE,DELETE,TRUNCATE ON audit FROM cloudscale_app;
    REVOKE ALL ON flyway_schema_history FROM cloudscale_app;
    REVOKE ALL ON hourly_usage FROM cloudscale_app;
  END IF;
END $$;
