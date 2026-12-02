-- Optional DBA provisioning in an isolated SASMS cluster. Requires CREATEROLE.
-- These are group roles, never public logins. Assign a real LOGIN via secret tooling.
\set ON_ERROR_STOP on
BEGIN;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sasms_app') THEN
        CREATE ROLE sasms_app NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sasms_reader') THEN
        CREATE ROLE sasms_reader NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname IN ('sasms_app','sasms_reader')
        AND (rolcanlogin OR rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)) THEN
        RAISE EXCEPTION 'Existing runtime roles have unsafe attributes; DBA review required';
    END IF;
END $$;
GRANT USAGE ON SCHEMA sasms TO sasms_app, sasms_reader;
GRANT SELECT ON ALL TABLES IN SCHEMA sasms TO sasms_app;
-- Browser/end users must never connect as sasms_app: business scopes are enforced by backend.
GRANT INSERT (id, code, idempotency_key, store_id, warehouse_id, customer_id, channel, created_by)
    ON sasms.sales_orders TO sasms_app;
GRANT INSERT, UPDATE, DELETE ON sasms.sales_order_items, sasms.order_devices, sasms.payments TO sasms_app;
-- S4-03: the AI engine audits what it recommended (D55 section 8.1). Insert only; rows are never edited by the app.
GRANT INSERT (source_product_id, recommended_product_id, source, score, model_version, expires_at)
    ON sasms.ai_recommendations TO sasms_app;
-- V009 / BUG-D73-01: POS telemetry is append-only. V009 grants this itself when the role already exists;
-- this covers roles created after V009. A baseline without V009 is left unchanged.
DO $$
BEGIN
    -- V010 replaces direct table access with the sasms_bi ledger functions; V009-only keeps the V009 grants.
    IF to_regprocedure('sasms_bi.record_event(uuid,uuid,uuid,uuid,text)') IS NOT NULL THEN
        REVOKE INSERT, SELECT ON sasms.ai_recommendation_events FROM sasms_app;
        GRANT USAGE ON SCHEMA sasms_bi TO sasms_app;
        GRANT EXECUTE ON FUNCTION sasms_bi.issue(uuid,uuid,uuid,uuid[],text),
            sasms_bi.record_event(uuid,uuid,uuid,uuid,text),
            sasms_bi.interaction_metrics(uuid,uuid,timestamptz,timestamptz) TO sasms_app;
    ELSIF to_regclass('sasms.ai_recommendation_events') IS NOT NULL THEN
        GRANT SELECT ON sasms.ai_recommendation_events TO sasms_app;
        GRANT INSERT (event_type, store_id, warehouse_id, product_id, source, actor_id)
            ON sasms.ai_recommendation_events TO sasms_app;
    END IF;
END $$;
GRANT EXECUTE ON FUNCTION sasms.receive_device(uuid,text,text,uuid),
    sasms.reserve_order(uuid,uuid), sasms.complete_sale(uuid,uuid), sasms.cancel_order(uuid,uuid) TO sasms_app;
GRANT SELECT ON sasms.brands, sasms.categories, sasms.products, sasms.product_images,
    sasms.stock_availability TO sasms_reader;
-- The future outbox worker needs its own narrowly scoped role/migration.
COMMIT;
