-- S4-03 / BUG-D73-01 / BR-10: persist POS telemetry for AI cross-sell suggestions.
-- SHOWN = a verified suggestion was displayed at the POS; ACCEPTED = the cashier pressed
-- "+ Thêm vào giỏ" for it. One row per product. The migration runner owns the transaction.
-- Append-only: the app may INSERT/SELECT, never UPDATE/DELETE. No customer data is stored.
CREATE TABLE sasms.ai_recommendation_events (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 event_type text NOT NULL CHECK (event_type IN ('SHOWN','ACCEPTED')),
 store_id uuid NOT NULL REFERENCES sasms.stores(id),
 warehouse_id uuid NOT NULL,
 product_id uuid NOT NULL REFERENCES sasms.products(id),
 source text NOT NULL CHECK (source IN ('LLM','CACHE','RULE')),
 actor_id uuid NOT NULL REFERENCES sasms.users(id),
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY (warehouse_id,store_id) REFERENCES sasms.warehouses(id,store_id)
);

-- The dashboard reads one store over a half-open created_at range and counts by type.
CREATE INDEX ix_ai_events_s4_store_date
 ON sasms.ai_recommendation_events(store_id,created_at) INCLUDE(event_type);

REVOKE ALL ON sasms.ai_recommendation_events FROM PUBLIC;
DO $$
BEGIN
 IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='sasms_app') THEN
  GRANT SELECT ON sasms.ai_recommendation_events TO sasms_app;
  GRANT INSERT (event_type,store_id,warehouse_id,product_id,source,actor_id)
   ON sasms.ai_recommendation_events TO sasms_app;
 END IF;
END $$;

COMMENT ON TABLE sasms.ai_recommendation_events IS
 'BUG-D73-01 / BR-10: append-only POS telemetry (SHOWN/ACCEPTED) per suggested product; acceptance rate = ACCEPTED/SHOWN per store and range. Not a sale and not revenue attribution.';
COMMENT ON COLUMN sasms.ai_recommendation_events.source IS
 'Origin of the suggestion list shown: LLM (model call), CACHE (cached model answer) or RULE (deterministic fallback).';
