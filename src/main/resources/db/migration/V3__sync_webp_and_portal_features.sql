-- PetCare O2O - Sync WebP assets and Portal/Admin/Notification features

-- 1. Sync seed image extensions (.jpg -> .webp) matching FE public/images
UPDATE branches SET image_url = REPLACE(image_url, '.jpg', '.webp') WHERE image_url LIKE '%.jpg';
UPDATE pet_services SET image_url = REPLACE(image_url, '.jpg', '.webp') WHERE image_url LIKE '%.jpg';
UPDATE products SET image_url = REPLACE(image_url, '.jpg', '.webp') WHERE image_url LIKE '%.jpg';
UPDATE combo_packages SET image_url = REPLACE(image_url, '.jpg', '.webp') WHERE image_url LIKE '%.jpg';

-- 2. Extend users for Account Portal preferences
ALTER TABLE users ADD COLUMN default_address VARCHAR(400);
ALTER TABLE users ADD COLUMN notify_vaccine_email BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE users ADD COLUMN notify_promo_email BOOLEAN NOT NULL DEFAULT TRUE;

-- 3. Extend pets with breed
ALTER TABLE pets ADD COLUMN breed VARCHAR(120);

-- 4. Extend orders with payment_method and pickup_branch_id
ALTER TABLE orders ADD COLUMN payment_method VARCHAR(30) NOT NULL DEFAULT 'VNPAY';
ALTER TABLE orders ADD COLUMN pickup_branch_id UUID NULL REFERENCES branches(id);

-- 5. Customer in-app notifications table
CREATE TABLE notifications (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    category VARCHAR(30) NOT NULL,
    tone VARCHAR(20) NOT NULL,
    title VARCHAR(250) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    action_path VARCHAR(300),
    order_code VARCHAR(40),
    booking_id UUID,
    dedupe_key VARCHAR(120),
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL
);

CREATE INDEX idx_notifications_user_created ON notifications (user_id, created_at DESC);
