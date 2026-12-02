-- V009 + V010 / BUG-D73-01 regression: recommendation ledger (sasms_bi) behind the dashboard acceptance rate.
-- Owner creates synthetic stores/warehouses/users/roles; runtime assertions use sasms_app. Everything is rolled back.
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
 warehouse_a uuid:=gen_random_uuid(); warehouse_b uuid:=gen_random_uuid();
 cashier uuid:=gen_random_uuid(); other_cashier uuid:=gen_random_uuid(); analyst uuid:=gen_random_uuid();
BEGIN
 PERFORM pg_temp.assert_true('V009 event table and V010 ledger functions exist',
  to_regclass('sasms.ai_recommendation_events') IS NOT NULL
  AND to_regprocedure('sasms_bi.issue(uuid,uuid,uuid,uuid[],text)') IS NOT NULL
  AND to_regprocedure('sasms_bi.record_event(uuid,uuid,uuid,uuid,text)') IS NOT NULL
  AND to_regprocedure('sasms_bi.interaction_metrics(uuid,uuid,timestamp with time zone,timestamp with time zone)') IS NOT NULL);
 PERFORM pg_temp.assert_true('V010 unique (recommendation, event type) index is valid and ready',EXISTS(
  SELECT 1 FROM pg_index i JOIN pg_class c ON c.oid=i.indexrelid JOIN pg_namespace n ON n.oid=c.relnamespace
  WHERE n.nspname='sasms' AND c.relname='ux_ai_events_recommendation_type' AND i.indisunique AND i.indisvalid));
 PERFORM pg_temp.assert_true('ledger stores no customer column',NOT EXISTS(
  SELECT 1 FROM information_schema.columns WHERE table_schema='sasms' AND table_name='ai_recommendation_events'
   AND column_name ILIKE '%customer%'));
 INSERT INTO sasms.stores(id,code,name,address) VALUES
  (store_a,'S4-AIEV-A-'||left(store_a::text,8),'Synthetic AI event store A','Synthetic'),
  (store_b,'S4-AIEV-B-'||left(store_b::text,8),'Synthetic AI event store B','Synthetic');
 INSERT INTO sasms.warehouses(id,store_id,code,name) VALUES
  (warehouse_a,store_a,'S4-AIEV-WA-'||left(warehouse_a::text,8),'Synthetic AI event warehouse A'),
  (warehouse_b,store_b,'S4-AIEV-WB-'||left(warehouse_b::text,8),'Synthetic AI event warehouse B');
 INSERT INTO sasms.users(id,email,full_name,is_active) VALUES
  (cashier,'s4-aiev-c-'||left(cashier::text,8)||'@example.invalid','Synthetic AI cashier A',true),
  (other_cashier,'s4-aiev-o-'||left(other_cashier::text,8)||'@example.invalid','Synthetic AI cashier A2',true),
  (analyst,'s4-aiev-r-'||left(analyst::text,8)||'@example.invalid','Synthetic AI store manager A',true);
 INSERT INTO sasms.user_roles(user_id,role_code,store_id) VALUES
  (cashier,'CASHIER',store_a),(other_cashier,'CASHIER',store_a),(analyst,'STORE_MANAGER',store_a);
 PERFORM set_config('s4ev.store_a',store_a::text,true);
 PERFORM set_config('s4ev.store_b',store_b::text,true);
 PERFORM set_config('s4ev.warehouse_a',warehouse_a::text,true);
 PERFORM set_config('s4ev.warehouse_b',warehouse_b::text,true);
 PERFORM set_config('s4ev.cashier',cashier::text,true);
 PERFORM set_config('s4ev.other_cashier',other_cashier::text,true);
 PERFORM set_config('s4ev.analyst',analyst::text,true);
END $$;

SET LOCAL ROLE sasms_app;
DO $$
DECLARE store_a uuid:=current_setting('s4ev.store_a')::uuid; store_b uuid:=current_setting('s4ev.store_b')::uuid;
 warehouse_a uuid:=current_setting('s4ev.warehouse_a')::uuid; warehouse_b uuid:=current_setting('s4ev.warehouse_b')::uuid;
 cashier uuid:=current_setting('s4ev.cashier')::uuid; other_cashier uuid:=current_setting('s4ev.other_cashier')::uuid;
 analyst uuid:=current_setting('s4ev.analyst')::uuid;
 tv uuid:='00000000-0000-4000-8000-000000000030'; hdmi uuid:='00000000-0000-4000-8000-000000000031';
 rec_tv uuid; rec_hdmi uuid; rec_rule uuid; issued integer; status text; status2 text;
 m_shown bigint; m_accepted bigint; m_sources text;
BEGIN
 -- Same call as AiInteractionDataAccess.issue.
 SELECT count(*) INTO issued FROM sasms_bi.issue(cashier,store_a,warehouse_a,ARRAY[tv,hdmi,tv],'AI');
 PERFORM pg_temp.assert_true('issue returns one recommendation per distinct product',issued=2);
 SELECT recommendation_id INTO rec_tv FROM sasms_bi.issue(cashier,store_a,warehouse_a,ARRAY[tv],'AI');
 SELECT recommendation_id INTO rec_hdmi FROM sasms_bi.issue(cashier,store_a,warehouse_a,ARRAY[hdmi],'AI');
 SELECT recommendation_id INTO rec_rule FROM sasms_bi.issue(cashier,store_a,warehouse_a,ARRAY[hdmi],'RULE_FALLBACK');

 PERFORM pg_temp.expect_state('ACCEPTED before SHOWN is rejected',format(
  'SELECT sasms_bi.record_event(%L,%L,%L,%L,%L)',cashier,store_a,warehouse_a,rec_tv,'ACCEPTED'),'SF409');
 status := sasms_bi.record_event(cashier,store_a,warehouse_a,rec_tv,'SHOWN');
 status2 := sasms_bi.record_event(cashier,store_a,warehouse_a,rec_tv,'SHOWN');
 PERFORM pg_temp.assert_true('repeated SHOWN is idempotent (RECORDED then DUPLICATE)',
  status='RECORDED' AND status2='DUPLICATE');
 status := sasms_bi.record_event(cashier,store_a,warehouse_a,rec_tv,'ACCEPTED');
 status2 := sasms_bi.record_event(cashier,store_a,warehouse_a,rec_tv,'accepted');
 PERFORM pg_temp.assert_true('repeated ACCEPTED is idempotent (RECORDED then DUPLICATE)',
  status='RECORDED' AND status2='DUPLICATE');
 PERFORM sasms_bi.record_event(cashier,store_a,warehouse_a,rec_hdmi,'SHOWN');
 PERFORM sasms_bi.record_event(cashier,store_a,warehouse_a,rec_rule,'SHOWN');

 PERFORM pg_temp.expect_state('recommendation issued to another cashier is not found',format(
  'SELECT sasms_bi.record_event(%L,%L,%L,%L,%L)',other_cashier,store_a,warehouse_a,rec_hdmi,'ACCEPTED'),'P0002');
 PERFORM pg_temp.expect_state('recommendation used with another warehouse is not found',format(
  'SELECT sasms_bi.record_event(%L,%L,%L,%L,%L)',cashier,store_a,warehouse_b,rec_hdmi,'ACCEPTED'),'P0002');
 PERFORM pg_temp.expect_state('unknown recommendation is not found',format(
  'SELECT sasms_bi.record_event(%L,%L,%L,%L,%L)',cashier,store_a,warehouse_a,gen_random_uuid(),'SHOWN'),'P0002');
 PERFORM pg_temp.expect_state('event type outside SHOWN/ACCEPTED rejected',format(
  'SELECT sasms_bi.record_event(%L,%L,%L,%L,%L)',cashier,store_a,warehouse_a,rec_hdmi,'CLICKED'),'SF400');
 PERFORM pg_temp.expect_state('issue without ai.use in the store is denied',format(
  'SELECT * FROM sasms_bi.issue(%L,%L,%L,ARRAY[%L]::uuid[],%L)',cashier,store_b,warehouse_b,tv,'AI'),'42501');
 PERFORM pg_temp.expect_state('issue with a warehouse of another store is denied',format(
  'SELECT * FROM sasms_bi.issue(%L,%L,%L,ARRAY[%L]::uuid[],%L)',cashier,store_a,warehouse_b,tv,'AI'),'42501');
 PERFORM pg_temp.expect_state('issue with an unknown product is rejected',format(
  'SELECT * FROM sasms_bi.issue(%L,%L,%L,ARRAY[%L]::uuid[],%L)',cashier,store_a,warehouse_a,gen_random_uuid(),'AI'),'SF400');

 -- Same call as JdbcStoreDashboardDataAccess.interactions.
 SELECT sum(shown),sum(accepted),string_agg(source||':'||accepted||'/'||shown,',' ORDER BY source)
   INTO m_shown,m_accepted,m_sources
   FROM sasms_bi.interaction_metrics(analyst,store_a,now()-interval '1 hour',now()+interval '1 hour');
 PERFORM pg_temp.assert_true('metrics count SHOWN recommendations and their ACCEPTED (1/3, per source)',
  m_shown=3 AND m_accepted=1 AND m_sources='AI:1/2,RULE_FALLBACK:0/1');
 SELECT count(*) INTO m_shown FROM sasms_bi.interaction_metrics(analyst,store_a,now()+interval '1 hour',now()+interval '2 hours');
 PERFORM pg_temp.assert_true('rows outside the half-open range are not counted',m_shown=0);
 PERFORM pg_temp.expect_state('metrics without reports.read are denied',format(
  'SELECT * FROM sasms_bi.interaction_metrics(%L,%L,now()-interval %L,now())',cashier,store_a,'1 hour'),'42501');
 PERFORM pg_temp.assert_true('no store has more ACCEPTED than SHOWN',NOT EXISTS(
  SELECT 1 FROM sasms_bi.interaction_metrics(analyst,store_a,now()-interval '1 hour',now()+interval '1 hour')
  WHERE accepted>shown));

 PERFORM pg_temp.expect_state('runtime role cannot insert ledger rows directly',format(
  'INSERT INTO sasms.ai_recommendation_events(event_type,store_id,warehouse_id,product_id,source,actor_id) VALUES(%L,%L,%L,%L,%L,%L)',
  'ACCEPTED',store_a,warehouse_a,tv,'LLM',cashier),'42501');
 PERFORM pg_temp.expect_state('runtime role cannot read ledger rows directly',
  'SELECT count(*) FROM sasms.ai_recommendation_events','42501');
 PERFORM pg_temp.expect_state('runtime role cannot update ledger rows (append-only)',format(
  'UPDATE sasms.ai_recommendation_events SET event_type=%L WHERE recommendation_id=%L','ACCEPTED',rec_hdmi),'42501');
 PERFORM pg_temp.expect_state('runtime role cannot delete ledger rows (append-only)',format(
  'DELETE FROM sasms.ai_recommendation_events WHERE recommendation_id=%L',rec_hdmi),'42501');
END $$;
RESET ROLE;

DO $$
BEGIN
 PERFORM pg_temp.assert_true('unique index blocks a second ACCEPTED even for the owner',(
  SELECT count(*)=1 FROM sasms.ai_recommendation_events
  WHERE actor_id=current_setting('s4ev.cashier')::uuid AND event_type='ACCEPTED'));
END $$;
ROLLBACK;
