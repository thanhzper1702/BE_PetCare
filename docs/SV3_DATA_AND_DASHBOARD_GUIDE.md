# Hướng Dẫn Triển Khai Phần SV3 — Data, ETL & Interactive Analytics Dashboard (PetCare O2O)

Tài liệu này tổng hợp đầy đủ yêu cầu từ đề bài đồ án môn **Thương mại Điện tử (ECOM430984)** và đối chiếu chính xác với cấu trúc CSDL / API / Frontend hiện tại của dự án (`BE_PetCare` & `FE_PetCare`) để **SV3** triển khai trọn vẹn phần **Dữ liệu + Pipeline ETL + Dashboard Phân tích Tương tác**.

---

## 1. Mục tiêu & Phạm vi nhiệm vụ của SV3

Theo yêu cầu đề tài **Nhóm C — Đề tài 1 (O2O Pet Care)** và quy định bắt buộc trong tài liệu đồ án:

1. **Dữ liệu nghiệp vụ & dữ liệu hành vi (Mục I.2):**
   - Danh mục đạt tối thiểu **50–100 sản phẩm/dịch vụ** *(hiện DB đã có 54 mục: 44 sản phẩm + 10 dịch vụ + 4 combo)*.
   - Có tối thiểu **200–500 bản ghi giao dịch** mô phỏng theo chuỗi thời gian **3–6 tháng** để Dashboard có xu hướng rõ ràng.
   - Có **Event & Traffic Logs (`tracking_events`)** phản ánh hành vi thực tế (`page_view`, `product_view`, `service_view`, `select_timeslot`, `add_to_cart`, `begin_checkout`, `purchase`, `affiliate_click`, `utm_source`, `utm_campaign`, `device_type`) kết hợp dữ liệu lịch sử mô phỏng hợp lý.
2. **Pipeline tổng hợp dữ liệu (ETL nhẹ hoặc truy vấn phân tích):**
   - Gom, làm sạch và tổng hợp dữ liệu từ các bảng nghiệp vụ + tracking + nhật ký bảo mật phục vụ trực quan hóa.
3. **Interactive Analytics Dashboard (Mục I.5):**
   - Tối thiểu **4–5 biểu đồ đa dạng**, có tính tương tác (bộ lọc động, **Cross-filtering**, **Drill-down**, Tooltip đa chiều).
   - Bắt buộc có: **Time-slot utilization heatmap**, **Phân tích Cross-sell**, **Giá trị vòng đời khách hàng (CLV)**, **Phân tích phễu chuyển đổi (Conversion Funnel)**, và **Khu vực giám sát an toàn vận hành**.
4. **Thống kê mô tả & Phân tích kinh doanh trong Báo cáo (Chương 6 & Mục I.2.3):**
   - Trình bày ERD, nguồn & kịch bản sinh dữ liệu, bảng thống kê mô tả (số lượng bản ghi, khoảng thời gian, phân bố danh mục/trạng thái) và nhận xét quyết định kinh doanh.

---

## 2. Hiện trạng hệ thống đã có sẵn (để SV3 kế thừa, không làm trùng)

### 2.1. Backend (`BE_PetCare`)
- **Database PostgreSQL (Neon)** đã chạy sẵn Flyway `V1`–`V6`:
  - Danh mục gốc đã có: `4 branches` (`br_q1`, `br_pn`, `br_td`, `br_cg`), `10 pet_services`, `44 products`, `4 combo_packages`, `3 vouchers` (`PETCARE15`, `COMBO50K`, `NEWPET30K`), và mapping `branch_services`.
  - 3 tài khoản gốc: `minhanh@petcare.vn` (`CUSTOMER`), `staff@petcare.vn` (`STAFF` — chi nhánh `br_q1`), `admin@petcare.vn` (`ADMIN`).
- **API thu thập hành vi:** `POST /api/events/batch` nhận log từ Frontend lưu vào bảng `tracking_events` (tự phát hiện `affiliate_click` spam và ghi `AFFILIATE_BURST` vào `security_audit_logs`).
- **API Dashboard đang có:** `GET /api/admin/analytics/overview?range=180d&branchId=ALL&utmSource=ALL&month=` trong `AdminAnalyticsService.java` trả về:
  - `kpis`, `actionItems`, `monthlyTrend`, `utmAttribution`, `heatmapBranches`, `heatmapSlots`, `heatmapCells`, `crossSell`, `clvSegments`, `topProducts`, `topServices`, `safety`.
- **Chưa có trong DB thực tế:** Các bảng `orders`, `order_items`, `bookings`, `payment_transactions`, `tracking_events`, `security_audit_logs` hiện **chưa có dữ liệu lịch sử 6 tháng** (chỉ mới có vài bản ghi do test thủ công).

### 2.2. Frontend (`FE_PetCare`)
- Trang Dashboard quản trị tại `/admin` (`AdminOverviewPage.tsx`) đã tích hợp Recharts với Cross-filtering, Xuất CSV và 6 khối chính:
  - KPI Strip + Daily Action Items (drill-down)
  - `RevenueTrendChart` (click tháng lọc chéo)
  - `UtmAttributionChart` (click kênh UTM lọc chéo)
  - `TimeSlotHeatmap` (4 chi nhánh × 9 khung giờ, click chi nhánh lọc chéo)
  - `CrossSellChart` & `ClvSegmentChart`
  - `TopPerformersSection` & `OperationalSafetySection`
- **Hỗ trợ nhúng Dashboard BI rời (tùy chọn cho SV3):** Nếu SV3 làm Dashboard riêng bằng Power BI / Looker Studio / Streamlit / Apache Superset, chỉ cần gắn link vào biến môi trường `VITE_DASHBOARD_URL` trên Vercel để bật tab **Báo cáo BI SV3** ngay trong `/admin`.

---

## 3. Các nhiệm vụ SV3 cần triển khai

### Nhiệm vụ 1: Xây dựng Script Seed dữ liệu lịch sử 6 tháng vào Neon PostgreSQL
- Viết 1 script Python (dùng `psycopg2-binary` hoặc `SQLAlchemy`) kết nối trực tiếp vào **Neon PostgreSQL** để sinh dữ liệu lịch sử 6 tháng theo đúng Blueprint ở **Mục 4 & Mục 5** bên dưới.
- Đảm bảo **idempotent** (chạy lại không lỗi trùng khóa, hoặc chỉ xóa/cập nhật dữ liệu có prefix của seed như `order_code LIKE 'PC7%'` hoặc user email `@seed.petcare.vn`).
- **Ràng buộc quan trọng:**
  - **KHÔNG** chỉnh sửa các file Flyway `V1`–`V6` đã áp dụng.
  - **KHÔNG** đưa hàng nghìn dòng seed vào `db/migration` chạy chung với profile `test`, vì bộ 34 integration tests (`mvn clean test` trên H2) giả định số lượng bản ghi ban đầu cố định và có test gọi `DELETE /api/admin/events`.

### Nhiệm vụ 2: Bổ sung Biểu đồ Phễu chuyển đổi (Conversion Funnel)
- Từ dữ liệu `tracking_events` đã có đủ từng bước, tính 5 tầng phễu theo `session_id` duy nhất (lọc theo `range`, `utmSource`, `selectedMonth`):
  1. `page_view` (Lượt phiên truy cập)
  2. `product_view` hoặc `service_view` (Xem chi tiết sản phẩm / dịch vụ)
  3. `select_timeslot` hoặc `add_to_cart` hoặc `click_cross_sell` (Chọn khung giờ / Thêm giỏ)
  4. `begin_checkout` (Bắt đầu thanh toán)
  5. `purchase` (Đặt hàng / Thanh toán thành công — đối chiếu khớp `orders`)
- Tính **Tỷ lệ chuyển đổi so với bước trước (%)**, **Tỷ lệ chuyển đổi tổng (%)** và **Tỷ lệ rời bỏ (Drop-off %)** để hiển thị biểu đồ Funnel trên `/admin` (hoặc trên Dashboard BI của SV3).

### Nhiệm vụ 3: Thiết kế Pipeline ETL nhẹ
- Bổ sung một quy trình ETL tách bạch với API giao dịch chính (chọn 1 trong 2 hoặc kết hợp):
  - **Phương án A (Trong Spring Boot / PostgreSQL):** Tạo bảng tổng hợp `analytics_daily_snapshots` (lưu `snapshot_date`, `branch_id`, `utm_source`, `total_orders`, `valid_orders`, `failed_orders`, `cancelled_orders`, `cross_sell_orders`, `gross_revenue`, `funnel_*_sessions`, `suspicious_clicks`, `auth_anomalies`) + `@Scheduled` job chạy định kỳ hằng đêm (và có endpoint admin trigger tay khi demo).
  - **Phương án B (Python ETL Script độc lập):** Script Python Extract từ Neon PostgreSQL → Transform (chuẩn hóa UTM, tính RFM/CLV, khử nhiễu click spam, tính độ lấp đầy khung giờ & phễu) → Load vào bảng tổng hợp / file Parquet/CSV sạch phục vụ Streamlit hoặc Power BI.

### Nhiệm vụ 4: Hoàn thiện nội dung báo cáo khoa học (Chương 6 & Mục I.2.3)
- Sơ đồ luồng dữ liệu (DFD) & Pipeline ETL của SV3.
- Bảng thống kê mô tả tập dữ liệu sau khi seed (tổng số dòng mỗi bảng, khoảng thời gian từ–đến, phân bố theo chi nhánh, kênh UTM, trạng thái đơn, thiết bị).
- Phân tích kết quả & đề xuất quyết định kinh doanh dựa trên 5 góc nhìn: Xu hướng doanh thu, Heatmap khung giờ, Cross-sell, CLV, Phễu chuyển đổi & An toàn vận hành.

---

## 4. Blueprint Seed Dữ Liệu Chi Tiết (Bảng · Số Lượng · Thời Gian · Ràng Buộc Schema)

### 4.1. Khung thời gian & Quy tắc toàn vẹn
- **Khoảng thời gian seed:** **180 ngày (6 tháng) quá khứ**, kết thúc vào **hôm qua** (ví dụ từ `2026-06-28` đến `2026-12-25` hoặc tính động `[TODAY - 180d, TODAY - 1d]`).
  - *Lý do kết thúc ở hôm qua:* Không làm đầy mất các khung giờ trống của hôm nay và ngày mai khi demo đặt lịch trực tiếp.
  - *Lý do dùng đúng 180 ngày:* Khớp với bộ lọc mặc định `180d` (`6 tháng`), `90d` (`3 tháng`) và `30d` (`30 ngày`) của Dashboard.
- **Không sửa dữ liệu gốc:** Giữ nguyên `products` (44), `pet_services` (10), `branches` (4), `combo_packages` (4), `vouchers` (3), `branch_services` (30 dòng mapping), và 3 user demo (`minhanh@petcare.vn`, `staff@petcare.vn`, `admin@petcare.vn`).
- **Không seed `reviews` giả nếu không cần:** Giữ `products.rating_avg` và `review_count` nhất quán với bảng `reviews` (đã đồng bộ ở `V6`).

### 4.2. Chi tiết 10 bảng cần seed (theo đúng thứ tự khóa ngoại)

#### 1. `users` — **40 tài khoản khách hàng mẫu**
- **Cột bắt buộc:** `id` (UUID), `full_name`, `email` (`khach01@seed.petcare.vn` ... `khach40@seed.petcare.vn`), `phone`, `password_hash` (dùng chung hash BCrypt của `password123` để tiện test nếu cần), `role = 'CUSTOMER'`, `referral_code` (VD `SEED_REF01`..`40`), `branch_id = NULL`, `created_at` (rải đều trong 6 tháng, ưu tiên tạo trước ngày đơn đầu tiên của user đó), `default_address`, `notify_vaccine_email = TRUE`, `notify_promo_email = TRUE`.
- **Phân tầng khách hàng để tạo biểu đồ CLV thực tế:**
  - **18 khách (45%) — Nhóm Mới (`1 đơn`):** Mỗi người đúng 1 đơn hợp lệ.
  - **12 khách (30%) — Nhóm Quay lại (`2–3 đơn`):** Mỗi người 2–3 đơn cách nhau 20–45 ngày.
  - **7 khách (17.5%) — Nhóm Thân thiết (`4–6 đơn`):** Mỗi người 4–6 đơn (đặt Spa định kỳ mỗi 30 ngày + mua thêm hạt).
  - **3 khách (7.5%) — Nhóm VIP (`8–12 đơn`):** Mỗi người 8–12 đơn trải suốt 6 tháng.
- Chọn **5 khách hàng** trong nhóm Thân thiết/VIP làm **CTV Affiliate** để nhận hoa hồng 5% khi khách khác mua qua `ref_code`.

#### 2. `pets` — **55–65 thú cưng**
- **Cột bắt buộc:** `id`, `user_id` (lấy từ 40 user mới), `name`, `species` (~60% `'DOG'`, ~40% `'CAT'`), `breed` (Poodle, Corgi, Pomeranian, Golden Retriever, Anh Lông Ngắn, Ba Tư, Ragdoll, Mướp...), `weight_kg` (`2.0` – `28.0`), `last_vaccine_date` (trong vòng 1 năm), `notes`, `created_at`.

#### 3. `branch_time_slots` — **Khung giờ lịch sử cho 4 chi nhánh**
- **4 chi nhánh (`branches.code`):** `br_q1`, `br_pn`, `br_td`, `br_cg`.
- **9 khung giờ chuẩn (khớp `SlotGeneratorService` và `TimeSlotHeatmap`):**
  - `08:30–09:30`, `09:30–10:30`, `10:30–11:30`, `13:30–14:30`, `14:30–15:30`, `15:30–16:30`, `16:30–17:30`, `18:00–19:00`, `19:00–20:00`.
- `max_capacity = 4`. Ràng buộc duy nhất `UNIQUE (branch_id, slot_date, start_time)` → khi insert dùng `ON CONFLICT DO NOTHING`.
- **Số lượng:** Sinh cho 180 ngày quá khứ (tối đa `4 × 9 × 180 = 6.480` dòng, hoặc sinh ít nhất cho toàn bộ các ngày có booking). `booked_count` phải cập nhật **đúng bằng số booking có `status != 'CANCELLED'`** tại slot đó (và `<= 4`).

#### 4. `orders` — **340 đơn hàng (đạt chuẩn 200–500 bản ghi trong 6 tháng)**
- **Phân bố theo tháng (tạo xu hướng tăng trưởng rõ trên Time-series):**
  - Tháng 1 (cách đây 5 tháng): ~**38 đơn**
  - Tháng 2: ~**45 đơn**
  - Tháng 3: ~**52 đơn**
  - Tháng 4: ~**60 đơn**
  - Tháng 5: ~**68 đơn**
  - Tháng 6 (tháng hiện tại tới hôm qua): ~**77 đơn**
- **Nhịp theo ngày trong tuần:** Thứ 7 & Chủ Nhật mật độ đơn cao gấp **~1.6×** so với ngày thường (T2–T6).
- **Phân bố theo chi nhánh (`pickup_branch_id` / `bookings.branch_id`):**
  - `br_q1` (Quận 1): **36%**
  - `br_pn` (Phú Nhuận): **26%**
  - `br_td` (Thủ Đức): **22%**
  - `br_cg` (Cầu Giấy): **16%**
- **Phân bố `order_type`:**
  - `BOOKING_ONLY`: **32%** (~109 đơn)
  - `PRODUCT_ONLY`: **36%** (~122 đơn)
  - `MIXED_CROSS_SELL`: **32%** (~109 đơn — vừa có lịch hẹn vừa có sản phẩm/combo → AOV cao hơn rõ rệt)
- **Phân bố `payment_method` & `delivery_method`:**
  - `payment_method`: `VNPAY` (~72%), `PAY_AT_STORE` (~28%).
  - `delivery_method`: `PICKUP_AT_BRANCH` (~62%), `HOME_DELIVERY` (~38%, chỉ dùng cho `PRODUCT_ONLY` hoặc đơn có SP kèm `shipping_address`).
- **Phân bố `utm_source` (6 kênh chuẩn):**
  - `google_seo` (26%), `facebook` (24%), `direct` (18%), `tiktok` (14%), `affiliate` (10%), `email` (8%).
  - **Quy tắc Affiliate (`utm_source = 'affiliate'`):** Bắt buộc gắn `ref_code` và `referrer_user_id` của một trong 5 CTV mẫu **khác với `user_id` người mua** (chống tự giới thiệu). Nếu `status IN ('PAID', 'COMPLETED')` thì `commission_amount = ROUND(total_amount * 0.05, 2)`, ngược lại `0.00`.
- **Phân bố `status`:**
  - `COMPLETED`: **68%** (~231 đơn)
  - `PAID`: **14%** (~48 đơn)
  - `PROCESSING`: **5%** (~17 đơn — chủ yếu rơi vào 7 ngày gần nhất, `PAY_AT_STORE`)
  - `CANCELLED`: **8%** (~27 đơn — trong đó ~17 đơn có `cancel_reason = 'EXPIRED_5M_UNPAID'`, ~10 đơn `'CUSTOMER_CANCELLED'`/`'ADMIN_CANCELLED'`)
  - `FAILED`: **5%** (~17 đơn — `cancel_reason = 'VNPAY_FAILED_24'` / `'VNPAY_FAILED_51'` / `'VNPAY_FAILED_11'`)
- **Tính tiền chuẩn xác (tránh lệch KPI):**
  - `subtotal` = Tổng tiền lịch dịch vụ + Tổng tiền sản phẩm (giá gốc).
  - `cross_sell_discount`: Giảm 10% sản phẩm khi mua kèm dịch vụ (hoặc chênh lệch giá gói Combo nếu dùng `combo_id`).
  - `voucher_discount`: Nếu áp mã (`PETCARE15`, `COMBO50K`, `NEWPET30K` với ~30% đơn hợp lệ) thì gán `voucher_id`, `voucher_code` khớp bảng `vouchers` và tính đúng mức giảm (tối đa `max_discount`).
  - `discount_amount = cross_sell_discount + voucher_discount`.
  - `shipping_fee = 0` nếu `PICKUP_AT_BRANCH`, hoặc có booking, hoặc `(subtotal - discount_amount) >= 499000`; ngược lại `30000`.
  - `total_amount = subtotal - discount_amount + shipping_fee`.
  - `expires_at = created_at + INTERVAL '5 minutes'`.
  - `order_code`: Định dạng duy nhất (VD `'PC700001'` .. `'PC700340'`).
  - `session_id`: Trùng khớp với `session_id` của sự kiện `purchase` trong `tracking_events`!

#### 5. `order_items` — **~380–460 dòng**
- Sinh cho toàn bộ đơn `PRODUCT_ONLY` và `MIXED_CROSS_SELL` (1–3 sản phẩm/đơn, `quantity` từ 1 đến 3).
- `product_id`, `product_name_snapshot`, `unit_price_snapshot` lấy chính xác từ bảng `products`.
- Với đơn `MIXED_CROSS_SELL`, đặt `is_cross_sell = TRUE`; nếu chọn đúng cặp trong `combo_packages`, gắn `combo_id` tương ứng (~25% số đơn Cross-sell).

#### 6. `bookings` — **~218 lịch hẹn**
- Sinh cho toàn bộ đơn `BOOKING_ONLY` và `MIXED_CROSS_SELL`.
- **Ràng buộc bắt buộc:**
  1. `service_id` **phải thuộc `branch_services`** của `branch_id` đó (VD: `srv_hotel_vip` chỉ có ở `br_pn`, `br_td`; `srv_dental` chỉ có ở `br_q1`; `srv_spa_herbal` chỉ có ở `br_td`).
  2. `pet_id` phải thuộc `orders.user_id`; `pet_name_snapshot` = `pets.name`.
  3. **Mật độ Heatmap theo khung giờ (rất quan trọng):** Phân trọng số cao cho khung giờ vàng **09:30, 10:30, 15:30, 16:30** (đặc biệt tại `br_q1` và `br_pn` để Heatmap hiện các ô **60–84%** và **>=85% đỏ cao điểm**), còn khung **13:30, 18:00, 19:00** cho mật độ thấp hơn (**20–40%**) để biểu đồ có tương phản rõ.
  4. **Trạng thái `bookings.status` đồng bộ với `orders.status`:**
     - `orders.status = 'COMPLETED'` → `bookings.status = 'COMPLETED'`, điền `checked_in_at` (~đúng ngày giờ hẹn) và `checked_in_by_staff_id` = ID của `staff@petcare.vn`.
     - `orders.status IN ('PAID', 'PROCESSING')` → `bookings.status = 'CONFIRMED'`.
     - `orders.status IN ('CANCELLED', 'FAILED')` → `bookings.status = 'CANCELLED'` (và không tính vào `branch_time_slots.booked_count`).
  5. `qr_token` = `'PETCARE-QR|' || order_code || '|' || branch_code || '|' || booking_date || '|' || start_time || '|' || LEFT(MD5(...), 12)` (duy nhất `UNIQUE`), `qr_signature` = chuỗi hex 64 ký tự.

#### 7. `payment_transactions` — **~260 bản ghi**
- Sinh cho các đơn `payment_method = 'VNPAY'` (và các đơn `PAY_AT_STORE` đã `PAID`/`COMPLETED`):
  - `txn_ref` duy nhất (VD `'TXN_' || order_code`).
  - Đơn `PAID`/`COMPLETED`: `status = 'SUCCESS'`, `vnp_response_code = '00'`, `vnp_transaction_no` ngẫu nhiên 8 số, `checksum_verified = TRUE`, `paid_at = created_at + 1~3 phút`.
  - Đơn `FAILED`: `status = 'FAILED'`, `vnp_response_code` phân bổ `'24'` / `'51'` / `'11'`, `checksum_verified = TRUE`, `paid_at = NULL`.
  - Đơn `CANCELLED` (`EXPIRED_5M_UNPAID`): `status = 'FAILED'`, `vnp_response_code = NULL`, `paid_at = NULL`.

#### 8. `care_reminders` — **~45–60 bản ghi**
- Sinh cho các `bookings` có `status = 'COMPLETED'` mà `pet_services.reminder_cycle_days IS NOT NULL` (`30`, `180` hoặc `365` ngày):
  - `due_date = booking_date + reminder_cycle_days`.
  - Nếu `due_date <= hôm qua`: đặt `status = 'SENT'`, `sent_at = due_date + 08:00:00`.
  - Nếu `due_date >= hôm nay`: đặt `status = 'PENDING'`, `sent_at = NULL`.

#### 9. `tracking_events` — **~2.000–2.400 dòng (Phễu + UTM + Thiết bị + Click Spam)**
> **Lưu ý tên cột SQL:** Trong DB cột lưu giá trị là **`event_value`** (không phải `value`), tên bảng là `tracking_events`.

Sinh theo **1.250 phiên (`session_id`)** trong 6 tháng (mỗi phiên giữ cố định `utm_source`, `utm_medium`, `utm_campaign`, `device_type`, `ip_address`, `user_agent`):
- Phân bổ `device_type`: `mobile` (~48%), `desktop` (~42%), `tablet` (~10%).
- **Chuỗi sự kiện Phễu chuyển đổi (giảm dần hợp lý):**
  1. `page_view`: **~1.250 events** (mọi session đều có ít nhất 1 `page_view`).
  2. `product_view` / `service_view`: **~810 events** (~65% session đi tiếp bước 2, gắn `entity_type = 'PRODUCT'`/`'SERVICE'`, `entity_id` là UUID SP/DV thật).
  3. `add_to_cart` / `select_timeslot` / `click_cross_sell`: **~480 events** (~59% của bước 2).
  4. `begin_checkout` (kèm `apply_voucher` cho ~40% số này): **~350 events** (~73% của bước 3).
  5. `purchase`: **~296 events** — **gắn `order_id` (String UUID/Code) và `session_id` khớp 1–1 với các đơn `PAID`/`COMPLETED`/`PROCESSING`** trong bảng `orders`, `event_value = orders.total_amount`.
- **Sự kiện Affiliate (`affiliate_click`):**
  - **~180 click hợp lệ (`is_suspicious = FALSE`):** `utm_source = 'affiliate'`, `utm_medium = 'referral'`, gắn `ref_code` của 5 CTV mẫu, `user_agent` là trình duyệt Chrome/Safari thật.
  - **~48 click spam/gian lận (`is_suspicious = TRUE`):** Chia đều 6 tháng (6–10 click/tháng) để biểu đồ *"Click Affiliate spam đã chặn"* có số liệu cả 6 tháng! Mô phỏng 2 kiểu:
    - Burst 6–8 click từ cùng 1 `ip_address` cách nhau 2–4 giây vào cùng `ref_code`.
    - `user_agent` chứa chữ ký bot (`python-requests/2.31.0`, `curl/8.4.0`, `HeadlessChrome/120.0`).

#### 10. `security_audit_logs` — **40–50 dòng cho Giám sát An toàn Hệ thống**
> **Bắt buộc giữ đúng chính tả chuỗi `action` dưới đây** để khớp với hàm `isAuthAnomaly(...)` và `buildOperationalSafety(...)` trong [AdminAnalyticsService.java](file:///D:/tmdt/BE_PetCare/src/main/java/com/petcare/o2o/module/admin/AdminAnalyticsService.java#L636-L687):

| `action` (chính xác) | `status` | `is_anomalous` | `details` mẫu & kịch bản mô phỏng | Số lượng (6 tháng) |
| :--- | :--- | :---: | :--- | :---: |
| `LOGIN_FAILED` | `FAILED` | `FALSE` (lẻ) / `TRUE` (brute-force) | Sai mật khẩu đơn lẻ (~5 dòng `FALSE`) + 2–3 đợt sai liên tiếp >=5 lần/5 phút cùng IP (~10 dòng `TRUE`) | **12–15 dòng** |
| `LOGIN_RATE_LIMITED` | `BLOCKED` | `TRUE` | Hệ thống chặn `429` khóa IP 15 phút sau brute-force | **3–5 dòng** |
| `ACCESS_DENIED` | `DENIED` | `TRUE` | `CUSTOMER` hoặc khách lạ thử gọi `/api/admin/analytics/overview`, `/api/admin/orders`, `/api/bookings/check-in` | **6–8 dòng** |
| `VNPAY_IPN_CHECKSUM` | `FAILED` | `TRUE` | Giả mạo chữ ký `vnp_SecureHash` ở IPN callback VNPay | **2–3 dòng** |
| `VNPAY_RETURN_CHECKSUM` | `FAILED` | `TRUE` | Tham số URL trả về VNPay bị sửa `vnp_Amount` làm sai chữ ký | **1–2 dòng** |
| `VNPAY_LATE_CONFLICT` | `CONFLICT` | `TRUE` | IPN VNPay báo thành công trễ sau khi đơn quá hạn 5 phút đã `CANCELLED` | **2–3 dòng** |
| `AFFILIATE_BURST` | `FLAGGED` | `TRUE` | Hệ thống gắn cờ IP spam `affiliate_click` > 5 lần/60s | **6–8 dòng** |
| `QR_VERIFY` | `FAILED` | `TRUE` | Quét mã QR check-in có `qrSignature` không hợp lệ / bị giả mạo | **2–3 dòng** |
| `QR_CHECKIN` | `FAILED` | `TRUE` | Nhân viên chi nhánh Quận 1 quét nhầm QR của chi nhánh Phú Nhuận hoặc sai ngày hẹn | **2–3 dòng** |

---

## 5. Kịch bản kiểm thử & đối soát sau khi SV3 hoàn tất

1. **Đối soát DB sau khi chạy script seed:**
   - Tổng số `orders` đạt **300–400** (rải đều 6 tháng, đủ 4 tầng CLV, 4 chi nhánh, 6 kênh UTM, có đơn `FAILED` & `CANCELLED`).
   - Không có `branch_time_slots` nào có `booked_count > max_capacity`.
   - Tổng `orders.total_amount` khớp với `subtotal - discount_amount + shipping_fee`.
   - Số lượng `tracking_events` đạt **1.800–2.400**, bước `purchase` khớp với các đơn hợp lệ.
2. **Kiểm tra Dashboard `/admin` trên trình duyệt:**
   - Đổi bộ lọc `30 ngày` / `3 tháng` / `6 tháng`, click vào 1 cột tháng trên `RevenueTrendChart`, 1 kênh trên `UtmAttributionChart`, 1 chi nhánh trên `TimeSlotHeatmap` → toàn bộ KPI, Phễu chuyển đổi, Cross-sell, CLV và An toàn vận hành cập nhật đồng bộ, không báo `NaN` hay `0%` bất thường.
3. **Kiểm tra Live Update khi bảo vệ đồ án:**
   - Mở web đặt thử 1 đơn mới (hoặc thử login sai 5 lần / quét QR sai) → quay lại `/admin` nhấn F5 → thấy số đơn, doanh thu, bước phễu và log an toàn tăng ngay theo thao tác vừa làm.
4. **Kiểm tra tương thích hệ thống:**
   - Chạy `mvn clean test` ở `BE_PetCare` vẫn phải pass **100% toàn bộ integration tests (34/34)** mà không bị xung đột dữ liệu seed.
