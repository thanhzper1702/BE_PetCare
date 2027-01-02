# KỊCH BẢN KIỂM THỬ TOÀN DIỆN (E2E TEST SCENARIOS) — PETCARE O2O

Tài liệu này cung cấp bộ kịch bản kiểm thử đầy đủ từ đầu đến cuối (**Frontend React + Backend Spring Boot 3 + Neon PostgreSQL + VNPay Sandbox + Gmail SMTP**) nhằm xác nhận hệ thống đáp ứng 100% yêu cầu kỹ thuật, nghiệp vụ TMĐT O2O, bảo mật và phân tích dữ liệu của đồ án cuối môn.

---

## PHẦN 0: CHUẨN BỊ MÔI TRƯỜNG (PRE-FLIGHT CHECKLIST)

### 0.1. Cấu hình `.env`
- **Backend (`D:\tmdt\BE_PetCare\.env`):**
  - `SPRING_DATASOURCE_URL` / `USERNAME` / `PASSWORD`: trỏ Neon PostgreSQL (`sslmode=require`, tắt `Connection pooling`).
  - `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET`, `VNPAY_PAY_URL`, `VNPAY_RETURN_URL=http://localhost:3000/payment/vnpay-return`.
  - `MAIL_USERNAME`, `MAIL_PASSWORD` (App Password 16 ký tự viết liền).
  - Khuyến nghị khi test local: `FE_PUBLIC_BASE_URL=http://localhost:3000`.
- **Frontend (`D:\tmdt\FE_PetCare\.env`):**
  - `NEXT_PUBLIC_USE_MOCK=false`
  - `NEXT_PUBLIC_API_BASE_URL=http://localhost:8080/api`
  - `NEXT_PUBLIC_SITE_URL=http://localhost:3000`

### 0.2. Khởi chạy hệ thống
- Terminal 1 (Backend):
  ```powershell
  cd D:\tmdt\BE_PetCare
  mvn spring-boot:run
  ```
  - Kỳ vọng: Log báo `Schema "public" is up to date`, `Started PetCareApplication`, Swagger UI mở được tại `http://localhost:8080/swagger-ui.html`.
- Terminal 2 (Frontend):
  ```powershell
  cd D:\tmdt\FE_PetCare
  npm run dev
  ```
  - Kỳ vọng: Mở được `http://localhost:3000`, DevTools → Network thấy các request gọi thật tới `http://localhost:8080/api/...` (không chạy mock).

### 0.3. Dữ liệu test có sẵn trong DB (`V2__seed_catalog_branches_vouchers.sql`)

| Vai trò | Email | Mật khẩu | Mã giới thiệu (`referral_code`) |
| --- | --- | --- | --- |
| Khách hàng (`CUSTOMER`) | `minhanh@petcare.vn` | `password123` | `PET_MINH99` |
| Nhân viên quầy (`STAFF`) | `staff@petcare.vn` | `password123` | `PET_STAFF1` |
| Quản trị viên (`ADMIN`) | `admin@petcare.vn` | `password123` | `PET_ADMIN1` |

**Voucher hợp lệ:**
- `PETCARE15`: Giảm **15%** (tối đa **100.000₫**), đơn tối thiểu **300.000₫**.
- `COMBO50K`: Giảm trực tiếp **50.000₫**, đơn tối thiểu **450.000₫**.
- `NEWPET30K`: Giảm trực tiếp **30.000₫**, đơn tối thiểu **200.000₫**.

**Thẻ ngân hàng test VNPay Sandbox (Ngân hàng NCB):**
- Số thẻ: `9704198526191432198`
- Tên chủ thẻ: `NGUYEN VAN A`
- Ngày phát hành: `07/15`
- Mật khẩu OTP: `123456`

---

## PHẦN 1: KIỂM THỬ TỰ ĐỘNG BACKEND (18 INTEGRATION TESTS)

Chạy toàn bộ bộ test tự động trên H2 PostgreSQL compatibility mode + Flyway `V1`/`V2`/`V3` + Hibernate `ddl-auto: validate`:

```powershell
cd D:\tmdt\BE_PetCare
mvn clean test
```

| Suite | Số test | Nghiệp vụ được xác minh tự động | Kết quả kỳ vọng |
| --- | :---: | --- | --- |
| `AuthAndSecurityIntegrationTest` | 5 | Đăng nhập 3 vai trò, đăng ký + chặn trùng email `409`, chặn khách vãng lai `401`, RBAC `403` + log bất thường, Brute-force 5 lần sai -> `isAnomalous=true` | `5/5 PASS` |
| `CatalogAndBranchIntegrationTest` | 4 | 44 sản phẩm (search/filter/sort/page/slug), 10 dịch vụ, 4 combo, 4 chi nhánh + Haversine, tự sinh 9 time slots, validate 3 voucher | `4/4 PASS` |
| `CheckoutHoldAndExpirationIntegrationTest` | 3 | Cross-sell 10% + voucher + ship + **giữ chỗ tức thì**, tự hủy sau 5p hoàn trả slot/tồn kho/voucher, xung đột thanh toán trễ `409`, VNPay bad checksum `97`, VNPay failed `24` hoàn kho, IPN `00` + idempotent `02`, `CareReminder`, Check-in QR + chống giả mạo, ảnh QR PNG + PDF tiếng Việt, Review `verifiedPurchase`, **đua 6 luồng tranh 1 slot cuối (1 thắng `201`, 5 thua `409`)** | `3/3 PASS` |
| `PortalAdminAndSyncIntegrationTest` | 4 | Đồng bộ ảnh `.webp` & `pageSize=200`, `GET /api/vouchers`, Account Portal (`PUT /auth/me`, `PUT /auth/password`, CRUD `/pets` với `petType`/`breed`), checkout `PAY_AT_STORE`, ký số `invoice.pdf?sig=`, Notifications, khách hủy đơn `PATCH /orders/{id}/cancel`, RBAC `403` & Admin BI/CRUD (`/api/admin/**`) | `4/4 PASS` |
| `TrackingAndAffiliateIntegrationTest` | 2 | `POST /api/events/batch` (`202`), chống trùng `eventId`/`purchase`, chống spam click burst `>= 3` lần/60s (`isSuspicious=true`), tính hoa hồng Affiliate 5%, chặn tự giới thiệu | `2/2 PASS` |

---

## PHẦN 2: KỊCH BẢN KIỂM THỬ END-TO-END (FE ↔ BE ↔ NEON ↔ VNPAY ↔ GMAIL)

---

### NHÓM 1: XÁC THỰC, BẮT BUỘC ĐĂNG NHẬP & BẢO MẬT (AUTH / RBAC / AUDIT)

#### TC-01.1 — Chặn khách vãng lai (Mandatory Login) & Dọn sạch giỏ khi Đăng xuất
- **Thao tác (chưa đăng nhập / tab ẩn danh):**
  1. Mở `http://localhost:3000/san-pham`, bấm **Thêm vào giỏ** trên thẻ sản phẩm hoặc trong trang chi tiết `/san-pham/{slug}`.
  2. Vào `/dat-lich`, chọn chi nhánh/dịch vụ/giờ/bé thú cưng → bấm **Xác nhận đặt lịch**.
  3. Truy cập trực tiếp URL `http://localhost:3000/gio-hang` hoặc `http://localhost:3000/thanh-toan`.
  4. Đăng nhập tài khoản A, thêm sản phẩm vào giỏ → bấm **Đăng xuất** → kiểm tra badge giỏ hàng và quay lại trang chủ.
  5. Gọi API trực tiếp qua PowerShell (không có header `Authorization`):
     ```powershell
     foreach ($url in @(
       "http://localhost:8080/api/orders/me",
       "http://localhost:8080/api/pets",
       "http://localhost:8080/api/notifications",
       "http://localhost:8080/api/affiliate/summary"
     )) {
       try { Invoke-WebRequest $url -UseBasicParsing } catch { "$url -> $($_.Exception.Response.StatusCode.value__)" }
     }
     ```
- **Kết quả mong đợi:**
  - Trên UI (bước 1–3): Frontend chặn ngay lập tức, hiện toast nhắc đăng nhập và điều hướng sang `/dang-nhap?redirect=...`, **không thêm item vào giỏ** và không cho mở `/gio-hang` hay `/thanh-toan`.
  - Sau khi Đăng xuất (bước 4): Giỏ hàng về `0`, `localStorage` giỏ hàng và cache React Query của tài khoản cũ bị xóa sạch hoàn toàn.
  - Trên Backend (bước 5): Mọi endpoint bảo vệ và `POST /api/orders/checkout` trả về HTTP **`401 Unauthorized`** với thông báo `"Vui lòng đăng nhập để thực hiện chức năng này."`.

#### TC-01.2 — Đăng ký tài khoản mới & Kiểm tra trùng Email
- **Thao tác:**
  1. Vào `/dang-ky`, nhập Họ tên, **Email thật của bạn** (để nhận email VNPay/xác nhận ở các TC sau), SĐT (`0912345678`), mật khẩu (`password123`) → bấm **Đăng ký**.
  2. Thử đăng ký lại cùng email đó lần thứ 2.
- **Kết quả mong đợi:**
  - Lần 1: HTTP `201 Created`, tự đăng nhập, được cấp mã `referralCode` duy nhất (ví dụ `PET_...`), chuyển hướng thành công.
  - DB Neon: bảng `users` có dòng mới với `password_hash` dạng `$2a$10$...` (BCrypt), bảng `security_audit_logs` có dòng `action = 'REGISTER'`, `status = 'SUCCESS'`.
  - Lần 2: HTTP **`409 Conflict`** — báo email đã được đăng ký.

#### TC-01.3 — Phát hiện tấn công dò mật khẩu (Brute-Force Detection)
- **Thao tác:**
  1. Vào `/dang-nhap`, nhập email `minhanh@petcare.vn` và cố tình gõ **sai mật khẩu 5 lần liên tiếp** trong vòng 5 phút.
  2. Đăng nhập bằng `admin@petcare.vn` / `password123` → gọi Swagger `GET /api/admin/audit-logs?anomalousOnly=true`.
- **Kết quả mong đợi:**
  - Mỗi lần sai mật khẩu trả về HTTP **`401 Unauthorized`**.
  - Từ lần sai thứ 5, `security_audit_logs` xuất hiện bản ghi `action = 'LOGIN_FAILED'`, **`is_anomalous = true`** với mô tả phát hiện đăng nhập sai liên tiếp.

#### TC-01.4 — Chặn leo thang đặc quyền (RBAC)
- **Thao tác:**
  1. Đăng nhập tài khoản khách `minhanh@petcare.vn` (`CUSTOMER`).
  2. Copy JWT token trong `localStorage` → thử gọi trên Swagger hoặc PowerShell:
     - `POST /api/bookings/check-in`
     - `GET /api/admin/audit-logs`
     - `GET /api/admin/analytics/overview`
     - `GET /api/admin/orders`
     - `POST /api/admin/vouchers`
- **Kết quả mong đợi:**
  - Tất cả endpoint trên đều trả về HTTP **`403 Forbidden`**.
  - Bảng `security_audit_logs` ghi nhận dòng `action = 'ACCESS_DENIED'`, `is_anomalous = true`.

---

### NHÓM 2: DANH MỤC SẢN PHẨM, DỊCH VỤ, COMBO & CHI NHÁNH O2O

#### TC-02.1 — Tìm kiếm, lọc, sắp xếp & phân trang Catalog
- **Thao tác:**
  1. Vào `/san-pham`: kiểm tra tổng **44 sản phẩm**, chuyển trang `1 -> 2 -> 3 -> 4`.
  2. Gõ tìm kiếm `Royal Canin`, chọn danh mục `Thức ăn (FOOD)`, loài `Mèo (CAT)`, sắp xếp `Giá tăng dần`.
  3. Click mở chi tiết 1 sản phẩm (`/san-pham/{slug}`).
  4. Vào `/dich-vu` (kiểm tra đủ **10 dịch vụ**) và `/chien-dich/combo-spa-tiet-kiem` (kiểm tra đủ **4 gói Combo**).
- **Kết quả mong đợi:**
  - Tất cả gọi API thật `/api/products`, `/api/services`, `/api/combos`, dữ liệu hiển thị khớp 100% với Neon DB, giá sắp xếp tăng dần đúng thứ tự.
  - Toàn bộ ảnh local hiển thị định dạng `.webp` sắc nét (`200 OK` trong DevTools Network), không có link `/images/*.jpg` hoặc ảnh lỗi `404`.

#### TC-02.2 — Tìm chi nhánh gần nhất (Haversine) & Khung giờ thực (Real-time Slots)
- **Thao tác:**
  1. Vào `/chi-nhanh` (hoặc gọi Swagger `GET /api/branches?lat=10.7769&lng=106.7009`).
  2. Vào `/dat-lich`, chọn chi nhánh **PetCare Quận 1**, dịch vụ **Spa Tắm & Vệ sinh Toàn diện 7 Bước**, chọn ngày **ngày mai**.
- **Kết quả mong đợi:**
  - Danh sách 4 chi nhánh có `distanceKm` tăng dần, **PetCare Quận 1 (`br_q1`)** đứng đầu (~0.6 km).
  - API `/api/branches/br_q1/slots?date=...` trả về đúng **9 khung giờ** (`08:30` đến `19:00`), `capacity = 4`, `bookedCount = 0`, `available = true`.
  - Chọn khung giờ đã qua trong ngày hôm nay sẽ bị vô hiệu hóa (`available = false`) và backend chặn `400 Bad Request` nếu cố tình gửi API.

---

### NHÓM 3: VOUCHER, CROSS-SELL O2O & GIỮ CHỖ TỨC THÌ (ATOMIC HOLD)

#### TC-03.1 — Lấy danh sách Voucher & Kiểm thử Validate Voucher
- **Thao tác** (trên `/gio-hang` hoặc Swagger `GET /api/vouchers` & `POST /api/vouchers/validate`):
  0. Vào `/gio-hang` (khi giỏ có sản phẩm): kiểm tra mục mã giảm giá tự tải 3 voucher gợi ý từ `GET /api/vouchers` (`PETCARE15`, `COMBO50K`, `NEWPET30K`).
  1. Nhập `COMBO50K` khi giỏ < 450.000₫ → kỳ vọng `valid = false`, báo đơn tối thiểu.
  2. Nhập `COMBO50K` khi giỏ >= 450.000₫ → kỳ vọng `valid = true`, giảm `50.000₫`.
  3. Nhập `PETCARE15` với `subtotal = 1.000.000₫` → kỳ vọng `valid = true`, giảm kịch trần `100.000₫` (không phải 150.000₫).
  4. Nhập mã sai `FAKE999` → kỳ vọng `valid = false`.

#### TC-03.2 — Đặt đơn O2O Cross-sell & Kiểm tra giữ chỗ ngay lập tức
- **Thao tác:**
  1. Đăng nhập tài khoản có **email thật của bạn** (để nhận email ở TC-04.1).
  2. Vào `/dat-lich`: đặt **Spa Tắm 7 Bước (`220.000₫`)** tại **PetCare Quận 1**, ngày **ngày mai**, khung giờ **`08:30 - 09:30`**, nhập thông tin bé (ví dụ: Tên `Mochi`, Loài `Mèo`, Cân nặng `4.2 kg`) → thêm vào giỏ.
  3. Thêm thêm **2 x Cát Đậu nành Cature (`prod_04`, `129.000₫` × 2 = `258.000₫`)** vào cùng giỏ hàng.
  4. Trước khi bấm Thanh toán, ghi nhận giá trị hiện tại trong Neon DB của `prod_04` (`stock_qty`, `flash_sale_sold`), `branch_time_slots` khung `08:30` (`booked_count`), và voucher `COMBO50K` (`used_count`).
  5. Tại `/gio-hang`: chọn **Giao hàng tận nơi (`HOME_DELIVERY`)**, áp mã **`COMBO50K`**, sang `/thanh-toan`, điền địa chỉ giao hàng → bấm **Thanh toán VNPay**.
- **Kết quả mong đợi (trước cả khi nhập thẻ VNPay):**
  - Trình duyệt chuyển hướng tới trang cổng thanh toán **VNPay Sandbox** (URL chứa `vnp_SecureHash=...`).
  - Kiểm tra tính giá server-side trên bảng `orders` (Neon DB):
    - `order_type = 'MIXED_CROSS_SELL'`
    - `status = 'PENDING_PAYMENT'`
    - `expires_at` ≈ `created_at + 5 phút`
    - `subtotal = 478.000₫` (`220.000 + 258.000`)
    - `cross_sell_discount = 25.800₫` (10% trên `258.000₫` sản phẩm)
    - `voucher_discount = 50.000₫` (`COMBO50K`)
    - `shipping_fee = 25.000₫` (vì tiền sản phẩm `258.000 < 499.000₫`)
    - **`total_amount = 427.200₫`**
  - Kiểm tra **Giữ chỗ nguyên tử (Atomic Hold)** trong Neon DB ngay lúc đang ở màn hình VNPay:
    - `branch_time_slots.booked_count` tăng **+1** (`0 -> 1`).
    - `products.stock_qty` của `prod_04` giảm **-2**, `flash_sale_sold` tăng **+2**.
    - `vouchers.used_count` của `COMBO50K` tăng **+1**.
    - `bookings.status = 'PENDING_PAYMENT'`, đã sinh `qr_token` và `qr_signature`.

---

### NHÓM 4: THANH TOÁN VNPAY SANDBOX, EMAIL TỰ ĐỘNG & TỰ HỦY 5 PHÚT

#### TC-04.1 — Thanh toán VNPay Sandbox Thành công + Email xác nhận + QR + CareReminder
- **Thao tác (tiếp nối ngay từ màn hình VNPay ở TC-03.2, trong vòng 5 phút):**
  1. Chọn **Thẻ nội địa và tài khoản ngân hàng** → chọn **NCB**.
  2. Nhập thẻ test: Số thẻ `9704198526191432198`, Tên `NGUYEN VAN A`, Ngày phát hành `07/15` → **Tiếp tục**.
  3. Nhập OTP `123456` → **Thanh toán**.
- **Kết quả mong đợi:**
  - VNPay chuyển hướng về `http://localhost:3000/payment/vnpay-return?vnp_...`.
  - Trang FE hiển thị **Thanh toán thành công!**, mã đơn `#PC...`, tổng tiền `427.200₫`, **ảnh mã QR check-in**, danh sách sản phẩm đã mua, và nút **Lưu ảnh QR** tải được file `.svg`.
  - Trong Neon DB:
    - `orders.status = 'PAID'`, `invoice_signature` có chuỗi HMAC-SHA256.
    - `payment_transactions.status = 'SUCCESS'`, `checksum_verified = true`, `vnp_response_code = '00'`, `paid_at` khác NULL.
    - `bookings.status = 'CONFIRMED'`.
    - `pets` tự động lưu hồ sơ bé `Mochi`.
    - `care_reminders` tự động tạo 1 lịch nhắc chăm sóc mới (`status = 'PENDING'`, `due_date = booking_date + 30 ngày`).
  - **Kiểm tra hộp thư Gmail thật:** nhận được email tiêu đề `Xác nhận Đơn hàng #PC... - PetCare O2O` có đầy đủ thông tin đơn hàng, lịch hẹn, mã QR và link hóa đơn.

#### TC-04.2 — Thanh toán VNPay Hủy / Thất bại → Hoàn trả Slot & Tồn kho ngay
- **Thao tác:**
  1. Tạo một đơn mới (đặt khung giờ `09:30 - 10:30` ngày mai + 1 sản phẩm + áp mã `NEWPET30K`).
  2. Sang trang VNPay Sandbox → bấm nút **Hủy thanh toán** (hoặc nhập sai OTP để nhận mã lỗi `24`).
- **Kết quả mong đợi:**
  - Chuyển về `/payment/vnpay-return` báo giao dịch không thành công / đã hủy.
  - Neon DB: `orders.status = 'FAILED'`, `bookings.status = 'CANCELLED'`, `payment_transactions.status = 'FAILED'`.
  - **Toàn bộ tài nguyên được hoàn trả:** `booked_count` giảm `-1`, `stock_qty` cộng lại `+1`, `vouchers.used_count` giảm `-1`.

#### TC-04.3 — Tự hủy sau 5 phút nếu chưa thanh toán (`OrderExpirationJob`) & Email bỏ giỏ (`AbandonedOrderReminderJob`)
- **Thao tác:**
  1. Tạo một đơn mới (đặt khung giờ `10:30 - 11:30` ngày mai + 1 sản phẩm).
  2. Khi trình duyệt vừa nhảy sang trang VNPay → **đóng tab luôn, không thanh toán**.
  3. Chờ **5 phút 30 giây** *(hoặc để test nhanh không cần đợi 5 phút, chạy câu SQL ở Phần 3 để lùi `expires_at` và `created_at` về 6 phút trước, rồi đợi tối đa 30–60 giây cho Cron Job tự quét)*.
- **Kết quả mong đợi:**
  - Log console Backend in: `[OrderExpirationJob] Đã tự hủy 1 đơn quá hạn 5 phút và hoàn trả khung giờ/tồn kho.`
  - Neon DB: `orders.status = 'CANCELLED'`, `cancel_reason = 'EXPIRED_5M_UNPAID'`, `bookings.status = 'CANCELLED'`.
  - Slot `10:30`, tồn kho sản phẩm và lượt voucher quay về đúng giá trị trước khi đặt.
  - Sau ~60 giây, `AbandonedOrderReminderJob` chạy -> `orders.abandoned_email_sent_at` được cập nhật, và **Gmail nhận được email nhắc đơn hàng bỏ quên** kèm mã ưu đãi `PETCARE15` + nút quay lại giỏ hàng gắn UTM.

#### TC-04.4 — Kiểm tra Chữ ký VNPay giả mạo (`RspCode 97`) & IPN Idempotent (`RspCode 02`)
- **Thao tác** (trên PowerShell hoặc Swagger):
  1. Gọi `GET http://localhost:8080/api/payments/vnpay/ipn?vnp_TxnRef=PC123456&vnp_Amount=10000000&vnp_ResponseCode=00&vnp_SecureHash=fakehash123`.
  2. Copy đúng URL query string của đơn đã `PAID` từ lịch sử trình duyệt `/payment/vnpay-return?...` và gọi lại `GET http://localhost:8080/api/payments/vnpay/ipn?...`.
- **Kết quả mong đợi:**
  - Lần 1 (chữ ký giả): trả `{"RspCode":"97","Message":"Invalid Checksum"}` + ghi log bất thường `VNPAY_IPN_CHECKSUM` trong `security_audit_logs`.
  - Lần 2 (gọi lại đơn đã `PAID`): trả `{"RspCode":"02","Message":"Order already confirmed"}`, không xử lý trùng đơn hay gửi trùng email.

#### TC-04.5 — Đặt đơn Thanh toán tại chi nhánh / COD (`PAY_AT_STORE`)
- **Thao tác:**
  1. Thêm 1 dịch vụ (ví dụ khung `15:00 - 16:00` ngày mai tại **PetCare Quận 1**) hoặc 1 sản phẩm vào giỏ.
  2. Tại `/thanh-toan`, chọn **Thanh toán tại chi nhánh / COD** (`paymentMethod = PAY_AT_STORE`) → bấm hoàn tất đơn.
- **Kết quả mong đợi:**
  - Trình duyệt chuyển thẳng về `/payment/vnpay-return?vnp_ResponseCode=00&vnp_TxnRef=PC...&method=PAY_AT_STORE` báo đặt đơn / giữ chỗ thành công.
  - Neon DB: `orders.status = 'PROCESSING'`, `orders.payment_method = 'PAY_AT_STORE'`, `bookings.status = 'CONFIRMED'`; slot, tồn kho và voucher được giữ ngay lập tức; `care_reminders`, `notifications` và email xác nhận được tạo tự động.
  - Vé QR của đơn này vẫn dùng được để Staff quét check-in tại `/staff/check-in`.

#### TC-04.6 — Khách hàng tự hủy đơn (`PATCH /api/orders/{orderId}/cancel`)
- **Thao tác:**
  1. Vào `/tai-khoan/don-hang`, chọn đơn `PAY_AT_STORE` vừa tạo ở TC-04.5 (hoặc đơn `PENDING_PAYMENT` chưa quá hạn 5 phút) → bấm **Hủy đơn**.
  2. Kiểm tra lại đơn đã `PAID` hoặc có lịch hẹn đã `CHECKED_IN`/`COMPLETED`.
- **Kết quả mong đợi:**
  - Bước 1: `PATCH /api/orders/{orderId}/cancel` trả `200 OK`, `status = 'CANCELLED'`, `cancel_reason = 'CUSTOMER_CANCELLED'`; toàn bộ `booked_count`, `stock_qty` và `vouchers.used_count` được hoàn trả ngay; xuất hiện thông báo hủy đơn trong `/tai-khoan/thong-bao`.
  - Bước 2: Không hiển thị nút hủy (hoặc gọi API trực tiếp bị chặn **`409 Conflict`**).

---

### NHÓM 5: CHỐNG OVERSELLING ĐA LUỒNG (CONCURRENCY TEST)

#### TC-05.1 — Kiểm chứng bằng 6 luồng tranh 1 slot cuối
- **Cách 1 (Khuyến nghị — chuẩn xác từng mili-giây):**
  ```powershell
  cd D:\tmdt\BE_PetCare
  mvn test -Dtest=CheckoutHoldAndExpirationIntegrationTest#concurrentCheckoutRaceForLastRemainingSlotAllowsExactlyOneWinner
  ```
  - Kỳ vọng: `Tests run: 1, Failures: 0` — đúng **1 request `201 Created`**, **5 request `409 Conflict`**, `booked_count == max_capacity` (không bao giờ vượt sức chứa).
- **Cách 2 (Demo trực quan trên 2 tab trình duyệt):**
  - Chạy SQL chỉnh `booked_count = 3` (còn đúng 1 chỗ trong `max_capacity = 4`) cho khung giờ `14:30` ngày mai → mở 2 tab cùng chọn giờ `14:30` rồi bấm **Thanh toán** cùng lúc → 1 tab sang VNPay, tab kia hiện toast đỏ báo khung giờ đã hết chỗ (`409`).

---

### NHÓM 6: CHECK-IN QR TẠI QUẦY, ẢNH QR PNG & HÓA ĐƠN PDF KÝ SỐ

#### TC-06.1 — Nhân viên quét QR Check-in (`STAFF`) & Chống quét trùng / giả mạo
- **Thao tác:**
  1. Vào `/tai-khoan/don-hang` của khách hàng vừa thanh toán ở TC-04.1 → mở vé QR và copy chuỗi **`PETCARE-QR|PC...|...`**.
  2. Đăng xuất → đăng nhập tài khoản nhân viên **`staff@petcare.vn` / `password123`**.
  3. Vào `/staff/check-in`, dán chuỗi QR vừa copy → bấm **Xác thực & Check-in ngay**.
  4. Bấm **Xác thực & Check-in ngay** thêm lần thứ 2 với cùng mã QR đó.
  5. Sửa 1 ký tự trong mã QR rồi bấm xác thực.
- **Kết quả mong đợi:**
  - Lần 1: Hiện khung xanh thành công (`Check-in thành công cho đơn #PC...`) — áp dụng hợp lệ cho cả đơn `PAID` lẫn đơn `PROCESSING` thanh toán tại quầy (`PAY_AT_STORE`). Trong DB `bookings.status = 'CHECKED_IN'`, `checked_in_at` và `checked_in_by_staff_id` được lưu, `security_audit_logs` ghi `QR_CHECKIN` và khách nhận thông báo đã check-in.
  - Lần 2 (quét lại): Trả về **`409 Conflict`** — báo lịch hẹn đã được check-in trước đó.
  - Lần 3 (QR giả): Trả về **`404`** hoặc **`400`** — không cho check-in.

#### TC-06.2 — Kiểm tra Hóa đơn PDF tiếng Việt (JWT & Signed URL `?sig=`) & Ảnh QR PNG
- **Thao tác:**
  1. Từ `/tai-khoan/don-hang`, bấm nút **Hóa đơn PDF** (`window.open(order.invoicePdfUrl)` với tham số `?sig=...`), sau đó thử xóa/sửa 1 ký tự của `?sig=` rồi mở lại khi chưa gửi JWT.
  2. Dùng JWT của tài khoản khác gọi `GET /api/orders/{orderId}/invoice.pdf` (không có `sig`).
  3. Lấy URL ảnh QR từ Email xác nhận (`/api/qr/{bookingId}.png?sig=...`) mở trên trình duyệt, sau đó thử đổi 1 ký tự của `sig=...`.
- **Kết quả mong đợi:**
  - Link `invoicePdfUrl` có `sig` hợp lệ tải về hóa đơn PDF `200 OK` dù mở ở tab mới không đính kèm header Bearer; hiển thị **tiếng Việt có dấu rõ nét**, đầy đủ mã đơn, chi tiết, tổng tiền và chữ ký điện tử `invoiceSignature`.
  - Gọi `/invoice.pdf` không JWT và không `sig` → trả **`401 Unauthorized`**; `sig` sai hoặc dùng JWT của tài khoản khác → trả **`403 Forbidden`**.
  - Ảnh QR PNG hợp lệ hiển thị rõ mã QR; đổi sai `sig` → bị chặn **`403 Forbidden`**.

---

### NHÓM 7: HỒ SƠ THÚ CƯNG & ĐÁNH GIÁ XÁC THỰC (VERIFIED REVIEW)

#### TC-07.1 — Quản lý hồ sơ thú cưng (`/tai-khoan/thu-cung` & `/api/pets`)
- **Thao tác:**
  1. Đăng nhập tài khoản ở TC-04.1 → vào `/tai-khoan/thu-cung`.
  2. Thêm mới 1 thú cưng (chọn `petType`: `CAT`, nhập `breed`: `Anh Lông Ngắn`, cân nặng, ngày tiêm gần nhất, ghi chú) → bấm Lưu.
  3. Sửa tên & giống của thú cưng vừa tạo (`PUT /api/pets/{id}`), sau đó bấm Xóa (`DELETE /api/pets/{id}`).
  4. Thử xóa bé `Mochi` (đã có booking ở TC-04.1).
- **Kết quả mong đợi:**
  - Danh sách ban đầu hiển thị bé `Mochi` tự động lưu từ TC-04.1.
  - Tạo mới (`201`), chỉnh sửa (`200`) và xóa bé chưa từng đặt lịch (`204`) thành công, dữ liệu lưu đúng `species`/`breed` trong bảng `pets`.
  - Xóa bé đã phát sinh lịch hẹn bị chặn an toàn **`409 Conflict`** kèm thông báo rõ ràng.

#### TC-07.2 — Đánh giá đã xác thực mua hàng (`verifiedPurchase`)
- **Thao tác** (trên Swagger với JWT khách đã mua `prod_04` ở TC-04.1):
  1. Gọi `POST /api/reviews` cho `targetType: "PRODUCT"`, `targetId: "prod_04"`, `rating: 5`, `comment: "Cát vón cực nhanh, rất khử mùi!"`.
  2. Gọi `POST /api/reviews` cho sản phẩm chưa mua `prod_09`, `rating: 4`, `comment: "Nhìn đẹp"`.
- **Kết quả mong đợi:**
  - Review cho `prod_04` trả về **`verifiedPurchase = true`**, `order_id` liên kết đúng đơn `PAID`, và `products.review_count` tăng `+1`.
  - Review cho `prod_09` trả về **`verifiedPurchase = false`**.
  - Gọi `GET /api/products/cat-dau-nanh-huu-co-khong-bui-cature-6l` thấy review mới hiện trong mảng `reviews`.

---

### NHÓM 8: FIRST-PARTY EVENT TRACKING, AFFILIATE 5% & CHỐNG GIAN LẬN

#### TC-08.1 — Tracking sự kiện hành vi người dùng (`POST /api/events/batch`)
- **Thao tác:**
  1. Mở F12 → tab **Network**, lướt qua trang chủ, xem 1 sản phẩm, xem 1 dịch vụ, thêm vào giỏ hàng.
- **Kết quả mong đợi:**
  - Trình duyệt gửi batch request tới `POST http://localhost:8080/api/events/batch` nhận HTTP **`202 Accepted`**.
  - Bảng `tracking_events` trên Neon lưu các dòng `page_view`, `product_view`, `service_view`, `add_to_cart`, `begin_checkout`, `purchase` kèm `session_id`, `utm_source`, `device_type`, `ip_address`.

#### TC-08.2 — Luồng Affiliate 5% (Có chuyển đổi thật) & Chặn tự giới thiệu (Self-Referral)
- **Thao tác:**
  1. Đăng nhập `minhanh@petcare.vn` → vào `/affiliate` → bấm **Sao chép liên kết** (`http://localhost:3000/?ref=PET_MINH99&utm_source=affiliate&utm_medium=referral`).
  2. **Mở cửa sổ Ẩn danh (Incognito)**, dán link giới thiệu đó vào trình duyệt → chờ 2 giây để `affiliate_click` gửi về BE.
  3. Trong cửa sổ Ẩn danh đó, đăng nhập bằng **tài khoản khác** (tài khoản bạn tạo ở TC-01.2), mua 1 sản phẩm bất kỳ (ví dụ `prod_05`, `195.000₫`, chọn `Nhận tại chi nhánh`) và thanh toán thành công trên **VNPay Sandbox**.
  4. Quay lại trình duyệt chính của `minhanh@petcare.vn` → F5 trang `/affiliate`.
  5. **Test chặn tự giới thiệu:** Chính `minhanh@petcare.vn` dán link `PET_MINH99` của mình vào tab của chính mình rồi tự đặt 1 đơn mới.
- **Kết quả mong đợi:**
  - Bước 4: Trang `/affiliate` của `minhanh@petcare.vn` hiển thị tăng **Lượt truy cập hợp lệ (`validClicks`)**, **Đơn chuyển đổi (`convertedOrders`)**, **Hoa hồng ước tính (`estimatedCommission` = 5% giá trị đơn)** và hiện mã đơn trong bảng lịch sử giới thiệu.
  - Bước 5 (Tự giới thiệu): Đơn hàng tạo bình thường, nhưng trong DB Neon `referrer_user_id IS NULL`, `ref_code IS NULL` và **`commission_amount = 0`**.

#### TC-08.3 — Anti-Fraud: Phát hiện Click ảo (Burst Click Spam)
- **Thao tác:** Chạy lệnh PowerShell sau gửi 3 sự kiện `affiliate_click` liên tiếp trong 1 giây từ cùng 1 IP:
  ```powershell
  $body = @{
    events = @(
      @{ eventId = "burst-" + [guid]::NewGuid(); eventName = "affiliate_click"; timestamp = (Get-Date).ToString("o"); sessionId = "s1"; pagePath = "/?ref=PET_MINH99"; utmSource = "affiliate"; refCode = "PET_MINH99"; deviceType = "mobile" },
      @{ eventId = "burst-" + [guid]::NewGuid(); eventName = "affiliate_click"; timestamp = (Get-Date).ToString("o"); sessionId = "s2"; pagePath = "/?ref=PET_MINH99"; utmSource = "affiliate"; refCode = "PET_MINH99"; deviceType = "mobile" },
      @{ eventId = "burst-" + [guid]::NewGuid(); eventName = "affiliate_click"; timestamp = (Get-Date).ToString("o"); sessionId = "s3"; pagePath = "/?ref=PET_MINH99"; utmSource = "affiliate"; refCode = "PET_MINH99"; deviceType = "mobile" }
    )
  } | ConvertTo-Json -Depth 5
  Invoke-RestMethod -Uri "http://localhost:8080/api/events/batch" -Method Post -ContentType "application/json" -Headers @{ "X-Forwarded-For" = "203.0.113.99"; "User-Agent" = "Mozilla/5.0" } -Body $body
  ```
- **Kết quả mong đợi:**
  - Phản hồi JSON: `acceptedCount: 3`, **`suspiciousCount: 1`**.
  - Trang `/affiliate` của `minhanh@petcare.vn` tăng `suspiciousClicks`, không cộng click ảo vào `validClicks`.
  - Bảng `security_audit_logs` ghi nhận dòng `action = 'AFFILIATE_BURST'`, `is_anomalous = true`.

---

### NHÓM 9: ACCOUNT PORTAL KHÁCH HÀNG (`/tai-khoan`)

#### TC-09.1 — Cập nhật thông tin cá nhân & tùy chọn Email (`PUT /api/auth/me`)
- **Thao tác:**
  1. Đăng nhập `minhanh@petcare.vn` → vào `/tai-khoan`.
  2. Chỉnh sửa Họ tên, Số điện thoại, **Địa chỉ giao hàng mặc định**, bật/tắt tùy chọn **Nhắc lịch tiêm / Spa** (`notifyVaccineEmail`) và **Tin khuyến mãi** (`notifyPromoEmail`) → bấm Lưu.
  3. F5 tải lại trang.
- **Kết quả mong đợi:**
  - `PUT /api/auth/me` trả về `200 OK`, F5 vẫn giữ nguyên các giá trị vừa lưu; đi sang `/thanh-toan` thấy địa chỉ mặc định tự điền sẵn.

#### TC-09.2 — Đổi mật khẩu tài khoản (`PUT /api/auth/password`)
- **Thao tác** *(nên thử trên tài khoản đăng ký ở TC-01.2 để không đổi mật khẩu tài khoản seed)*:
  1. Nhập **sai** mật khẩu hiện tại → bấm Đổi mật khẩu.
  2. Nhập mật khẩu mới **giống hệt** mật khẩu hiện tại → bấm Đổi mật khẩu.
  3. Nhập đúng mật khẩu hiện tại và mật khẩu mới (`newpass123`) → lưu → Đăng xuất → đăng nhập lại bằng mật khẩu mới.
- **Kết quả mong đợi:**
  - Bước 1 & 2 bị chặn **`400 Bad Request`** với thông báo lỗi cụ thể; bước 1 ghi nhận `PASSWORD_CHANGE` (`FAILED`) trong `security_audit_logs`.
  - Bước 3 trả `{ updated: true }`, đăng nhập thành công bằng mật khẩu mới, `security_audit_logs` ghi `PASSWORD_CHANGE` (`SUCCESS`).

#### TC-09.3 — Trung tâm Thông báo khách hàng (`/tai-khoan/thong-bao`)
- **Thao tác:**
  1. Vào `/tai-khoan/thong-bao` sau khi đã phát sinh đơn/thanh toán/check-in/hủy đơn.
  2. Bấm vào 1 thông báo chưa đọc → kiểm tra `PATCH /api/notifications/{id}/read`.
  3. Bấm nút **Đánh dấu tất cả đã đọc** (`PATCH /api/notifications/read-all`).
- **Kết quả mong đợi:**
  - Danh sách hiển thị đúng thông báo theo thứ tự mới nhất, badge số chưa đọc giảm ngay sau khi đọc 1 mục và về `0` sau khi đọc tất cả (`is_read = true` trong bảng `notifications`).

---

### NHÓM 10: ADMIN PORTAL & PHÂN TÍCH BI (`/admin`, `ROLE_ADMIN`)

#### TC-10.1 — Dashboard Phân tích Kinh doanh & Vận hành BI (`/admin`)
- **Thao tác:**
  1. Đăng nhập `admin@petcare.vn` / `password123` → vào `/admin`.
  2. Thay đổi bộ lọc thời gian (`30d` / `90d` / `180d` / `all`), chọn lọc theo **Chi nhánh** hoặc **Kênh UTM**, click trực tiếp vào 1 cột tháng hoặc ô heatmap.
  3. Bấm **Xuất CSV**.
- **Kết quả mong đợi:**
  - Gọi `GET /api/admin/analytics/overview` trả `200 OK` với dữ liệu thật từ Neon DB: 4 thẻ KPI, Action Checklist, biểu đồ Xu hướng tháng, UTM Attribution, Heatmap công suất khung giờ, Cross-sell vs Single, CLV khách hàng, Top 5 Sản phẩm/Dịch vụ, và Giám sát An toàn vận hành.
  - Xuất file `.csv` tiếng Việt mở bình thường trên Excel.

#### TC-10.2 — Quản trị Đơn hàng & Lịch hẹn (`/admin/orders`)
- **Thao tác:**
  1. Vào `/admin/orders`, lọc theo trạng thái (`PROCESSING` / `PAID`), phương thức thanh toán (`VNPAY` / `PAY_AT_STORE`), hoặc chi nhánh.
  2. Đổi trạng thái 1 đơn `PROCESSING` sang `COMPLETED` hoặc `CANCELLED` (`PATCH /api/admin/orders/{id}/status`), hoặc đổi trạng thái lịch hẹn (`PATCH /api/admin/bookings/{id}/status`).
- **Kết quả mong đợi:**
  - Cập nhật thành công ngay, khi Admin chuyển đơn sang `CANCELLED` phải tự hoàn trả slot/tồn kho/voucher; đồng thời đẩy thông báo mới tới `/tai-khoan/thong-bao` của chủ đơn.

#### TC-10.3 — Quản trị Sản phẩm, Dịch vụ & Voucher (`/admin/products`, `/admin/services`, `/admin/vouchers`)
- **Thao tác:**
  1. Tại `/admin/products`: Tạo mới 1 sản phẩm → tăng tồn kho (`+5`), bật Flash Sale (`PATCH /api/admin/products/{id}`) → chỉnh sửa tên → Xóa sản phẩm thử nghiệm vừa tạo.
  2. Tại `/admin/services`: Tạo dịch vụ mới chỉ gán cho **2 chi nhánh**, kiểm tra trên `/dat-lich` xem chi nhánh còn lại có bị ẩn dịch vụ này đúng như `branch_services` không → Xóa dịch vụ thử nghiệm.
  3. Tại `/admin/vouchers`: Tạo mã voucher mới (ví dụ `DEMO20K`), bật/tắt `active`, kiểm tra bên `/gio-hang` áp dụng đúng → Xóa voucher chưa phát sinh đơn; thử xóa voucher `COMBO50K` đã từng có đơn dùng.
- **Kết quả mong đợi:**
  - Mọi thao tác Tạo / Sửa / Bật tắt / Xóa đồng bộ tức thì với trang khách hàng và Neon DB.
  - Xóa sản phẩm/dịch vụ/voucher **đã từng phát sinh giao dịch** bị chặn an toàn **`409 Conflict`**.

---

## PHẦN 3: BỘ TRUY VẤN SQL KIỂM TRA NHANH TRÊN NEON SQL EDITOR

Dán các câu lệnh sau vào mục **SQL Editor** trên Neon Dashboard để kiểm chứng dữ liệu thực tế sau mỗi bước test:

```sql
-- 1. Kiểm tra đủ 19 bảng và số dòng dữ liệu seed
SELECT table_name
FROM information_schema.tables
WHERE table_schema = 'public'
ORDER BY table_name;

-- 2. Kiểm tra đơn hàng, phương thức thanh toán, trạng thái, hạn giữ chỗ 5p, giảm giá, hoa hồng và chữ ký hóa đơn
SELECT order_code, order_type, delivery_method, payment_method, status, subtotal,
       cross_sell_discount, voucher_discount, shipping_fee, total_amount, ref_code,
       commission_amount, cancel_reason, expires_at, abandoned_email_sent_at,
       LEFT(invoice_signature, 16) AS inv_sig_preview, created_at
FROM orders
ORDER BY created_at DESC
LIMIT 10;

-- 3. Kiểm tra lịch hẹn & QR check-in
SELECT b.booking_date, b.start_time, b.pet_name_snapshot, b.status,
       b.qr_token, b.checked_in_at, s.booked_count, s.max_capacity
FROM bookings b
JOIN branch_time_slots s ON s.id = b.slot_id
ORDER BY b.booking_date DESC, b.start_time DESC
LIMIT 10;

-- 4. Kiểm tra giao dịch VNPay
SELECT txn_ref, amount, status, vnp_response_code, checksum_verified, paid_at
FROM payment_transactions
ORDER BY created_at DESC
LIMIT 10;

-- 5. Kiểm tra tồn kho & Flash Sale sản phẩm (prod_04) + lượt dùng Voucher
SELECT code, stock_qty, is_flash_sale, flash_sale_sold, flash_sale_limit, version
FROM products WHERE code IN ('prod_04', 'prod_07');

SELECT code, used_count, usage_limit FROM vouchers;

-- 6. Kiểm tra nhật ký bảo mật bất thường (Brute-force, RBAC, Affiliate Burst, VNPay Checksum)
SELECT action, ip_address, status, is_anomalous, details, created_at
FROM security_audit_logs
ORDER BY created_at DESC
LIMIT 15;

-- 7. Kiểm tra Tracking Events & Anti-Fraud
SELECT event_name, page_path, utm_source, ref_code, is_suspicious, ip_address, occurred_at
FROM tracking_events
ORDER BY occurred_at DESC
LIMIT 20;

-- 8. Kiểm tra lịch nhắc chăm sóc định kỳ (Care Reminders)
SELECT reminder_type, due_date, status, sent_at
FROM care_reminders
ORDER BY due_date ASC;

-- 9. Kiểm tra thông báo khách hàng (Notifications) & cấu hình Profile V3
SELECT category, tone, title, order_code, is_read, created_at
FROM notifications
ORDER BY created_at DESC
LIMIT 15;

SELECT email, default_address, notify_vaccine_email, notify_promo_email
FROM users;

-- [TIỆN ÍCH TEST NHANH TC-04.3] Lùi hạn đơn PENDING_PAYMENT về 6 phút trước để Cron tự hủy sau 30 giây:
-- UPDATE orders
-- SET expires_at = NOW() - INTERVAL '6 minutes',
--     created_at = NOW() - INTERVAL '6 minutes'
-- WHERE order_code = 'THAY_MA_DON_VAO_DAY' AND status = 'PENDING_PAYMENT';
```

---

## PHẦN 4: BẢNG NGHIỆM THU ĐÁP ỨNG YÊU CẦU ĐỒ ÁN TMĐT

| # | Yêu cầu đồ án cuối môn | Trạng thái | Kịch bản kiểm chứng |
| :---: | --- | :---: | --- |
| 1 | Kiến trúc TMĐT O2O (Đặt lịch dịch vụ + Bán sản phẩm vật lý + Cross-sell 10%) | [ ] | TC-02.1, TC-03.2 |
| 2 | Định vị chi nhánh gần nhất (Haversine) + Lịch rảnh thời gian thực (Slots) | [ ] | TC-02.2 |
| 3 | Bắt buộc đăng nhập JWT + Phân quyền RBAC (`CUSTOMER` / `STAFF` / `ADMIN`) | [ ] | TC-01.1, TC-01.2, TC-01.4 |
| 4 | Giữ chỗ nguyên tử tức thì + Chống overselling đa luồng (Optimistic/Atomic Lock) | [ ] | TC-03.2, TC-05.1 |
| 5 | Tự động hủy đơn chưa thanh toán sau 5 phút & Hoàn trả slot/tồn kho/voucher | [ ] | TC-04.3 |
| 6 | Thanh toán VNPay Sandbox ký HMAC-SHA512 (Return + IPN Idempotent + Xung đột trễ) & Thanh toán tại quầy/COD (`PAY_AT_STORE`) | [ ] | TC-04.1, TC-04.2, TC-04.4, TC-04.5 |
| 7 | Check-in QR ký số tại chi nhánh, Khách tự hủy đơn & Hóa đơn điện tử PDF ký số (`?sig=`) tiếng Việt | [ ] | TC-04.6, TC-06.1, TC-06.2 |
| 8 | Email Automation (Xác nhận kèm QR, Nhắc bỏ giỏ, Nhắc lịch tiêm/Spa định kỳ) & In-App Notifications | [ ] | TC-04.1, TC-04.3, TC-09.3 |
| 9 | First-party Event Tracking (UTM, phễu mua hàng) & Affiliate 5% chống gian lận | [ ] | TC-08.1, TC-08.2, TC-08.3 |
| 10 | Bảo mật & Audit Log (BCrypt, Brute-force, RBAC violation, Đổi mật khẩu, Checksum/QR tampering) | [ ] | TC-01.3, TC-01.4, TC-04.4, TC-06.1, TC-08.3, TC-09.2 |
| 11 | Account Portal Khách hàng (Hồ sơ, Địa chỉ mặc định, CRUD Thú cưng `petType`/`breed`, Lịch hẹn & Thông báo) | [ ] | TC-07.1, TC-09.1, TC-09.2, TC-09.3 |
| 12 | Admin Portal & BI Dashboard (Phân tích doanh thu/CLV/Heatmap/Safety, Quản trị Đơn, Kho, Dịch vụ & Voucher) | [ ] | TC-10.1, TC-10.2, TC-10.3 |



mvn spring-boot:run
NCB
9704198526191432198
NGUYEN VAN A
07/15