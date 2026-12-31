-- Existing products have no recorded creation date. Only timestamp future inserts.
ALTER TABLE products ADD COLUMN created_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE products ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP;

CREATE INDEX idx_order_items_product_order ON order_items(product_id, order_id);
