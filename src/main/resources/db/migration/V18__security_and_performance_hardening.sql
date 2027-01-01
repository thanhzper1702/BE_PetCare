-- V18: Security hardening (JWT token revocation) & performance indexes

ALTER TABLE users ADD COLUMN IF NOT EXISTS token_version INTEGER NOT NULL DEFAULT 0;

-- Prevent duplicate verified reviews for the same order item (NULLs remain distinct in SQL)
CREATE UNIQUE INDEX IF NOT EXISTS uq_reviews_user_order_product
    ON reviews (user_id, order_id, product_id);

CREATE UNIQUE INDEX IF NOT EXISTS uq_reviews_user_order_service
    ON reviews (user_id, order_id, service_id);

-- Drop redundant duplicate index (idx_payment_transactions_order_status already exists from V7)
DROP INDEX IF EXISTS idx_txn_order_status;

-- Missing performance & audit lookup indexes
CREATE INDEX IF NOT EXISTS idx_reviews_user ON reviews (user_id);
CREATE INDEX IF NOT EXISTS idx_notifications_user_dedupe ON notifications (user_id, dedupe_key);
CREATE INDEX IF NOT EXISTS idx_pets_user ON pets (user_id);
CREATE INDEX IF NOT EXISTS idx_audit_anomalous_created ON security_audit_logs (is_anomalous, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_bookings_checked_in_staff ON bookings (checked_in_by_staff_id);
CREATE INDEX IF NOT EXISTS idx_tracking_events_occurred ON tracking_events (occurred_at DESC);
