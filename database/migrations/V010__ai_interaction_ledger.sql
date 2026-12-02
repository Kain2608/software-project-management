-- PR #59 review / BUG-D73-01 / BR-10: recommendation ledger behind sasms_bi.issue, record_event and
-- interaction_metrics (called by AiInteractionDataAccess and the store dashboard since PR #58).
-- Builds on V009 sasms.ai_recommendation_events; adds no table. The migration runner owns the transaction.
--
-- Contract enforced here, not in the client:
--  * every SHOWN/ACCEPTED event names a recommendation_id issued by sasms_bi.issue to the same actor,
--    store and warehouse (no free-form per-SKU events);
--  * ACCEPTED requires an earlier SHOWN for the same recommendation;
--  * at most one SHOWN and one ACCEPTED per recommendation (unique index), so a retry or a second request is
--    idempotent and ACCEPTED can never exceed SHOWN: the acceptance rate is bounded by 100 %;
--  * sasms_app can no longer insert rows directly; it only executes the three functions.
-- Rows written by V009 without recommendation_id are kept (append-only) but are not counted.

ALTER TABLE sasms.ai_recommendation_events
 ADD COLUMN recommendation_id uuid,
 ADD COLUMN issued_source text;

ALTER TABLE sasms.ai_recommendation_events
 DROP CONSTRAINT ai_recommendation_events_event_type_check,
 ADD CONSTRAINT ai_recommendation_events_event_type_check
  CHECK (event_type IN ('ISSUED','SHOWN','ACCEPTED')),
 DROP CONSTRAINT ai_recommendation_events_source_check,
 ADD CONSTRAINT ai_recommendation_events_source_check
  CHECK (source IN ('LLM','CACHE','RULE','MOCK')),
 ADD CONSTRAINT ck_ai_events_ledger_rows
  CHECK (event_type <> 'ISSUED' OR recommendation_id IS NOT NULL);

-- One row per (recommendation, event type): ISSUED, SHOWN and ACCEPTED each at most once.
CREATE UNIQUE INDEX ux_ai_events_recommendation_type
 ON sasms.ai_recommendation_events(recommendation_id,event_type) WHERE recommendation_id IS NOT NULL;

COMMENT ON COLUMN sasms.ai_recommendation_events.recommendation_id IS
 'Issued by sasms_bi.issue for one suggested product in one cross-sell answer; SHOWN/ACCEPTED rows reuse it.';
COMMENT ON COLUMN sasms.ai_recommendation_events.issued_source IS
 'Response source label given to the POS (AI, CACHE, RULE_FALLBACK, MOCK); source keeps the V009 vocabulary.';

-- Writes go through the functions only.
REVOKE INSERT ON sasms.ai_recommendation_events FROM sasms_app;
REVOKE SELECT ON sasms.ai_recommendation_events FROM sasms_app;

CREATE SCHEMA IF NOT EXISTS sasms_bi;
REVOKE ALL ON SCHEMA sasms_bi FROM PUBLIC;

-- Issues one recommendation_id per suggested product. p_source is the POS response source.
CREATE FUNCTION sasms_bi.issue(p_actor uuid, p_store uuid, p_warehouse uuid, p_products uuid[], p_source text)
RETURNS TABLE(product_id uuid, recommendation_id uuid)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, sasms AS $$
#variable_conflict use_column
DECLARE
 v_source text;
BEGIN
 IF p_actor IS NULL OR p_store IS NULL OR p_warehouse IS NULL OR p_products IS NULL THEN
  RAISE EXCEPTION 'actor, store, warehouse and products are required' USING ERRCODE = 'SF400';
 END IF;
 IF cardinality(p_products) = 0 OR cardinality(p_products) > 20 THEN
  RAISE EXCEPTION 'between 1 and 20 products can be issued' USING ERRCODE = 'SF400';
 END IF;
 IF NOT sasms.has_permission(p_actor,'ai.use',p_store) THEN
  RAISE EXCEPTION 'ai.use is required for the store' USING ERRCODE = '42501';
 END IF;
 IF NOT EXISTS (SELECT 1 FROM sasms.warehouses w WHERE w.id = p_warehouse AND w.store_id = p_store) THEN
  RAISE EXCEPTION 'warehouse does not belong to the store' USING ERRCODE = '42501';
 END IF;
 v_source := CASE upper(p_source) WHEN 'AI' THEN 'LLM' WHEN 'CACHE' THEN 'CACHE'
                                  WHEN 'RULE_FALLBACK' THEN 'RULE' WHEN 'MOCK' THEN 'MOCK' END;
 IF v_source IS NULL THEN
  RAISE EXCEPTION 'source must be AI, CACHE, RULE_FALLBACK or MOCK' USING ERRCODE = 'SF400';
 END IF;
 IF (SELECT count(*) FROM sasms.products p WHERE p.id = ANY(p_products))
    <> (SELECT count(DISTINCT x) FROM unnest(p_products) x) THEN
  RAISE EXCEPTION 'unknown product' USING ERRCODE = 'SF400';
 END IF;
 RETURN QUERY
  INSERT INTO sasms.ai_recommendation_events AS e
   (event_type,store_id,warehouse_id,product_id,source,actor_id,recommendation_id,issued_source)
  SELECT 'ISSUED',p_store,p_warehouse,x.pid,v_source,p_actor,gen_random_uuid(),upper(p_source)
  FROM (SELECT DISTINCT unnest(p_products) AS pid) x
  RETURNING e.product_id, e.recommendation_id;
END $$;

-- Records SHOWN or ACCEPTED for an issued recommendation. Returns RECORDED, or DUPLICATE for a repeat.
CREATE FUNCTION sasms_bi.record_event(p_actor uuid, p_store uuid, p_warehouse uuid, p_recommendation uuid,
                                      p_kind text)
RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, sasms AS $$
DECLARE
 v_kind text := upper(p_kind);
 v_issued sasms.ai_recommendation_events%ROWTYPE;
 v_rows integer;
BEGIN
 IF v_kind IS NULL OR v_kind NOT IN ('SHOWN','ACCEPTED') THEN
  RAISE EXCEPTION 'event type must be SHOWN or ACCEPTED' USING ERRCODE = 'SF400';
 END IF;
 IF p_actor IS NULL OR p_store IS NULL OR p_warehouse IS NULL OR p_recommendation IS NULL THEN
  RAISE EXCEPTION 'actor, store, warehouse and recommendation are required' USING ERRCODE = 'SF400';
 END IF;
 IF NOT sasms.has_permission(p_actor,'ai.use',p_store) THEN
  RAISE EXCEPTION 'ai.use is required for the store' USING ERRCODE = '42501';
 END IF;
 SELECT * INTO v_issued FROM sasms.ai_recommendation_events e
  WHERE e.recommendation_id = p_recommendation AND e.event_type = 'ISSUED';
 -- Same answer for "unknown" and "issued to someone else / another store": nothing to probe.
 IF NOT FOUND OR v_issued.actor_id <> p_actor OR v_issued.store_id <> p_store
    OR v_issued.warehouse_id <> p_warehouse THEN
  RAISE EXCEPTION 'recommendation not found' USING ERRCODE = 'P0002';
 END IF;
 IF v_issued.created_at < now() - interval '1 day' THEN
  RAISE EXCEPTION 'recommendation expired' USING ERRCODE = 'SF409';
 END IF;
 IF v_kind = 'ACCEPTED' AND NOT EXISTS (
     SELECT 1 FROM sasms.ai_recommendation_events e
     WHERE e.recommendation_id = p_recommendation AND e.event_type = 'SHOWN') THEN
  RAISE EXCEPTION 'ACCEPTED requires SHOWN first' USING ERRCODE = 'SF409';
 END IF;
 INSERT INTO sasms.ai_recommendation_events
  (event_type,store_id,warehouse_id,product_id,source,actor_id,recommendation_id,issued_source)
 VALUES (v_kind,v_issued.store_id,v_issued.warehouse_id,v_issued.product_id,v_issued.source,p_actor,
         p_recommendation,v_issued.issued_source)
 ON CONFLICT (recommendation_id,event_type) WHERE recommendation_id IS NOT NULL DO NOTHING;
 GET DIAGNOSTICS v_rows = ROW_COUNT;
 RETURN CASE WHEN v_rows = 1 THEN 'RECORDED' ELSE 'DUPLICATE' END;
END $$;

-- Dashboard counts for [p_from, p_to): recommendations SHOWN in the range, and how many of those were ACCEPTED
-- (at any time). Grouped by the POS response source label. ACCEPTED <= SHOWN for every row by construction.
CREATE FUNCTION sasms_bi.interaction_metrics(p_actor uuid, p_store uuid, p_from timestamptz, p_to timestamptz)
RETURNS TABLE(source text, shown bigint, accepted bigint)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, sasms AS $$
#variable_conflict use_column
BEGIN
 IF p_store IS NULL OR p_from IS NULL OR p_to IS NULL OR p_to <= p_from THEN
  RAISE EXCEPTION 'store and a non-empty range are required' USING ERRCODE = 'SF400';
 END IF;
 IF NOT sasms.has_permission(p_actor,'reports.read',p_store) THEN
  RAISE EXCEPTION 'reports.read is required for the store' USING ERRCODE = '42501';
 END IF;
 RETURN QUERY
  SELECT s.issued_source, count(*)::bigint,
         count(*) FILTER (WHERE EXISTS (
           SELECT 1 FROM sasms.ai_recommendation_events a
           WHERE a.recommendation_id = s.recommendation_id AND a.event_type = 'ACCEPTED'))::bigint
  FROM sasms.ai_recommendation_events s
  WHERE s.store_id = p_store AND s.event_type = 'SHOWN' AND s.recommendation_id IS NOT NULL
    AND s.created_at >= p_from AND s.created_at < p_to
  GROUP BY s.issued_source
  ORDER BY s.issued_source;
END $$;

REVOKE ALL ON FUNCTION sasms_bi.issue(uuid,uuid,uuid,uuid[],text),
 sasms_bi.record_event(uuid,uuid,uuid,uuid,text),
 sasms_bi.interaction_metrics(uuid,uuid,timestamptz,timestamptz) FROM PUBLIC;
DO $$
BEGIN
 IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='sasms_app') THEN
  GRANT USAGE ON SCHEMA sasms_bi TO sasms_app;
  GRANT EXECUTE ON FUNCTION sasms_bi.issue(uuid,uuid,uuid,uuid[],text),
   sasms_bi.record_event(uuid,uuid,uuid,uuid,text),
   sasms_bi.interaction_metrics(uuid,uuid,timestamptz,timestamptz) TO sasms_app;
 END IF;
END $$;

COMMENT ON SCHEMA sasms_bi IS
 'AI recommendation ledger API (V010). sasms_app may only execute these functions; they check ai.use / reports.read.';
