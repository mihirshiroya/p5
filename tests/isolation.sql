-- Run via psql as the migration owner after smoke.py populated two organisations.
\set ON_ERROR_STOP on
BEGIN;
SELECT id AS tenant FROM organization WHERE name='owner' LIMIT 1 \gset
SET LOCAL ROLE cloudscale_app;
DO $$
BEGIN
    IF EXISTS(SELECT 1 FROM workload) OR EXISTS(SELECT 1 FROM audit) THEN
        RAISE EXCEPTION 'Unbound role can read scoped data';
    END IF;
    IF has_table_privilege(current_user,'audit','UPDATE,DELETE,TRUNCATE') THEN
        RAISE EXCEPTION 'Application can mutate audit entries';
    END IF;
END $$;
SELECT set_config('cloudscale.tenant', :'tenant', true);
DO $$
BEGIN
    IF NOT EXISTS(SELECT 1 FROM workload) OR NOT EXISTS(SELECT 1 FROM audit) THEN
        RAISE EXCEPTION 'Tenant cannot read own data';
    END IF;
    IF EXISTS(SELECT 1 FROM audit WHERE tenant<>current_setting('cloudscale.tenant')) THEN
        RAISE EXCEPTION 'Audit scope failed';
    END IF;
    BEGIN
        INSERT INTO audit(tenant,occurred,actor,action,detail)
            SELECT id,0,'probe','probe','probe' FROM organization WHERE id<>current_setting('cloudscale.tenant') LIMIT 1;
        RAISE EXCEPTION 'Cross-tenant insert accepted';
    EXCEPTION WHEN insufficient_privilege THEN
        NULL;
    END;
END $$;
ROLLBACK;
