-- One independent offer per product and time window. Store normal prices on products.
CREATE TABLE flash_sales (
    id UUID PRIMARY KEY,
    product_id UUID NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    name VARCHAR(160) NOT NULL,
    sale_price NUMERIC(14,2) NOT NULL CHECK (sale_price > 0),
    starts_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ends_at TIMESTAMP WITH TIME ZONE NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    quota INTEGER NOT NULL CHECK (quota > 0),
    sold INTEGER NOT NULL DEFAULT 0 CHECK (sold >= 0 AND sold <= quota),
    per_customer INTEGER CHECK (per_customer > 0),
    CHECK (ends_at > starts_at)
);
CREATE INDEX idx_sale_window ON flash_sales(product_id, starts_at, ends_at);
ALTER TABLE order_items ADD COLUMN flash_sale_id UUID REFERENCES flash_sales(id);
CREATE INDEX idx_sale_item ON order_items(flash_sale_id, order_id);

-- Preserve existing promotions and counters with a finite transition window.
INSERT INTO flash_sales(id, product_id, name, sale_price, starts_at, ends_at, quota, sold)
SELECT id, id, 'Flash Sale · ' || code, price, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '7' DAY,
       GREATEST(1, flash_sale_sold, COALESCE(flash_sale_limit, flash_sale_sold + stock_qty)), flash_sale_sold
FROM products WHERE is_flash_sale AND original_price > price AND price > 0;

-- Legacy orders have no campaign id. Only associate open reservations at the matching price.
UPDATE order_items SET flash_sale_id = product_id
WHERE EXISTS (SELECT 1 FROM flash_sales f WHERE f.id = order_items.product_id
              AND f.sale_price = order_items.unit_price_snapshot)
AND EXISTS (SELECT 1 FROM orders o WHERE o.id = order_items.order_id AND o.status IN ('PENDING_PAYMENT','PROCESSING'));

UPDATE products SET price = original_price, original_price = NULL
WHERE id IN (SELECT product_id FROM flash_sales);
UPDATE products SET is_flash_sale = FALSE, flash_sale_sold = 0, flash_sale_limit = NULL
WHERE is_flash_sale;

ALTER TABLE vouchers ADD COLUMN new_customer_only BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE vouchers ADD COLUMN per_customer INTEGER CHECK (per_customer > 0);
ALTER TABLE vouchers ADD COLUMN stackable BOOLEAN NOT NULL DEFAULT TRUE;
UPDATE vouchers SET new_customer_only = TRUE, per_customer = 1 WHERE UPPER(code) = 'NEWPET30K';
CREATE INDEX idx_customer_voucher_usage ON orders(user_id, voucher_id, status);
ALTER TABLE combo_packages ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE;
