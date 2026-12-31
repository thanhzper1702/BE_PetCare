ALTER TABLE care_reminders ADD COLUMN email_failures INTEGER NOT NULL DEFAULT 0;
ALTER TABLE orders ADD COLUMN abandoned_email_failures INTEGER NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_order_created_at ON orders(created_at);
CREATE INDEX IF NOT EXISTS idx_booking_reporting_date ON bookings(booking_date, order_id);
CREATE INDEX IF NOT EXISTS idx_booking_order ON bookings(order_id);
CREATE INDEX IF NOT EXISTS idx_order_items_order ON order_items(order_id);
CREATE INDEX IF NOT EXISTS idx_txn_order_status ON payment_transactions(order_id, status);
CREATE INDEX IF NOT EXISTS idx_events_occurred_at ON tracking_events(occurred_at);
CREATE INDEX IF NOT EXISTS idx_events_order_name ON tracking_events(order_id, event_name);
CREATE INDEX IF NOT EXISTS idx_reminders_status_due ON care_reminders(status, due_date);
