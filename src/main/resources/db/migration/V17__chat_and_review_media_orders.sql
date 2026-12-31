-- Support chat media attachments (image/video up to 10MB), recent order attachment (within 7 days),
-- and product/service review media attachments (image/video up to 10MB).
-- Compatible with PostgreSQL and H2 PostgreSQL-mode.

ALTER TABLE support_messages
    ADD COLUMN attached_order_id UUID NULL REFERENCES orders(id) ON DELETE SET NULL;

ALTER TABLE support_messages
    ADD COLUMN attachments_json TEXT;

CREATE INDEX idx_support_messages_attached_order ON support_messages(attached_order_id);

ALTER TABLE reviews
    ADD COLUMN media_json TEXT;
