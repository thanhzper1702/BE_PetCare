-- Recalculate products and pet_services rating_avg & review_count directly from actual rows in reviews
UPDATE products
SET
    review_count = (
        SELECT COUNT(*)
        FROM reviews r
        WHERE r.product_id = products.id
          AND r.target_type = 'PRODUCT'
    ),
    rating_avg = COALESCE(
        (
            SELECT ROUND(CAST(AVG(CAST(r.rating AS DECIMAL(10, 2))) AS NUMERIC(10, 2)), 1)
            FROM reviews r
            WHERE r.product_id = products.id
              AND r.target_type = 'PRODUCT'
        ),
        0.0
    );

UPDATE pet_services
SET
    review_count = (
        SELECT COUNT(*)
        FROM reviews r
        WHERE r.service_id = pet_services.id
          AND r.target_type = 'SERVICE'
    ),
    rating_avg = COALESCE(
        (
            SELECT ROUND(CAST(AVG(CAST(r.rating AS DECIMAL(10, 2))) AS NUMERIC(10, 2)), 1)
            FROM reviews r
            WHERE r.service_id = pet_services.id
              AND r.target_type = 'SERVICE'
        ),
        0.0
    );
