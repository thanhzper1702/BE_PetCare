-- One recurring monthly benchmark shared by all dashboard users.
CREATE TABLE dashboard_settings (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    monthly_revenue_target NUMERIC(14, 0) CHECK (monthly_revenue_target > 0)
);

INSERT INTO dashboard_settings (id) VALUES (1);

CREATE INDEX idx_payment_transactions_order_status ON payment_transactions (order_id, status);
