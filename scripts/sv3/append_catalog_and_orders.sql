-- PetCare SV3: append 18 products, 6 services and 24 historical orders.
-- Run after Flyway V7 and the original SV3 seed. Images are in FE_PetCare/public/images/sv3-refresh.
-- Use stable identifiers so rerunning this file does not duplicate data.
-- The thumbnails are original catalog illustrations generated with ImageGen.
-- Each prompt requests a centered, photorealistic shot of the item described by its asset key and
-- catalog row on a light neutral palette, without logos, lettering or watermarks.
BEGIN;

SELECT pg_advisory_xact_lock(430984003);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM orders WHERE session_id LIKE 'pcdemo2-%') THEN
        RAISE EXCEPTION 'PetCare demo v2 already installed. Do not mix it with SV3 v1.';
    END IF;
END $$;

CREATE TEMP TABLE sv3_products (
    item_no integer PRIMARY KEY,
    asset text NOT NULL,
    name text NOT NULL,
    short_description text NOT NULL,
    description text NOT NULL,
    category text NOT NULL,
    pet_type text NOT NULL,
    price numeric NOT NULL,
    stock_qty integer NOT NULL
) ON COMMIT DROP;

INSERT INTO sv3_products VALUES
    (1, 'bowl', 'Bát inox đế cao su chống trượt', 'Bát inox lòng nông với vòng cao su dưới đáy.', 'Dùng cho thức ăn hoặc nước uống. Lòng bát nông và có thể vệ sinh bằng xà phòng dịu nhẹ sau mỗi lần sử dụng.', 'ACCESSORY', 'ALL', 89000, 32),
    (2, 'harness', 'Yếm đệm ngực cho chó màu xanh đậm', 'Yếm đeo qua hai chân trước, có lớp đệm và khóa bấm.', 'Điều chỉnh dây ôm vừa ngực chó. Móc dây dắt vào vòng trên lưng và kiểm tra độ vừa trước khi ra ngoài.', 'ACCESSORY', 'DOG', 189000, 25),
    (3, 'bed', 'Nệm nằm chữ nhật vải màu be', 'Nệm thấp không thành, bề mặt vải màu be dễ phối.', 'Đặt trong góc nghỉ khô ráo cho chó hoặc mèo. Giặt nhẹ và phơi khô hẳn trước khi sử dụng lại.', 'ACCESSORY', 'ALL', 249000, 19),
    (4, 'bottle', 'Bình nước du lịch có máng uống cho chó', 'Bình xanh bạc hà có máng cong liền thân.', 'Đổ nước sạch vào bình trước khi đi dạo. Cho chó uống trực tiếp từ máng và rửa máng sau khi dùng.', 'ACCESSORY', 'DOG', 129000, 30),
    (5, 'rope', 'Dây thừng cotton thắt nút cho chó', 'Dây đan màu kem và xanh nhạt, thắt nút hai đầu.', 'Dùng khi chơi kéo co có giám sát. Thay khi dây bị tưa, đứt hoặc thú cưng có thể nuốt sợi rời.', 'TOY', 'DOG', 69000, 40),
    (6, 'scoop', 'Xẻng xúc cát mèo có khe lọc', 'Xẻng xanh nhạt với khe thoát cát và cán cầm dài.', 'Dùng để tách các khối cát vón. Rửa sạch xẻng và để khô sau khi dọn khay vệ sinh.', 'HYGIENE', 'CAT', 49000, 45),
    (7, 'nail', 'Kìm cắt móng nhỏ cho chó mèo', 'Kìm nhỏ hai tay cầm, phù hợp thao tác trên móng nhỏ.', 'Cắt từng đoạn rất ngắn ở đầu móng. Nếu không xác định được vùng mạch máu, nhờ nhân viên chăm sóc thú cưng hỗ trợ.', 'HYGIENE', 'ALL', 99000, 35),
    (8, 'mat', 'Thảm liếm silicone rãnh nổi', 'Thảm xanh nhạt có các rãnh tròn để phết thức ăn ướt.', 'Phết một lớp mỏng thức ăn phù hợp lên bề mặt thảm. Luôn giám sát và rửa sạch sau khi cho thú cưng dùng.', 'TOY', 'ALL', 109000, 30),
    (9, 'collar', 'Vòng cổ dây dệt có khóa bấm cho chó', 'Vòng cổ điều chỉnh được, kèm vòng kim loại để gắn thẻ.', 'Điều chỉnh để luồn vừa hai ngón tay giữa cổ và dây. Gắn thẻ thông tin vào vòng kim loại khi đi ra ngoài.', 'ACCESSORY', 'DOG', 79000, 38),
    (10, 'post', 'Trụ cào móng sisal đế vuông cho mèo', 'Trụ quấn dây sisal màu tự nhiên cố định trên đế vuông.', 'Đặt trụ trên nền phẳng gần nơi mèo thường nghỉ. Siết lại mối lắp nếu trụ rung trong lúc sử dụng.', 'TOY', 'CAT', 219000, 16),
    (11, 'towel', 'Khăn lau lông microfiber xanh dương', 'Khăn sợi microfiber có vòng treo ở góc.', 'Dùng để thấm nước trên lông sau khi tắm hoặc đi mưa. Giặt riêng lần đầu và phơi nơi thoáng gió.', 'HYGIENE', 'ALL', 85000, 43),
    (12, 'glove', 'Găng tay chải lông gai silicone', 'Găng chải màu xanh đậm với gai silicone ở lòng bàn tay.', 'Chải nhẹ theo chiều mọc của lông, tránh vùng da kích ứng. Gỡ lông bám trên găng và vệ sinh sau khi dùng.', 'HYGIENE', 'ALL', 95000, 31),
    (13, 'carrier', 'Túi vận chuyển mềm màu xám có lưới', 'Túi chữ nhật với cửa lưới và tay xách phía trên.', 'Chọn túi phù hợp để thú cưng có thể nằm và quay người thoải mái. Kiểm tra khóa kéo trước khi di chuyển.', 'ACCESSORY', 'ALL', 329000, 17),
    (14, 'littermat', 'Thảm hứng cát mèo tổ ong hai lớp', 'Thảm màu than với các lỗ tổ ong giữ cát rơi.', 'Đặt trước cửa khay vệ sinh. Mở mép thảm để đổ cát khô và rửa thảm khi cần.', 'HYGIENE', 'CAT', 149000, 22),
    (15, 'brush', 'Bàn chải răng hai đầu cho chó mèo', 'Bàn chải cán dài, có một đầu lớn và một đầu nhỏ.', 'Chọn đầu chải vừa miệng thú cưng. Làm quen từ từ và chỉ dùng với kem đánh răng dành cho thú cưng.', 'HYGIENE', 'ALL', 55000, 40),
    (16, 'puzzle', 'Đĩa tìm thưởng có nắp trượt cho chó', 'Đĩa xanh hình tròn, có các nắp trượt sáng màu.', 'Đặt vài viên thưởng nhỏ vào các ngăn và để chó tìm dưới sự giám sát. Rửa khô sau mỗi lần chơi.', 'TOY', 'DOG', 159000, 24),
    (17, 'comb', 'Lược răng inox sít cho chó mèo', 'Lược răng kim loại sít, tay cầm bo tròn màu sáng.', 'Dùng để chải nhẹ trên lông khô và kiểm tra các mảng bám. Gỡ nhẹ ở chỗ rối trước khi tiếp tục chải.', 'HYGIENE', 'ALL', 59000, 41),
    (18, 'leash', 'Dây dắt nylon cam có móc bấm', 'Dây dắt phẳng màu cam, có quai cầm và móc kim loại.', 'Gắn móc vào vòng của vòng cổ hoặc yếm vừa kích cỡ. Kiểm tra đường may và móc trước mỗi lần sử dụng.', 'ACCESSORY', 'DOG', 89000, 35);

CREATE TEMP TABLE sv3_services (
    item_no integer PRIMARY KEY,
    asset text NOT NULL,
    name text NOT NULL,
    short_description text NOT NULL,
    description text NOT NULL,
    category text NOT NULL,
    pet_type text NOT NULL,
    duration_minutes integer NOT NULL,
    price numeric NOT NULL,
    reminder_cycle_days integer
) ON COMMIT DROP;

INSERT INTO sv3_services VALUES
    (1, 'bath', 'Tắm và xả lông nhanh cho chó', 'Tắm, xả sạch và lau khô cho chó bằng quy trình nhẹ nhàng.', 'Trước khi tắm, nhân viên hỏi về tình trạng da và các sản phẩm thú cưng đã dùng. Dịch vụ gồm tắm, xả và lau khô.', 'SPA', 'DOG', 45, 189000, 30),
    (2, 'nail-service', 'Cắt và dũa móng cho chó', 'Chăm sóc móng trong lịch hẹn ngắn.', 'Nhân viên kiểm tra móng, cắt từng phần nhỏ và dũa cạnh nếu cần. Có thể dừng để thú cưng nghỉ giữa các bước.', 'GROOMING', 'DOG', 30, 99000, 30),
    (3, 'brush-service', 'Chải lông nhẹ cho mèo', 'Chải lông rụng theo chiều lông mọc, có thời gian nghỉ.', 'Nhân viên xác định vùng lông rối trước khi chải. Dịch vụ phù hợp lịch chăm sóc nhẹ, không bao gồm tắm hoặc cạo lông.', 'GROOMING', 'CAT', 45, 139000, 30),
    (4, 'check-service', 'Kiểm tra sức khỏe định kỳ cho chó', 'Lịch kiểm tra thể trạng tổng quát tại chi nhánh.', 'Bác sĩ hỏi về ăn uống, vận động và tiền sử chăm sóc. Buổi hẹn bao gồm kiểm tra tổng quát và tư vấn theo tình trạng hiện tại.', 'VET_CHECKUP', 'DOG', 45, 249000, 180),
    (5, 'dental-service', 'Kiểm tra răng miệng ban đầu cho chó', 'Khám quan sát răng và lợi, tư vấn vệ sinh tại nhà.', 'Bác sĩ quan sát răng miệng khi thú cưng hợp tác và giải thích dấu hiệu cần theo dõi. Giá buổi hẹn không gồm điều trị hoặc làm sạch chuyên sâu.', 'VET_CHECKUP', 'DOG', 30, 169000, 180),
    (6, 'hotel-service', 'Trông chó theo giờ tại phòng riêng', 'Một giờ trông giữ trong khu nghỉ yên tĩnh có nước uống.', 'Nhân viên bàn giao và ghi chú thói quen của chó, bố trí khu nghỉ riêng trong thời gian trông giữ. Thời lượng niêm yết là một giờ.', 'HOTEL', 'DOG', 60, 119000, NULL);

INSERT INTO products (
    id, code, sku, slug, name, short_description, description, category, pet_type,
    brand, price, stock_qty, image_url, rating_avg, review_count
)
SELECT md5('petcare-sv3-append-product-' || item_no)::uuid,
       'sv3_append_prod_' || item_no, 'PC-SV3-' || lpad(item_no::text, 3, '0'),
       'petcare-sv3-' || asset, name, short_description, description, category, pet_type,
       'PetCare Select', price, stock_qty, '/images/sv3-refresh/' || asset || '.jpg', 0, 0
FROM sv3_products
ON CONFLICT (id) DO NOTHING;

INSERT INTO pet_services (
    id, code, slug, name, short_description, description, category, pet_type,
    duration_minutes, price, image_url, rating_avg, review_count, reminder_cycle_days
)
SELECT md5('petcare-sv3-append-service-' || item_no)::uuid,
       'sv3_append_srv_' || item_no, 'petcare-sv3-' || asset, name, short_description, description,
       category, pet_type, duration_minutes, price, '/images/sv3-refresh/' || asset || '.jpg',
       0, 0, reminder_cycle_days
FROM sv3_services
ON CONFLICT (id) DO NOTHING;

INSERT INTO branch_services (branch_id, service_id)
SELECT b.id, md5('petcare-sv3-append-service-' || s.item_no)::uuid
FROM sv3_services s
JOIN branches b ON CASE s.category
    WHEN 'VET_CHECKUP' THEN b.code IN ('br_q1', 'br_pn')
    WHEN 'HOTEL' THEN b.code IN ('br_pn', 'br_td')
    ELSE b.code IN ('br_q1', 'br_pn', 'br_td', 'br_cg')
END
ON CONFLICT (branch_id, service_id) DO NOTHING;

-- The 24 order codes are owned by this fixture. Existing transactions remain intact.
CREATE TEMP TABLE sv3_planned_orders ON COMMIT DROP AS
WITH seeds AS (
    SELECT n, md5('petcare-sv3-append-order-' || n)::uuid AS order_id,
           'SV3PLUS-' || lpad(n::text, 4, '0') AS order_code,
           'sv3-plus-' || lpad(n::text, 4, '0') AS session_id,
           (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date - 1 - (175 * (24 - n) / 23) AS placed_on,
           CASE WHEN n <= 18 THEN n END AS product_no,
           CASE WHEN n <= 6 THEN n WHEN n >= 19 THEN n - 18 END AS service_no,
           CASE WHEN n IN (11, 21) THEN 'FAILED' WHEN n IN (16, 24) THEN 'CANCELLED'
                WHEN n % 4 = 0 THEN 'PAID' ELSE 'COMPLETED' END AS status,
           (ARRAY['direct','google_seo','facebook','tiktok','email'])[1 + (n - 1) % 5] AS source
    FROM generate_series(1, 24) AS sequence(n)
)
SELECT seed.*, buyer.user_id, buyer.email, buyer.full_name, buyer.phone, buyer.pet_id, buyer.pet_name,
       chosen_branch.id AS branch_id, chosen_branch.code AS branch_code,
       slot_clock.start_time, seed.placed_on + TIME '08:10' AS created_at,
       product.id AS product_id, product.name AS product_name, product.price AS product_price,
       service.id AS service_id, service.price AS service_price, service.reminder_cycle_days,
       CASE WHEN product.id IS NULL THEN 0 WHEN seed.n % 5 = 0 THEN 2 ELSE 1 END AS qty
FROM seeds seed
LEFT JOIN products product ON product.id = md5('petcare-sv3-append-product-' || seed.product_no)::uuid
LEFT JOIN pet_services service ON service.id = md5('petcare-sv3-append-service-' || seed.service_no)::uuid
CROSS JOIN LATERAL (
    SELECT b.id, b.code
    FROM branches b
    WHERE b.code IN ('br_q1','br_pn','br_td','br_cg') AND (
        service.id IS NULL OR EXISTS (
            SELECT 1 FROM branch_services bs WHERE bs.branch_id = b.id AND bs.service_id = service.id
        )
    )
    ORDER BY md5(b.code || '/' || seed.n)
    LIMIT 1
) chosen_branch
CROSS JOIN LATERAL (
    SELECT u.id AS user_id, u.email, u.full_name, u.phone, p.id AS pet_id, p.name AS pet_name
    FROM users u
    JOIN pets p ON p.user_id = u.id
    WHERE u.role = 'CUSTOMER' AND u.password_hash = '!sv3-demo-disabled'
      AND p.created_at <= seed.placed_on + TIME '08:10'
      AND (service.id IS NULL OR service.pet_type IN ('ALL', p.species))
    ORDER BY md5(p.id::text || '/' || seed.n)
    LIMIT 1
) buyer
CROSS JOIN LATERAL (
    SELECT v.starts AS start_time
    FROM (VALUES (TIME '09:30'), (TIME '10:30'), (TIME '15:30'), (TIME '16:30')) v(starts)
    LEFT JOIN branch_time_slots t ON t.branch_id = chosen_branch.id AND t.slot_date = seed.placed_on
      AND t.start_time = v.starts
    WHERE service.id IS NULL OR t.id IS NULL
    ORDER BY md5(v.starts::text || '/' || seed.n)
    LIMIT 1
) slot_clock
WHERE NOT EXISTS (SELECT 1 FROM orders existing WHERE existing.id = seed.order_id);

DO $check$
DECLARE
    existing_count integer;
    new_count integer;
BEGIN
    SELECT count(*) INTO existing_count FROM orders
    WHERE id IN (SELECT md5('petcare-sv3-append-order-' || n)::uuid FROM generate_series(1,24) n);
    SELECT count(*) INTO new_count FROM sv3_planned_orders;
    IF existing_count + new_count <> 24 THEN
        RAISE EXCEPTION 'Expected 24 supplemental orders. Check seed customers, branch-service mappings and slot capacity.';
    END IF;
    IF new_count > 0 AND new_count + (
        SELECT count(*) FROM orders
        WHERE created_at >= ((now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date - INTERVAL '6 months')
    ) > 500 THEN
        RAISE EXCEPTION 'This fixture would exceed 500 orders within six months.';
    END IF;
END
$check$;

INSERT INTO branch_time_slots (
    id, branch_id, slot_date, start_time, end_time, max_capacity, booked_count
)
SELECT md5('petcare-sv3-append-slot/' || branch_id || '/' || placed_on || '/' || start_time)::uuid,
       branch_id, placed_on, start_time, start_time + INTERVAL '1 hour', 4, 0
FROM sv3_planned_orders
WHERE service_id IS NOT NULL
ON CONFLICT (branch_id, slot_date, start_time) DO NOTHING;

-- Only reserve capacity on the slots created by this fixture.
DO $reserve$
DECLARE
    reserved integer;
    expected integer;
BEGIN
    SELECT count(*) INTO expected FROM (
        SELECT DISTINCT branch_id, placed_on, start_time FROM sv3_planned_orders
        WHERE service_id IS NOT NULL AND status IN ('PAID', 'COMPLETED')
    ) planned_slot;
    WITH needed AS (
        SELECT branch_id, placed_on, start_time, count(*)::int AS capacity_needed
        FROM sv3_planned_orders WHERE service_id IS NOT NULL AND status IN ('PAID', 'COMPLETED')
        GROUP BY branch_id, placed_on, start_time
    )
    UPDATE branch_time_slots slot
    SET booked_count = slot.booked_count + needed.capacity_needed, version = slot.version + 1
    FROM needed
    WHERE slot.branch_id = needed.branch_id AND slot.slot_date = needed.placed_on
      AND slot.start_time = needed.start_time
      AND slot.id = md5('petcare-sv3-append-slot/' || slot.branch_id || '/' || slot.slot_date || '/' || slot.start_time)::uuid
      AND slot.booked_count + needed.capacity_needed <= slot.max_capacity;
    GET DIAGNOSTICS reserved = ROW_COUNT;
    IF reserved <> expected THEN
        RAISE EXCEPTION 'An approved booking slot became unavailable during import. No fixture data was committed.';
    END IF;
END
$reserve$;

INSERT INTO orders (
    id, user_id, order_code, order_type, delivery_method, payment_method, pickup_branch_id,
    status, customer_name, customer_email, customer_phone, subtotal, cross_sell_discount,
    discount_amount, total_amount, utm_source, utm_medium, utm_campaign, session_id,
    expires_at, abandoned_email_sent_at, cancel_reason, created_at
)
SELECT order_id, user_id, order_code,
       CASE WHEN product_id IS NULL THEN 'BOOKING_ONLY' WHEN service_id IS NULL THEN 'PRODUCT_ONLY'
            ELSE 'MIXED_CROSS_SELL' END,
       'PICKUP_AT_BRANCH', 'VNPAY', branch_id, status, full_name, email, phone,
       subtotal, discount, discount, subtotal - discount, source,
       CASE source WHEN 'google_seo' THEN 'organic' WHEN 'email' THEN 'email'
                   WHEN 'direct' THEN 'none' ELSE 'social' END,
       'sv3_catalog_refresh', session_id, created_at + INTERVAL '5 minutes',
       CASE WHEN status IN ('FAILED','CANCELLED') THEN created_at + INTERVAL '1 day' END,
       CASE WHEN status = 'FAILED' THEN 'VNPAY_FAILED_24'
            WHEN status = 'CANCELLED' THEN 'CUSTOMER_CANCELLED' END, created_at
FROM sv3_planned_orders
CROSS JOIN LATERAL (
    SELECT coalesce(product_price * qty, 0) + coalesce(service_price, 0) AS subtotal,
           CASE WHEN product_id IS NOT NULL AND service_id IS NOT NULL
                THEN round(product_price * qty * 0.10) ELSE 0 END AS discount
) amount;

INSERT INTO order_items (
    id, order_id, product_id, product_name_snapshot, unit_price_snapshot, quantity, is_cross_sell
)
SELECT md5('petcare-sv3-append-item-' || n)::uuid, order_id, product_id, product_name, product_price, qty,
       service_id IS NOT NULL
FROM sv3_planned_orders
WHERE product_id IS NOT NULL;

INSERT INTO bookings (
    id, order_id, branch_id, slot_id, service_id, pet_id, booking_date, start_time, end_time,
    pet_name_snapshot, service_price_snapshot, notes, status, qr_token, qr_signature, checked_in_at
)
SELECT md5('petcare-sv3-append-booking-' || p.n)::uuid, p.order_id, p.branch_id, slot.id, p.service_id,
       p.pet_id, p.placed_on, slot.start_time, slot.end_time, p.pet_name, p.service_price,
       'Bản ghi mô phỏng SV3', CASE p.status WHEN 'PAID' THEN 'CONFIRMED'
           WHEN 'COMPLETED' THEN 'COMPLETED' ELSE 'CANCELLED' END,
       'SV3-DEMO|' || p.order_code, repeat('0', 64),
       CASE WHEN p.status = 'COMPLETED' THEN p.placed_on + slot.start_time END
FROM sv3_planned_orders p
JOIN branch_time_slots slot ON slot.branch_id = p.branch_id AND slot.slot_date = p.placed_on
    AND slot.start_time = p.start_time
WHERE p.service_id IS NOT NULL;

INSERT INTO payment_transactions (
    id, order_id, txn_ref, vnp_transaction_no, amount, status, vnp_response_code, checksum_verified,
    paid_at, created_at
)
SELECT md5('petcare-sv3-append-payment-' || p.n)::uuid, p.order_id, 'SV3PLUS-TXN-' || p.n,
       CASE WHEN p.status IN ('PAID','COMPLETED') THEN (81001000 + p.n)::text END, o.total_amount,
       CASE WHEN p.status IN ('PAID','COMPLETED') THEN 'SUCCESS' ELSE 'FAILED' END,
       CASE WHEN p.status IN ('PAID','COMPLETED') THEN '00' WHEN p.status = 'FAILED' THEN '24' END,
       p.status <> 'CANCELLED',
       CASE WHEN p.status IN ('PAID','COMPLETED') THEN p.created_at + INTERVAL '2 minutes' END, p.created_at
FROM sv3_planned_orders p JOIN orders o ON o.id = p.order_id;

INSERT INTO care_reminders (
    id, user_id, booking_id, pet_id, recommended_service_id, reminder_type, due_date, status, sent_at
)
SELECT md5('petcare-sv3-append-reminder-' || p.n)::uuid, p.user_id, b.id, b.pet_id, b.service_id,
       CASE WHEN s.category = 'VET_CHECKUP' THEN 'Kiểm tra sức khỏe định kỳ' ELSE 'Chăm sóc định kỳ' END,
       due.on_date, CASE WHEN due.on_date < (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date THEN 'SENT' ELSE 'PENDING' END,
       CASE WHEN due.on_date < (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date THEN due.on_date + TIME '08:00' END
FROM sv3_planned_orders p
JOIN bookings b ON b.order_id = p.order_id
JOIN pet_services s ON s.id = b.service_id
CROSS JOIN LATERAL (SELECT b.booking_date + p.reminder_cycle_days AS on_date) due
WHERE b.status = 'COMPLETED' AND p.reminder_cycle_days IS NOT NULL;

INSERT INTO tracking_events (
    id, event_id, event_name, occurred_at, session_id, user_id, page_path, entity_type, entity_id,
    order_id, event_value, utm_source, utm_medium, utm_campaign, device_type, metadata_json,
    ip_address, user_agent, is_suspicious
)
SELECT md5(p.session_id || '/' || stage.seq)::uuid, p.session_id || '-' || stage.seq, stage.name,
       p.created_at + make_interval(mins => stage.offset_min), p.session_id, p.user_id, stage.path,
       CASE WHEN stage.seq = 5 THEN 'ORDER' WHEN stage.seq IN (2,3)
            THEN CASE WHEN p.service_id IS NULL THEN 'PRODUCT' ELSE 'SERVICE' END END,
       CASE WHEN stage.seq = 5 THEN p.order_id::text WHEN stage.seq IN (2,3)
            THEN coalesce(p.service_id, p.product_id)::text END,
       CASE WHEN stage.seq = 5 THEN p.order_id::text END,
       CASE WHEN stage.seq = 5 THEN o.total_amount END,
       o.utm_source, o.utm_medium, o.utm_campaign,
       CASE WHEN p.n % 3 = 0 THEN 'desktop' ELSE 'mobile' END,
       json_build_object('synthetic', true, 'branchId', p.branch_id)::text,
       '192.0.2.' || (100 + p.n), 'PetCare SV3 simulation', false
FROM sv3_planned_orders p
JOIN orders o ON o.id = p.order_id
JOIN branches b ON b.id = p.branch_id
LEFT JOIN products product ON product.id = p.product_id
LEFT JOIN pet_services service ON service.id = p.service_id
CROSS JOIN LATERAL (
    SELECT CASE WHEN service.id IS NULL THEN '/san-pham/' || product.slug
          ELSE '/dich-vu/' || service.slug END AS detail_url
) detail
CROSS JOIN LATERAL (
    VALUES (1, 'page_view', -4, '/chi-nhanh/' || b.slug),
           (2, CASE WHEN p.service_id IS NULL THEN 'product_view' ELSE 'service_view' END, -3, detail.detail_url),
           (3, CASE WHEN p.service_id IS NULL THEN 'add_to_cart' ELSE 'select_timeslot' END, -2, detail.detail_url),
           (4, 'begin_checkout', -1, '/thanh-toan'),
           (5, 'purchase', 2, '/payment/vnpay-return')
) stage(seq, name, offset_min, path)
WHERE stage.seq <> 5 OR p.status IN ('PAID','COMPLETED');

SELECT
    (SELECT count(*) FROM products WHERE left(code, 16) = 'sv3_append_prod_') AS supplemental_products,
    (SELECT count(*) FROM pet_services WHERE left(code, 15) = 'sv3_append_srv_') AS supplemental_services,
    (SELECT count(*) FROM orders WHERE left(order_code, 8) = 'SV3PLUS-') AS supplemental_orders,
    (SELECT count(*) FROM orders WHERE created_at >=
         ((now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date - INTERVAL '6 months')) AS orders_in_last_six_months;

COMMIT;
