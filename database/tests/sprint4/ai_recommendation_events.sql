-- V009 / BUG-D73-01 regression: POS telemetry table (SHOWN / ACCEPTED) used for the dashboard acceptance rate.
-- Owner creates synthetic stores/warehouses/actor; runtime assertions use sasms_app. Everything is rolled back.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL search_path=sasms,pg_catalog;
CREATE FUNCTION pg_temp.assert_true(label text,result boolean) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
 IF result IS DISTINCT FROM true THEN RAISE EXCEPTION 'FAIL: %',label; END IF;
 RAISE NOTICE 'PASS: %',label;
END $$;
CREATE FUNCTION pg_temp.expect_state(label text,statement text,expected text) RETURNS void LANGUAGE plpgsql AS $$
DECLARE actual text;
BEGIN
 BEGIN EXECUTE statement;
 EXCEPTION WHEN OTHERS THEN GET STACKED DIAGNOSTICS actual=RETURNED_SQLSTATE; END;
 IF actual IS DISTINCT FROM expected THEN RAISE EXCEPTION 'FAIL: % expected %, got %',label,expected,actual; END IF;
 RAISE NOTICE 'PASS: % (SQLSTATE %)',label,actual;
END $$;

DO $$
DECLARE store_a uuid:=gen_random_uuid(); store_b uuid:=gen_random_uuid();
 warehouse_a uuid:=gen_random_uuid(); warehouse_b uuid:=gen_random_uuid(); actor uuid:=gen_random_uuid();
BEGIN
 PERFORM pg_temp.assert_true('V009 event table is visible to the dashboard existence check',
  to_regclass('sasms.ai_recommendation_events') IS NOT NULL);
 PERFORM pg_temp.assert_true('V009 store/date index is valid and ready',EXISTS(
  SELECT 1 FROM pg_index i JOIN pg_class c ON c.oid=i.indexrelid JOIN pg_namespace n ON n.oid=c.relnamespace
  WHERE n.nspname='sasms' AND c.relname='ix_ai_events_s4_store_date' AND i.indisvalid AND i.indisready));
 PERFORM pg_temp.assert_true('event table stores no customer column',NOT EXISTS(
  SELECT 1 FROM information_schema.columns WHERE table_schema='sasms' AND table_name='ai_recommendation_events'
   AND column_name ILIKE '%customer%'));
 INSERT INTO sasms.stores(id,code,name,address) VALUES
  (store_a,'S4-AIEV-A-'||left(store_a::text,8),'Synthetic AI event store A','Synthetic'),
  (store_b,'S4-AIEV-B-'||left(store_b::text,8),'Synthetic AI event store B','Synthetic');
 INSERT INTO sasms.warehouses(id,store_id,code,name) VALUES
  (warehouse_a,store_a,'S4-AIEV-WA-'||left(warehouse_a::text,8),'Synthetic AI event warehouse A'),
  (warehouse_b,store_b,'S4-AIEV-WB-'||left(warehouse_b::text,8),'Synthetic AI event warehouse B');
 INSERT INTO sasms.users(id,email,full_name,is_active)
  VALUES(actor,'s4-aiev-'||left(actor::text,8)||'@example.invalid','Synthetic AI event cashier',true);
 PERFORM set_config('s4ev.store_a',store_a::text,true);
 PERFORM set_config('s4ev.store_b',store_b::text,true);
 PERFORM set_config('s4ev.warehouse_a',warehouse_a::text,true);
 PERFORM set_config('s4ev.warehouse_b',warehouse_b::text,true);
 PERFORM set_config('s4ev.actor',actor::text,true);
END $$;

SET LOCAL ROLE sasms_app;
DO $$
DECLARE store_a uuid:=current_setting('s4ev.store_a')::uuid; store_b uuid:=current_setting('s4ev.store_b')::uuid;
 warehouse_a uuid:=current_setting('s4ev.warehouse_a')::uuid; warehouse_b uuid:=current_setting('s4ev.warehouse_b')::uuid;
 actor uuid:=current_setting('s4ev.actor')::uuid; product uuid:='00000000-0000-4000-8000-000000000030';
 shown bigint; accepted bigint; event_id uuid;
BEGIN
 -- Same column list as JdbcAiEventRecorder.INSERT_SQL.
 INSERT INTO sasms.ai_recommendation_events(event_type,store_id,warehouse_id,product_id,source,actor_id) VALUES
  ('SHOWN',store_a,warehouse_a,product,'LLM',actor),('SHOWN',store_a,warehouse_a,product,'CACHE',actor),
  ('SHOWN',store_a,warehouse_a,product,'RULE',actor),('SHOWN',store_a,warehouse_a,product,'LLM',actor),
  ('ACCEPTED',store_a,warehouse_a,product,'LLM',actor),
  ('SHOWN',store_b,warehouse_b,product,'LLM',actor),('ACCEPTED',store_b,warehouse_b,product,'LLM',actor);
 PERFORM pg_temp.assert_true('runtime role inserts telemetry with the backend column list',
  (SELECT count(*)=7 FROM sasms.ai_recommendation_events WHERE actor_id=actor));
 -- Same predicate as JdbcStoreDashboardDataAccess.ACCEPTANCE_SQL.
 SELECT count(*) FILTER (WHERE e.event_type='SHOWN'),count(*) FILTER (WHERE e.event_type='ACCEPTED')
   INTO shown,accepted FROM sasms.ai_recommendation_events e
  WHERE e.store_id=store_a AND e.created_at>=now()-interval '1 hour' AND e.created_at<now()+interval '1 hour';
 PERFORM pg_temp.assert_true('dashboard acceptance query counts only this store (4 SHOWN, 1 ACCEPTED = 25%)',
  shown=4 AND accepted=1 AND round(accepted*100.0/shown,2)=25.00);
 SELECT count(*) INTO shown FROM sasms.ai_recommendation_events e
  WHERE e.store_id=store_a AND e.created_at>=now()+interval '1 hour' AND e.created_at<now()+interval '2 hours';
 PERFORM pg_temp.assert_true('rows outside the half-open range are not counted',shown=0);
 SELECT id INTO event_id FROM sasms.ai_recommendation_events WHERE actor_id=actor LIMIT 1;

 PERFORM pg_temp.expect_state('event_type outside SHOWN/ACCEPTED rejected',format(
  'INSERT INTO sasms.ai_recommendation_events(event_type,store_id,warehouse_id,product_id,source,actor_id) VALUES(%L,%L,%L,%L,%L,%L)',
  'CLICKED',store_a,warehouse_a,product,'LLM',actor),'23514');
 PERFORM pg_temp.expect_state('source outside LLM/CACHE/RULE rejected',format(
  'INSERT INTO sasms.ai_recommendation_events(event_type,store_id,warehouse_id,product_id,source,actor_id) VALUES(%L,%L,%L,%L,%L,%L)',
  'SHOWN',store_a,warehouse_a,product,'AI',actor),'23514');
 PERFORM pg_temp.expect_state('warehouse of another store rejected by composite FK',format(
  'INSERT INTO sasms.ai_recommendation_events(event_type,store_id,warehouse_id,product_id,source,actor_id) VALUES(%L,%L,%L,%L,%L,%L)',
  'SHOWN',store_a,warehouse_b,product,'LLM',actor),'23503');
 PERFORM pg_temp.expect_state('unknown product rejected',format(
  'INSERT INTO sasms.ai_recommendation_events(event_type,store_id,warehouse_id,product_id,source,actor_id) VALUES(%L,%L,%L,%L,%L,%L)',
  'SHOWN',store_a,warehouse_a,gen_random_uuid(),'LLM',actor),'23503');
 PERFORM pg_temp.expect_state('runtime role cannot choose id or created_at',format(
  'INSERT INTO sasms.ai_recommendation_events(id,event_type,store_id,warehouse_id,product_id,source,actor_id,created_at) VALUES(%L,%L,%L,%L,%L,%L,%L,%L)',
  gen_random_uuid(),'SHOWN',store_a,warehouse_a,product,'LLM',actor,'2020-01-01T00:00:00Z'),'42501');
 PERFORM pg_temp.expect_state('runtime role cannot update telemetry (append-only)',format(
  'UPDATE sasms.ai_recommendation_events SET event_type=%L WHERE id=%L','ACCEPTED',event_id),'42501');
 PERFORM pg_temp.expect_state('runtime role cannot delete telemetry (append-only)',format(
  'DELETE FROM sasms.ai_recommendation_events WHERE id=%L',event_id),'42501');
END $$;
RESET ROLE;
ROLLBACK;
