-- PetCare O2O - Initial Relational Schema (PostgreSQL & H2 PostgreSQL-mode compatible)

CREATE TABLE branches (
    id UUID PRIMARY KEY,
    code VARCHAR(40) NOT NULL UNIQUE,
    slug VARCHAR(150) NOT NULL UNIQUE,
    name VARCHAR(200) NOT NULL,
    district VARCHAR(100) NOT NULL,
    city VARCHAR(100) NOT NULL,
    address VARCHAR(300) NOT NULL,
    phone VARCHAR(30) NOT NULL,
    open_hours VARCHAR(100) NOT NULL,
    lat DOUBLE PRECISION NOT NULL,
    lng DOUBLE PRECISION NOT NULL,
    image_url VARCHAR(500) NOT NULL,
    rating_avg NUMERIC(3, 1) NOT NULL DEFAULT 5.0,
    review_count INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE users (
    id UUID PRIMARY KEY,
    full_name VARCHAR(150) NOT NULL,
    email VARCHAR(180) NOT NULL UNIQUE,
    phone VARCHAR(30) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL,
    referral_code VARCHAR(40) NOT NULL UNIQUE,
    branch_id UUID NULL REFERENCES branches(id),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE security_audit_logs (
    id UUID PRIMARY KEY,
    user_id UUID NULL REFERENCES users(id),
    action VARCHAR(80) NOT NULL,
    ip_address VARCHAR(64) NOT NULL,
    user_agent VARCHAR(500),
    status VARCHAR(30) NOT NULL,
    is_anomalous BOOLEAN NOT NULL DEFAULT FALSE,
    details VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE pet_services (
    id UUID PRIMARY KEY,
    code VARCHAR(50) NOT NULL UNIQUE,
    slug VARCHAR(180) NOT NULL UNIQUE,
    name VARCHAR(250) NOT NULL,
    short_description VARCHAR(500) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    category VARCHAR(40) NOT NULL,
    pet_type VARCHAR(20) NOT NULL,
    duration_minutes INTEGER NOT NULL,
    price NUMERIC(14, 2) NOT NULL,
    original_price NUMERIC(14, 2),
    image_url VARCHAR(500) NOT NULL,
    rating_avg NUMERIC(3, 1) NOT NULL DEFAULT 5.0,
    review_count INTEGER NOT NULL DEFAULT 0,
    reminder_cycle_days INTEGER
);

CREATE TABLE products (
    id UUID PRIMARY KEY,
    code VARCHAR(50) NOT NULL UNIQUE,
    sku VARCHAR(60) NOT NULL UNIQUE,
    slug VARCHAR(200) NOT NULL UNIQUE,
    name VARCHAR(250) NOT NULL,
    short_description VARCHAR(500) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    category VARCHAR(40) NOT NULL,
    pet_type VARCHAR(20) NOT NULL,
    brand VARCHAR(120) NOT NULL,
    price NUMERIC(14, 2) NOT NULL,
    original_price NUMERIC(14, 2),
    stock_qty INTEGER NOT NULL,
    image_url VARCHAR(500) NOT NULL,
    rating_avg NUMERIC(3, 1) NOT NULL DEFAULT 5.0,
    review_count INTEGER NOT NULL DEFAULT 0,
    is_flash_sale BOOLEAN NOT NULL DEFAULT FALSE,
    flash_sale_sold INTEGER NOT NULL DEFAULT 0,
    flash_sale_limit INTEGER,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE branch_services (
    branch_id UUID NOT NULL REFERENCES branches(id) ON DELETE CASCADE,
    service_id UUID NOT NULL REFERENCES pet_services(id) ON DELETE CASCADE,
    PRIMARY KEY (branch_id, service_id)
);

CREATE TABLE service_recommended_products (
    service_id UUID NOT NULL REFERENCES pet_services(id) ON DELETE CASCADE,
    product_id UUID NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    PRIMARY KEY (service_id, product_id)
);

CREATE TABLE combo_packages (
    id UUID PRIMARY KEY,
    code VARCHAR(60) NOT NULL UNIQUE,
    slug VARCHAR(200) NOT NULL UNIQUE,
    name VARCHAR(250) NOT NULL,
    tagline VARCHAR(400) NOT NULL,
    service_id UUID NOT NULL REFERENCES pet_services(id),
    product_id UUID NOT NULL REFERENCES products(id),
    combo_price NUMERIC(14, 2) NOT NULL,
    original_total NUMERIC(14, 2) NOT NULL,
    badge_text VARCHAR(100) NOT NULL,
    image_url VARCHAR(500) NOT NULL
);

CREATE TABLE branch_time_slots (
    id UUID PRIMARY KEY,
    branch_id UUID NOT NULL REFERENCES branches(id) ON DELETE CASCADE,
    slot_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    max_capacity INTEGER NOT NULL,
    booked_count INTEGER NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_branch_slot_date_start UNIQUE (branch_id, slot_date, start_time)
);

CREATE TABLE pets (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    species VARCHAR(20) NOT NULL,
    weight_kg NUMERIC(6, 2) NOT NULL,
    last_vaccine_date DATE,
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE vouchers (
    id UUID PRIMARY KEY,
    code VARCHAR(40) NOT NULL UNIQUE,
    discount_type VARCHAR(20) NOT NULL,
    discount_value NUMERIC(14, 2) NOT NULL,
    max_discount NUMERIC(14, 2),
    min_order_value NUMERIC(14, 2) NOT NULL,
    description VARCHAR(300) NOT NULL,
    usage_limit INTEGER,
    used_count INTEGER NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    expires_at TIMESTAMP
);

CREATE TABLE orders (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    order_code VARCHAR(30) NOT NULL UNIQUE,
    order_type VARCHAR(30) NOT NULL,
    delivery_method VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    customer_name VARCHAR(150) NOT NULL,
    customer_email VARCHAR(180) NOT NULL,
    customer_phone VARCHAR(30) NOT NULL,
    shipping_address VARCHAR(400),
    subtotal NUMERIC(14, 2) NOT NULL,
    cross_sell_discount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    voucher_discount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    discount_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    shipping_fee NUMERIC(14, 2) NOT NULL DEFAULT 0,
    total_amount NUMERIC(14, 2) NOT NULL,
    voucher_id UUID NULL REFERENCES vouchers(id),
    voucher_code VARCHAR(40),
    utm_source VARCHAR(60) NOT NULL DEFAULT 'direct',
    utm_medium VARCHAR(60),
    utm_campaign VARCHAR(120),
    ref_code VARCHAR(40),
    referrer_user_id UUID NULL REFERENCES users(id),
    session_id VARCHAR(100),
    commission_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    invoice_signature VARCHAR(128),
    expires_at TIMESTAMP NOT NULL,
    abandoned_email_sent_at TIMESTAMP,
    cancel_reason VARCHAR(250),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE order_items (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    product_id UUID NOT NULL REFERENCES products(id),
    combo_id UUID NULL REFERENCES combo_packages(id),
    product_name_snapshot VARCHAR(250) NOT NULL,
    unit_price_snapshot NUMERIC(14, 2) NOT NULL,
    quantity INTEGER NOT NULL,
    is_cross_sell BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE bookings (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    branch_id UUID NOT NULL REFERENCES branches(id),
    slot_id UUID NOT NULL REFERENCES branch_time_slots(id),
    service_id UUID NOT NULL REFERENCES pet_services(id),
    pet_id UUID NOT NULL REFERENCES pets(id),
    booking_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    pet_name_snapshot VARCHAR(120) NOT NULL,
    service_price_snapshot NUMERIC(14, 2) NOT NULL,
    notes VARCHAR(500),
    status VARCHAR(30) NOT NULL,
    qr_token VARCHAR(200) NOT NULL UNIQUE,
    qr_signature VARCHAR(128) NOT NULL,
    checked_in_at TIMESTAMP,
    checked_in_by_staff_id UUID NULL REFERENCES users(id)
);

CREATE TABLE payment_transactions (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    txn_ref VARCHAR(60) NOT NULL UNIQUE,
    vnp_transaction_no VARCHAR(80),
    amount NUMERIC(14, 2) NOT NULL,
    status VARCHAR(30) NOT NULL,
    vnp_response_code VARCHAR(20),
    checksum_verified BOOLEAN NOT NULL DEFAULT FALSE,
    raw_callback_query VARCHAR(2000),
    paid_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE care_reminders (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    booking_id UUID NOT NULL REFERENCES bookings(id) ON DELETE CASCADE,
    pet_id UUID NOT NULL REFERENCES pets(id),
    recommended_service_id UUID NOT NULL REFERENCES pet_services(id),
    reminder_type VARCHAR(60) NOT NULL,
    due_date DATE NOT NULL,
    status VARCHAR(30) NOT NULL,
    sent_at TIMESTAMP
);

CREATE TABLE tracking_events (
    id UUID PRIMARY KEY,
    event_id VARCHAR(100) NOT NULL UNIQUE,
    event_name VARCHAR(60) NOT NULL,
    occurred_at TIMESTAMP NOT NULL,
    session_id VARCHAR(100) NOT NULL,
    user_id UUID NULL REFERENCES users(id),
    page_path VARCHAR(300) NOT NULL,
    entity_type VARCHAR(40),
    entity_id VARCHAR(100),
    order_id VARCHAR(100),
    event_value NUMERIC(14, 2),
    utm_source VARCHAR(60) NOT NULL DEFAULT 'direct',
    utm_medium VARCHAR(60),
    utm_campaign VARCHAR(120),
    ref_code VARCHAR(40),
    device_type VARCHAR(20) NOT NULL,
    metadata_json VARCHAR(2000),
    ip_address VARCHAR(64) NOT NULL,
    user_agent VARCHAR(500),
    is_suspicious BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE reviews (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    order_id UUID NULL REFERENCES orders(id),
    target_type VARCHAR(20) NOT NULL,
    product_id UUID NULL REFERENCES products(id),
    service_id UUID NULL REFERENCES pet_services(id),
    rating INTEGER NOT NULL,
    comment VARCHAR(1000) NOT NULL,
    verified_purchase BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL
);

-- Indexes for performance, anti-fraud & cron jobs
CREATE INDEX idx_orders_status_expires ON orders(status, expires_at);
CREATE INDEX idx_orders_user_created ON orders(user_id, created_at);
CREATE INDEX idx_orders_ref_status ON orders(ref_code, status);
CREATE INDEX idx_audit_ip_action_time ON security_audit_logs(ip_address, action, created_at);
CREATE INDEX idx_tracking_ip_event_time ON tracking_events(ip_address, event_name, occurred_at);
CREATE INDEX idx_tracking_ref_suspicious ON tracking_events(ref_code, is_suspicious);
CREATE INDEX idx_reminders_status_due ON care_reminders(status, due_date);
CREATE INDEX idx_reviews_product ON reviews(product_id, created_at);
CREATE INDEX idx_reviews_service ON reviews(service_id, created_at);
