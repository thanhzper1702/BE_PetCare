# 🐾 PetCare O2O — Master Backend Engineering Roadmap (`BE_PetCare`)

Tài liệu này là bản đặc tả kỹ thuật và lộ trình triển khai hoàn chỉnh cho phân hệ **SV1 (Backend, Services & Security)** của đồ án cuối môn Thương mại Điện tử (**Nhóm C — Đề tài 1: Nền tảng TMĐT Đặt lịch chăm sóc thú cưng & Bán phụ kiện O2O Pet Care**).

Tài liệu được đồng bộ hoàn toàn từ 4 nguồn:
1. Đề cương đồ án trong [`DANH SÁCH ĐỀ TÀI CUỐI MÔN TMĐT.pdf`](../DANH%20SA%CC%81CH%20%C4%90E%CC%82%CC%80%20TA%CC%80I%20CUO%CC%82%CC%81I%20MO%CC%82N%20TM%C4%90T.pdf).
2. Hợp đồng tích hợp Frontend tại [`FE_PetCare/docs/TEAM_CONTRACTS.md`](../FE_PetCare/docs/TEAM_CONTRACTS.md) và [`apiEndpoints.ts`](../FE_PetCare/src/common/constants/apiEndpoints.ts).
3. Class Diagram hệ thống (16 Entities, 27 Relationships).
4. Các quy tắc nghiệp vụ đã chốt:
   - **Bắt buộc đăng nhập** (khách vãng lai không được Booking và không được Checkout).
   - **Đồng bộ đầy đủ mọi trường còn thiếu** giữa Class Diagram và Frontend DTOs.
   - **Giữ chỗ (`BranchTimeSlot` + `Product` + `Voucher`) ngay lúc tạo đơn `PENDING_PAYMENT`** và **Cron Job tự hủy + hoàn chỗ sau 5 phút** nếu chưa thanh toán.
   - Tech Stack: **Spring Boot 3 (Java 17/21, Maven) + PostgreSQL (Neon) + Flyway + Spring Mail + VNPay Sandbox**.

---

## Mục lục

- [1. Kiến trúc Hệ thống & Quyết định Nghiệp vụ](#1-kiến-trúc-hệ-thống--quyết-định-nghiệp-vụ)
- [2. Tech Stack, Maven Dependencies & Cấu trúc Thư mục](#2-tech-stack-maven-dependencies--cấu-trúc-thư-mục)
- [3. Thiết kế Cơ sở Dữ liệu PostgreSQL & Flyway Schema](#3-thiết-kế-cơ-sở-dữ-liệu-postgresql--flyway-schema)
- [4. Chi tiết Nghiệp vụ Cốt lõi & Cơ chế Bảo mật](#4-chi-tiết-nghiệp-vụ-cốt-lõi--cơ-chế-bảo-mật)
  - [4.1. Auth, JWT, RBAC & SecurityAuditLog](#41-auth-jwt-rbac--securityauditlog)
  - [4.2. Catalog, Chi nhánh, Định vị Haversine & Time-slots](#42-catalog-chi-nhánh-định-vị-haversine--time-slots)
  - [4.3. Unified Checkout, Giá Cross-sell & Cơ chế Giữ chỗ 5 phút](#43-unified-checkout-giá-cross-sell--cơ-chế-giữ-chỗ-5-phút)
  - [4.4. Tích hợp VNPay Sandbox (ReturnUrl & IPN Idempotent)](#44-tích-hợp-vnpay-sandbox-returnurl--ipn-idempotent)
  - [4.5. Mã QR Check-in Chống giả mạo & Hóa đơn PDF Ký số](#45-mã-qr-check-in-chống-giả-mạo--hóa-đơn-pdf-ký-số)
  - [4.6. Event Tracking Batch, Affiliate & Chống Click ảo](#46-event-tracking-batch-affiliate--chống-click-ảo)
  - [4.7. Spring Mail Automation & Cron Jobs](#47-spring-mail-automation--cron-jobs)
  - [4.8. Hỗ trợ Pipeline & Seed Data 3–6 Tháng cho SV3](#48-hỗ-trợ-pipeline--seed-data-36-tháng-cho-sv3)
- [5. Đặc tả Đầy đủ REST API Endpoints](#5-đặc-tả-đầy-đủ-rest-api-endpoints)
- [6. Lộ trình Triển khai Chi tiết Theo Từng Phase](#6-lộ-trình-triển-khai-chi-tiết-theo-từng-phase)
- [7. Danh sách Việc cần Đồng bộ lại bên `FE_PetCare`](#7-danh-sách-việc-cần-đồng-bộ-lại-bên-fe_petcare)
- [8. Cấu hình Môi trường, Testing & Triển khai Production](#8-cấu-hình-môi-trường-testing--triển-khai-production)

---

## 1. Kiến trúc Hệ thống & Quyết định Nghiệp vụ

### 1.1. Sơ đồ Tổng quan Hệ thống

```mermaid
flowchart TB
    FE["SV2: FE_PetCare (Vercel)\nReact 18 + Vite + TS"] -->|"HTTPS + JWT Bearer"| API["SV1: BE_PetCare (Render/Railway)\nSpring Boot 3 + Spring Security"]
    VNP["VNPay Sandbox Gateway"] -->|"IPN Server-to-Server\n(Verify HMAC-SHA512)"| API
    API -->|"Redirect URL + Return Verify"| FE
    API -->|"JDBC + Flyway + @Version"| DB[("Neon PostgreSQL\nTransactional + Tracking DB")]
    API -->|"SMTP (TLS 587)"| MAIL["Gmail SMTP\n3 Email Templates"]
    CRON["Spring @Scheduled Jobs\n- Cancel expired holds (5m)\n- Abandoned cart reminder\n- Vaccine/Spa CareReminder"] --> DB
    CRON --> MAIL
    DB -->|"SQL / ETL Read-Only"| SV3["SV3: Interactive BI Dashboard\nHeatmaps, Cross-sell, CLV, Anti-Fraud"]
```

### 1.2. Luồng Giữ chỗ 5 phút, Thanh toán VNPay & Tự hủy Chống Race Condition

```mermaid
sequenceDiagram
    actor User as Khách hàng (Đã đăng nhập)
    participant API as BE_PetCare (CheckoutService)
    participant DB as Neon PostgreSQL
    participant VNP as VNPay Sandbox
    participant Cron as OrderExpirationJob (30s)

    User->>API: POST /api/orders/checkout (JWT + Payload)
    API->>DB: BEGIN TRANSACTION
    API->>DB: Kiểm tra User, Voucher, tính lại giá (Cross-sell -10%, Ship)
    API->>DB: Atomic reserve BranchTimeSlot (booked_count + 1, @Version)
    API->>DB: Atomic deduct Product stock_qty (+ flash_sale_sold, @Version)
    API->>DB: Atomic increment Voucher used_count (nếu có)
    API->>DB: INSERT Order(PENDING_PAYMENT, expires_at = now + 5m), Booking, OrderItem, PaymentTransaction
    API->>DB: COMMIT
    API-->>User: { orderId, orderCode, totalAmount, vnpayPaymentUrl }

    User->>VNP: Thanh toán trên cổng VNPay
    alt Thanh toán thành công trong <= 5 phút
        VNP->>API: GET /api/payments/vnpay/ipn (vnp_ResponseCode=00)
        API->>DB: Verify HMAC-SHA512 & Amount
        API->>DB: Atomic UPDATE Order SET status='PAID' WHERE id=? AND status='PENDING_PAYMENT'
        API->>DB: UPDATE Booking -> 'CONFIRMED', sinh invoiceSignature, tạo CareReminder
        API-->>User: Gửi Email xác nhận + QR + Link PDF (@Async)
    else Hủy thanh toán hoặc lỗi (vnp_ResponseCode != 00)
        VNP->>API: IPN / Return với mã lỗi
        API->>DB: Atomic UPDATE Order -> 'FAILED' & Hoàn trả ngay Slot, Stock, Voucher
    else Quá 5 phút chưa thanh toán (User đóng tab)
        Cron->>DB: Tìm Order status='PENDING_PAYMENT' AND expires_at <= NOW()
        Cron->>DB: Atomic UPDATE Order SET status='CANCELLED' WHERE id=? AND status='PENDING_PAYMENT'
        Cron->>DB: Hoàn trả Slot (booked_count - 1), Stock (+qty), Voucher (used_count - 1)
    end
```

### 1.3. Bộ Quy tắc Nghiệp vụ Đã chốt

1. **Bắt buộc xác thực người dùng:**
   - Mọi thao tác **đặt lịch, lưu thú cưng, checkout, xem đơn hàng, tải hóa đơn PDF, xem Affiliate, viết Review** đều yêu cầu JWT hợp lệ (`401 Unauthorized` nếu không có token).
   - Khách vãng lai chỉ được xem công khai: Trang chủ, Danh mục Sản phẩm/Dịch vụ/Combo, Chi nhánh, Xem khung giờ trống (`GET /branches/{id}/slots`), Landing page chiến dịch và gửi Tracking Event ẩn danh.
2. **Quy tắc tính tiền Server-side (không tin giá từ Client):**
   - `productSubtotal = SUM(product.price * qty)` *(hoặc áp giá `ComboPackage` nếu đi kèm đủ cặp dịch vụ + sản phẩm của combo — xem chi tiết mục 4.3)*.
   - `bookingSubtotal = SUM(service.price)`.
   - `isCrossSellOrder = (productItems.size > 0 && bookingItems.size > 0)`.
   - `crossSellDiscount = isCrossSellOrder ? round(productSubtotal * 0.10) : 0`.
   - `shippingFee = (!hasProduct || deliveryMethod == PICKUP_AT_BRANCH || productSubtotal >= 499_000) ? 0 : 25_000`.
   - `voucherDiscount`: kiểm tra `subtotal >= minOrderValue`; tính theo `FLAT` hoặc `PERCENT` (chặn trần `maxDiscount`), giới hạn `voucherDiscount <= max(0, subtotal - crossSellDiscount)`.
   - `finalTotal = max(0, subtotal - crossSellDiscount - voucherDiscount + shippingFee)`.
3. **Quy tắc Affiliate & Chống tự mua:**
   - Tỷ lệ hoa hồng: **5%** (`0.05`) trên `finalTotal` (hoặc `subtotal - discount`) khi `refCode` hợp lệ thuộc một `User` khác (`referrer.id != buyer.id`).
   - Không ghi nhận hoa hồng nếu người mua tự dùng `referralCode` của chính mình hoặc dùng từ IP đáng ngờ hàng loạt.

---

## 2. Tech Stack, Maven Dependencies & Cấu trúc Thư mục

### 2.1. Tech Stack & Dependencies (`pom.xml`)

| Thành phần | Công nghệ / Artifact | Mục đích |
| :--- | :--- | :--- |
| **Runtime & Build** | Java 21 LTS (tương thích Java 17), Maven 3.9+, Spring Boot `3.4.x` | Nền tảng ứng dụng REST API |
| **Web & Validation** | `spring-boot-starter-web`, `spring-boot-starter-validation` | REST Controllers, Bean Validation (`@Valid`, `@NotBlank`, ...) |
| **Persistence & DB** | `spring-boot-starter-data-jpa`, `org.postgresql:postgresql` | ORM Hibernate + kết nối Neon PostgreSQL |
| **Migration** | `org.flywaydb:flyway-core`, `org.flywaydb:flyway-database-postgresql` | Quản lý version DDL & Seed data chuẩn |
| **Security & JWT** | `spring-boot-starter-security`, `io.jsonwebtoken:jjwt-api/impl/jackson` (`0.12.6`) | JWT stateless authentication, BCrypt, RBAC |
| **Mail & Template** | `spring-boot-starter-mail`, `spring-boot-starter-thymeleaf` | Gửi email HTML qua Gmail SMTP |
| **QR Code** | `com.google.zxing:core` + `com.google.zxing:javase` (`3.5.3`) | Sinh ảnh QR PNG cho email `{{qrCodeImageUrl}}` |
| **PDF Hóa đơn** | `com.github.librepdf:openpdf` (`2.0.x`) | Xuất hóa đơn PDF có chữ ký số xác thực |
| **API Docs** | `org.springdoc:springdoc-openapi-starter-webmvc-ui` (`2.7.x`) | Swagger UI tại `/swagger-ui.html` |
| **Testing** | `spring-boot-starter-test`, `spring-security-test`, `org.testcontainers:postgresql` | Unit test & Integration test đồng thời |

### 2.2. Cấu trúc Thư mục Chuẩn (`d:\tmdt\BE_PetCare`)

```text
BE_PetCare/
├── Dockerfile
├── pom.xml
├── .env.example
├── ROADMAP.md
└── src/
    ├── main/
    │   ├── java/com/petcare/o2o/
    │   │   ├── PetCareApplication.java          # @EnableScheduling, @EnableAsync
    │   │   ├── config/
    │   │   │   ├── SecurityConfig.java            # CORS, Stateless JWT, RBAC rules
    │   │   │   ├── JwtProperties.java
    │   │   │   ├── VnpayProperties.java
    │   │   │   ├── AsyncConfig.java               # ThreadPool cho gửi Mail & Audit Log
    │   │   │   └── OpenApiConfig.java
    │   │   ├── common/
    │   │   │   ├── exception/                     # GlobalExceptionHandler, BusinessException, ApiErrorResponse
    │   │   │   ├── security/                      # JwtTokenProvider, JwtAuthFilter, UserPrincipal
    │   │   │   ├── util/                          # HmacSigner (VNPay SHA512 & QR/Invoice SHA256), HaversineUtil, IpUtils
    │   │   │   └── dto/                           # PaginatedResponse<T>
    │   │   ├── module/
    │   │   │   ├── auth/                          # AuthController, AuthService, User, SecurityAuditLog
    │   │   │   ├── catalog/                       # CatalogController, Product, PetService, ComboPackage
    │   │   │   ├── branch/                        # BranchController, Branch, BranchTimeSlot, SlotGeneratorService
    │   │   │   ├── pet/                           # PetController, Pet, CareReminder
    │   │   │   ├── order/                         # OrderController, VoucherController, CheckoutService, OrderExpirationJob, InvoicePdfService
    │   │   │   ├── booking/                       # BookingCheckinController, Booking, QrTokenService
    │   │   │   ├── payment/                       # VnpayController, VnpayService, PaymentTransaction
    │   │   │   ├── affiliate/                     # AffiliateController, AffiliateService
    │   │   │   ├── tracking/                      # TrackingController, TrackingService, TrackingEvent
    │   │   │   ├── review/                        # ReviewController, ReviewService, Review
    │   │   │   └── notification/                  # EmailService, ReminderCronJob, AbandonedOrderCronJob
    │   └── resources/
    │       ├── application.yml
    │       ├── application-dev.yml
    │       ├── application-prod.yml
    │       ├── templates/email/                   # 3 file HTML lấy từ FE_PetCare/src/email-templates/
    │       │   ├── booking-order-confirmed.html
    │       │   ├── abandoned-cart-reminder.html
    │       │   └── vaccine-spa-reminder.html
    │       └── db/migration/
    │           ├── V1__init_schema.sql
    │           ├── V2__seed_catalog_branches_vouchers.sql
    │           └── V3__seed_analytics_history.sql # Optional cho SV3 demo 3-6 tháng
    └── test/
        └── java/com/petcare/o2o/                  # Unit & Concurrency Integration tests
```

---

## 3. Thiết kế Cơ sở Dữ liệu PostgreSQL & Flyway Schema

Bảng dưới đây đồng bộ **100% các Entity từ Class Diagram** cùng **tất cả các trường còn thiếu** mà Frontend (`FE_PetCare`) và `TEAM_CONTRACTS.md` yêu cầu.

### 3.1. Bảng ánh xạ Đồng bộ Trường Còn thiếu (Class Diagram ↔ FE Contract)

| Bảng | Thuộc tính trên Class Diagram | Trường bổ sung để đồng bộ FE & Nghiệp vụ |
| :--- | :--- | :--- |
| `users` | `id`, `full_name`, `email`, `password_hash`, `role`, `referral_code` | `phone`, `created_at` |
| `branches` | `id`, `slug`, `name`, `address`, `lat`, `lng` | `code` (ví dụ `br_q1` hoặc dùng string/UUID map), `district`, `city`, `phone`, `open_hours`, `image_url`, `rating_avg`, `review_count` |
| `branch_services` | *(bảng nối từ quan hệ `offers` N-N)* | `branch_id`, `service_id` (PK kép) |
| `branch_time_slots` | `id`, `slot_date`, `start_time`, `end_time`, `max_capacity`, `booked_count`, `version` | `branch_id` (FK), UNIQUE `(branch_id, slot_date, start_time)` |
| `products` | `id`, `slug`, `name`, `category`, `price`, `stock_qty`, `is_flash_sale`, `version` | `sku`, `brand`, `short_description`, `description`, `pet_type`, `original_price`, `image_url`, `rating_avg`, `review_count`, `flash_sale_sold`, `flash_sale_limit` |
| `pet_services` | `id`, `slug`, `name`, `category`, `duration_minutes`, `price`, `reminder_cycle_days` | `short_description`, `description`, `pet_type`, `original_price`, `image_url`, `rating_avg`, `review_count`, bảng/cột `recommended_product_ids` |
| `combo_packages` | `id`, `slug`, `name`, `combo_price` | `tagline`, `service_id` (FK), `product_id` (FK), `original_total`, `badge_text`, `image_url` |
| `vouchers` | `id`, `code`, `discount_value`, `min_order_value`, `usage_limit`, `used_count` | `discount_type` (`FLAT`/`PERCENT`), `max_discount`, `description`, `active`, `expires_at` |
| `orders` | `id`, `order_code`, `order_type`, `delivery_method`, `status`, `discount_amount`, `total_amount`, `utm_source`, `utm_campaign`, `ref_code`, `commission_amount`, `invoice_signature`, `created_at` | `user_id` (FK **NOT NULL**), `voucher_id` (FK nullable), `voucher_code`, `customer_name`, `customer_email`, `customer_phone`, `shipping_address`, `subtotal`, `cross_sell_discount`, `voucher_discount`, `shipping_fee`, `utm_medium`, `session_id`, `expires_at` (**+5 phút**), `abandoned_email_sent_at`, `cancel_reason` |
| `order_items` | `id`, `product_name_snapshot`, `unit_price_snapshot`, `quantity`, `is_cross_sell` | `order_id` (FK), `product_id` (FK), `combo_id` (FK nullable) |
| `bookings` | `id`, `service_price_snapshot`, `status`, `qr_token`, `qr_signature`, `checked_in_at` | `order_id` (FK), `branch_id` (FK), `slot_id` (FK), `service_id` (FK), `pet_id` (FK), `booking_date`, `start_time`, `end_time`, `pet_name_snapshot`, `notes`, `checked_in_by_staff_id` (FK nullable) |
| `pets` | `id`, `name`, `species`, `weight_kg`, `last_vaccine_date` | `user_id` (FK **NOT NULL**), `notes`, `created_at` |
| `care_reminders` | `id`, `reminder_type`, `due_date`, `status`, `sent_at` | `user_id` (FK **NOT NULL**), `booking_id` (FK), `pet_id` (FK), `recommended_service_id` (FK) |
| `payment_transactions` | `id`, `txn_ref`, `amount`, `status`, `vnp_response_code`, `checksum_verified`, `created_at` | `order_id` (FK), `vnp_transaction_no`, `raw_callback_query`, `paid_at` |
| `tracking_events` | `id`, `event_name`, `session_id`, `entity_type`, `entity_id`, `utm_source`, `utm_campaign`, `ref_code`, `device_type`, `is_suspicious`, `occurred_at` | `event_id` (client UUID chống trùng), `user_id` (FK nullable), `page_path`, `order_id`, `value`, `utm_medium`, `metadata` (`JSONB`), `ip_address`, `user_agent` |
| `security_audit_logs` | `id`, `action`, `ip_address`, `status`, `is_anomalous`, `created_at` | `user_id` (FK nullable), `user_agent`, `details` |
| `reviews` | `id`, `target_type`, `rating`, `comment`, `verified_purchase`, `created_at` | `user_id` (FK), `order_id` (FK nullable), `product_id` (FK nullable), `service_id` (FK nullable) |

### 3.2. Lưu ý Quan trọng về Kiểu ID (`UUID` vs String ID của FE Mock)
- Ở `FE_PetCare/src/mocks/`, các ID mẫu đang là chuỗi ngắn như `br_q1`, `srv_spa_basic`, `prod_01`, `combo_spa_poodle`.
- Để tương thích mượt mà với `UUID` trên Class Diagram và **bảo toàn toàn bộ query URL của FE** (như `/dat-lich?branchId=br_q1&serviceId=srv_spa_basic`):
  - **Phương án khuyến nghị:** Dùng `UUID` làm Primary Key (`id`), đồng thời thêm cột `code` (ví dụ `br_q1`, `srv_spa_basic`, `prod_01`) hoặc nhận cả `UUID` lẫn `slug`/`code` khi tra cứu (`findByIdOrSlugOrCode`) — **hoặc** dùng `UUID` chuẩn toàn bộ từ Backend và trả về UUID trong API `GET /branches`, `GET /services`, `GET /products` (FE đọc `b.id` từ API nên sẽ tự khớp ngay khi `VITE_USE_MOCK=false`, chỉ cần cập nhật fallback mặc định trong `useBookingFlow.ts` là `branches[0]?.id` và `services[0]?.id`!).

### 3.3. Index Khuyến nghị (`V1__init_schema.sql`)
- `idx_products_filter`: `(category, pet_type, price)` và index tìm kiếm trên `slug`, `sku`.
- `idx_slots_lookup`: `UNIQUE (branch_id, slot_date, start_time)`.
- `idx_orders_user_created`: `(user_id, created_at DESC)`.
- `idx_orders_pending_expire`: `(status, expires_at)` — tăng tốc Cron Job 5 phút.
- `idx_orders_ref_code`: `(ref_code, status)`.
- `idx_bookings_qr_token`: `UNIQUE (qr_token)`.
- `idx_tracking_anti_fraud`: `(ip_address, event_name, occurred_at DESC)` và `(ref_code, is_suspicious, occurred_at)`.
- `idx_reminders_due`: `(status, due_date)`.

---

## 4. Chi tiết Nghiệp vụ Cốt lõi & Cơ chế Bảo mật

### 4.1. Auth, JWT, RBAC & `SecurityAuditLog`
- **Mật khẩu:** Hash bằng `BCryptPasswordEncoder(strength = 10)`.
- **JWT Token:**
  - Ký bằng `HMAC-SHA256` (`JWT_SECRET` >= 256-bit).
  - Claims: `sub` (`userId`), `email`, `role` (`CUSTOMER` / `STAFF` / `ADMIN`), `referralCode`, `iat`, `exp` (ví dụ 24h).
- **Quy tắc bắt buộc đăng nhập:**
  - Nếu chưa có JWT hoặc JWT hết hạn mà gọi `/api/orders/checkout`, `/api/orders/me`, `/api/pets/**`, `/api/affiliate/summary` -> trả HTTP `401 Unauthorized` kèm `{ "message": "Vui lòng đăng nhập để tiếp tục." }`.
  - Nếu role không đủ (`CUSTOMER` gọi `/api/bookings/check-in` hoặc `/api/admin/**`) -> trả HTTP `403 Forbidden` và ghi `SecurityAuditLog(action="ACCESS_DENIED", isAnomalous=true)`.
- **Phát hiện bất thường (`SecurityAuditLog`):**
  - Ghi log ở các hành động: `LOGIN_SUCCESS`, `LOGIN_FAILED`, `REGISTER`, `CHECKIN_SUCCESS`, `CHECKIN_INVALID_QR`, `VNPAY_INVALID_CHECKSUM`, `RATE_LIMIT_EXCEEDED`.
  - Đánh dấu `isAnomalous = true` nếu: một IP có `>= 5` lần `LOGIN_FAILED` trong 5 phút, hoặc `VNPAY_INVALID_CHECKSUM`, hoặc quét `CHECKIN_INVALID_QR` lặp lại `>= 3` lần liên tiếp.

### 4.2. Catalog, Chi nhánh, Định vị Haversine & Time-slots
- **Sản phẩm & Dịch vụ:**
  - Hỗ trợ `GET /api/products` với dynamic query (`Specification<Product>` trong Spring Data JPA): lọc `search`, `category`, `petType` (`DOG` khớp `DOG` + `ALL`; `CAT` khớp `CAT` + `ALL`), `minPrice`, `maxPrice`, sắp xếp và phân trang chuẩn `PaginatedResult<Product>`.
- **Định vị Chi nhánh:**
  - Implement hàm `Branch.distanceToKm(Double lat, Double lng)` bằng công thức **Haversine** (`R = 6371 km`). Nếu client truyền `?lat=&lng=` ở `GET /api/branches`, server có thể trả sẵn danh sách đã sort gần nhất.
- **Quản lý Khung giờ Thực tế (`BranchTimeSlot`):**
  - Mỗi ngày mỗi chi nhánh có 9 khung giờ mặc định (`08:30-09:30` đến `19:00-20:00`, `maxCapacity = 4`).
  - Dùng `SlotGeneratorService`: khi query `GET /api/branches/{id}/slots?serviceId=&date=YYYY-MM-DD`, kiểm tra chi nhánh có cung cấp `serviceId` (qua `branch_services`), nếu ngày đó (`>= today` và trong vòng 30 ngày tới) chưa có slot trong DB thì tự động khởi tạo 9 slot mặc định (tránh tạo rác vô hạn cho quá khứ/tương lai xa).
  - *Lưu ý:* Không trả về các slot đã quá giờ hiện tại nếu `date == today` (hoặc đánh dấu `available = false`).

### 4.3. Unified Checkout, Giá Cross-sell & Cơ chế Giữ chỗ 5 phút

Đây là module trọng tâm nhất của Backend. Quy trình xử lý trong `CheckoutService.checkout(UserPrincipal user, CheckoutRequest req)` bắt buộc chạy trong `@Transactional(isolation = Isolation.READ_COMMITTED)`:

1. **Validate đầu vào & Kiểm tra quyền:**
   - Lấy `User` từ DB qua `user.getId()` (đảm bảo user tồn tại, không bị khóa).
   - Yêu cầu ít nhất 1 `productItem` hoặc 1 `bookingItem`.
   - Nếu `deliveryMethod == HOME_DELIVERY` và có `productItems`, bắt buộc `shippingAddress` không rỗng.
2. **Xử lý Thú cưng (`Pet`) cho từng `bookingItem`:**
   - Trong payload hiện tại của FE (`PetBookingInfo`), khách gửi `petName`, `petType` (`DOG`/`CAT`), `weightKg`, `notes`, `lastVaccineDate` (tùy chọn bổ sung thêm `petId` nếu chọn từ danh sách Pet đã lưu).
   - Nếu có `petId` thuộc `user.id` -> lấy `Pet` và cập nhật cân nặng/ngày tiêm mới nhất nếu thay đổi.
   - Nếu chưa có `petId` -> tìm `Pet` theo `(user.id, lower(petName), species)` hoặc **tự động tạo mới bản ghi `Pet`** gắn `user_id = buyer.id`! Nhờ vậy vừa tương thích payload FE hiện tại, vừa chuẩn hóa được bảng `pets` & `care_reminders` theo đúng Class Diagram.
3. **Giữ chỗ Ngay lập tức (Atomic Hold):**
   - **Với từng `bookingItem`:**
     - Kiểm tra `branch_services` xem chi nhánh có hỗ trợ dịch vụ này không.
     - Kiểm tra khung giờ chưa quá thời điểm hiện tại.
     - Thực hiện giữ chỗ nguyên tử (atomic) trên `branch_time_slots`:
       ```sql
       UPDATE branch_time_slots
       SET booked_count = booked_count + 1, version = version + 1
       WHERE id = :slotId AND booked_count < max_capacity AND version = :expectedVersion
       ```
       *(hoặc JPA `@Version` kết hợp retry 1-2 lần nếu xung đột version; nếu `booked_count >= max_capacity` ném `409 Conflict`: "Khung giờ này vừa hết chỗ, vui lòng chọn khung giờ khác.")*
   - **Với từng `productItem`:**
     - Thực hiện trừ tồn kho nguyên tử (atomic) trên `products`:
       - Kiểm tra `stock_qty >= qty`.
       - Nếu `is_flash_sale = true` và có `flash_sale_limit`: kiểm tra `flash_sale_sold + qty <= flash_sale_limit`.
       - Cập nhật `stock_qty = stock_qty - qty` (và `flash_sale_sold = flash_sale_sold + qty`), dùng `@Version` chống bán âm kho. Nếu không đủ tồn kho ném `409 Conflict`.
4. **Tính tiền Server-side (`recalculateTotals()`):**
   - **Combo vs Giá lẻ:** Nếu `productItem` có `comboId`, kiểm tra `ComboPackage` tương ứng có dịch vụ khớp trong `bookingItems` và sản phẩm khớp `productId` thì áp dụng đúng giá ưu đãi của Combo (tránh gian lận truyền `comboId` giả).
   - **Cross-sell 10%:** Nếu đơn có đồng thời `productItems` và `bookingItems` (và không áp trùng giảm giá combo tùy chính sách — theo logic FE `discount.ts` hiện tại: áp giảm `10%` trên `productSubtotal`).
   - **Voucher:** Nếu có `voucherCode`:
     - Atomic update: `UPDATE vouchers SET used_count = used_count + 1 WHERE code = :code AND active = true AND (expires_at IS NULL OR expires_at > NOW()) AND (usage_limit IS NULL OR used_count < usage_limit)`.
     - Kiểm tra `subtotal >= minOrderValue`. Tính `voucherDiscount` và kẹp trần `<= subtotal - crossSellDiscount`.
   - **Phí ship:** `0₫` nếu `!hasProduct || deliveryMethod == PICKUP_AT_BRANCH || productSubtotal >= 499_000`; ngược lại `25_000₫`.
5. **Tạo `Order`, `Booking`, `OrderItem`, `PaymentTransaction` & Thiết lập Hết hạn 5 phút:**
   - `order.orderType`: `'BOOKING_ONLY'` | `'PRODUCT_ONLY'` | `'MIXED_CROSS_SELL'`.
   - `order.status = 'PENDING_PAYMENT'`.
   - `order.expiresAt = LocalDateTime.now().plusMinutes(5)`.
   - `order.refCode`: kiểm tra nếu `refCode` hợp lệ thuộc `referrer` (`referrer.id != buyer.id`), tính `commissionAmount = round(finalTotal * 0.05)`.
   - Với mỗi `Booking`: sinh `qrToken` định dạng `PETCARE-QR|{orderCode}|{branchCode}|{bookingDate}|{startTime}|{shortSig}` và lưu `qrSignature` (HMAC-SHA256 của payload booking). Đặt `booking.status = 'PENDING_PAYMENT'` (chỉ chuyển sang `'CONFIRMED'` khi thanh toán thành công).
   - Tạo `PaymentTransaction` với `txnRef = orderCode + "_" + System.currentTimeMillis() % 10000` (hoặc `orderCode` nếu mỗi đơn tối đa 1 txn đang chờ), `amount = finalTotal`, `status = 'PENDING'`.
   - Sinh URL thanh toán VNPay kèm `vnp_ExpireDate` cũng đặt đúng **+5 phút** (`yyyyMMddHHmmss` theo GMT+7) khớp thời gian giữ chỗ trong DB!
6. **Cơ chế Tự hủy sau 5 phút (`OrderExpirationJob`):**
   - Chạy `@Scheduled(fixedDelay = 30_000)` (mỗi 30 giây).
   - Truy vấn các `Order` có `status = 'PENDING_PAYMENT'` và `expires_at <= NOW()`.
   - Với mỗi đơn, gọi `orderCancellationService.expirePendingOrder(orderId)` trong transaction riêng (`REQUIRES_NEW`):
     - Thực hiện câu lệnh điều kiện:
       ```sql
       UPDATE orders SET status = 'CANCELLED', cancel_reason = 'EXPIRED_5M_UNPAID'
       WHERE id = :orderId AND status = 'PENDING_PAYMENT'
       ```
     - **Chỉ khi `updatedRows == 1`** (đảm bảo không bị hủy đè nếu VNPay IPN vừa kịp thanh toán ngay tích tắc đó!) mới thực hiện hoàn trả:
       - `branch_time_slots.booked_count = GREATEST(0, booked_count - 1)` cho mọi `Booking` thuộc đơn.
       - `products.stock_qty = stock_qty + item.quantity` (và giảm `flash_sale_sold` nếu là Flash Sale) cho mọi `OrderItem`.
       - `vouchers.used_count = GREATEST(0, used_count - 1)` nếu đơn có dùng voucher.
       - Cập nhật `bookings.status = 'CANCELLED'`, `payment_transactions.status = 'EXPIRED'`.

### 4.4. Tích hợp VNPay Sandbox (`ReturnUrl` & `IPN` Idempotent)
- **Tạo URL thanh toán (`VnpayService.createPaymentUrl`):**
  - Tham số chuẩn VNPay 2.1.0: `vnp_Version=2.1.0`, `vnp_Command=pay`, `vnp_TmnCode`, `vnp_Amount = totalAmount * 100`, `vnp_CurrCode=VND`, `vnp_TxnRef`, `vnp_OrderInfo`, `vnp_OrderType=other`, `vnp_Locale=vn`, `vnp_ReturnUrl`, `vnp_IpAddr`, `vnp_CreateDate` (GMT+7), `vnp_ExpireDate` (+5 phút, GMT+7).
  - Sort key alphabetically, URL-encode giá trị theo UTF-8/US-ASCII chuẩn VNPay, tính `vnp_SecureHash` bằng `HMAC-SHA512(VNPAY_HASH_SECRET, hashData)`.
- **Xử lý Callback (`IPN` & `Return`):**
  - **Verify Checksum (`PaymentTransaction.verifyChecksum()`):** tái tạo `hashData` (loại bỏ `vnp_SecureHash`, `vnp_SecureHashType`), so sánh constant-time (`MessageDigest.isEqual`). Sai chữ ký -> trả `RspCode: "97"` cho VNPay và ghi `SecurityAuditLog(isAnomalous = true)`.
  - **Idempotency & Lock:**
    - Nếu `Order` đã ở trạng thái `PAID` -> trả ngay `RspCode: "02"` ("Order already confirmed") cho VNPay, không xử lý lại.
    - Nếu `Order` đã chuyển sang `CANCELLED` (quá 5 phút) mà IPN báo `vnp_ResponseCode == "00"`: ghi `PaymentTransaction.status = 'LATE_PAID_CONFLICT'`, ghi `SecurityAuditLog(isAnomalous = true)` để Admin xử lý hoàn tiền hoặc cấp lại lịch thủ công — tuyệt đối không tự ý ghi âm sức chứa khung giờ!
    - Nếu `Order` còn `PENDING_PAYMENT` và `vnp_ResponseCode == "00"` và khớp `vnp_Amount`:
      - Chuyển `Order.status = 'PAID'`, `Booking.status = 'CONFIRMED'`, `PaymentTransaction.status = 'SUCCESS'`, `checksumVerified = true`.
      - Sinh `Order.invoiceSignature = HmacSHA256(orderId|orderCode|totalAmount|paidAt)`.
      - Sinh bản ghi `CareReminder` (`status = 'PENDING'`, `dueDate = bookingDate + service.reminderCycleDays`) cho các dịch vụ có `reminderCycleDays != null`.
      - Gọi bất đồng bộ `emailService.sendOrderConfirmedEmail(order)` (`@Async`).
    - Nếu `vnp_ResponseCode != "00"` (khách bấm hủy hoặc lỗi thẻ):
      - Atomic update `Order.status = 'FAILED'`, `PaymentTransaction.status = 'FAILED'`, **hoàn trả ngay** slot, tồn kho, voucher như luồng hủy.

### 4.5. Mã QR Check-in Chống giả mạo & Hóa đơn PDF Ký số
- **QR Token & Signature:**
  - Format `qrToken`: `PETCARE-QR|{orderCode}|{branchCode}|{bookingDate}|{startTime}|{sig12}` (giữ tiền tố `PETCARE-QR|...` tương thích trực tiếp với regex/split của FE tại `order.service.ts` và `StaffCheckinPage.tsx`).
  - `sig12` là 12 ký tự hex đầu của `HMAC-SHA256(QR_HMAC_SECRET, bookingId + "|" + orderCode + "|" + branchId + "|" + bookingDate + "|" + startTime)`, đồng thời lưu full HMAC vào `bookings.qr_signature`.
  - Khi `POST /api/bookings/check-in`:
    - Chỉ `STAFF` hoặc `ADMIN` (lấy `staffId` từ JWT).
    - Kiểm tra `Booking` tồn tại theo `qrToken`, xác thực `verifyQrSignature()`.
    - Kiểm tra `Order.status == 'PAID'` và `Booking.status == 'CONFIRMED'` (nếu đã `CHECKED_IN` báo lỗi đã sử dụng lúc `checkedInAt`).
    - Kiểm tra ngày check-in hợp lệ (`bookingDate == today` hoặc cho phép sai số cấu hình).
    - Cập nhật `Booking.status = 'CHECKED_IN'`, `checkedInAt = NOW()`, `checkedInByStaffId = staffId`.
- **Ảnh QR cho Email (`GET /api/qr/{bookingId}.png` hoặc token-signed URL):**
  - Dùng **ZXing** tạo PNG byte[] kích thước `240x240` cho `booking.qrToken`, bảo vệ URL bằng chữ ký HMAC ngắn (`?sig=...`) để Spring Mail nhúng trực tiếp vào thẻ `<img src="{{qrCodeImageUrl}}">` của email mà không lộ thông tin cho người lạ đoán ID.
- **Hóa đơn PDF (`GET /api/orders/{orderId}/invoice.pdf`):**
  - Kiểm tra quyền sở hữu (`order.user.id == currentUser.id` hoặc role `ADMIN`).
  - Dùng **OpenPDF** (font Unicode hỗ trợ tiếng Việt như DejaVuSans/Nunito nhúng trong `resources/fonts/`) xuất hóa đơn gồm: thông tin đơn, bảng sản phẩm/dịch vụ, ưu đãi Cross-sell/Voucher, mã QR check-in và chuỗi chữ ký điện tử `invoiceSignature` ở chân trang.

### 4.6. Event Tracking Batch, Affiliate & Chống Click ảo
- **`POST /api/events/batch` (trả `202 Accepted`):**
  - Nhận mảng `TrackingEventPayload[]` đúng schema [TEAM_CONTRACTS.md](file:///D:/tmdt/FE_PetCare/docs/TEAM_CONTRACTS.md).
  - Trích xuất `ipAddress` (xử lý header `X-Forwarded-For` khi deploy sau proxy Render/Railway) và `userAgent`.
  - Lưu vào bảng `tracking_events` (bỏ qua trùng lặp nếu `eventId` đã tồn tại; nếu `eventName == 'purchase'` kiểm tra trùng theo `orderId`).
  - **Logic chống click ảo (Anti-Fraud):**
    - Đếm số lần bắn sự kiện cùng `(ipAddress, eventName, entityId)` hoặc `(ipAddress, refCode)` trong cửa sổ `60 giây` gần nhất.
    - Nếu là `affiliate_click` và vượt ngưỡng (ví dụ `> 3` click từ cùng 1 IP/session trong `60 giây`, hoặc `> 15` click/giờ từ cùng IP, hoặc `userAgent` rỗng/bot): gắn **`isSuspicious = true`** và ghi `SecurityAuditLog(action="SUSPICIOUS_AFFILIATE_CLICK", isAnomalous=true)`.
- **`GET /api/affiliate/summary`:**
  - Lấy `referralCode` của `User` đang đăng nhập.
  - Query `tracking_events` where `event_name = 'affiliate_click'` and `entity_id = referralCode` (hoặc `ref_code = referralCode`):
    - `totalClicks = COUNT(*)`
    - `validClicks = COUNT(*) FILTER (WHERE is_suspicious = false)`
    - `suspiciousClicks = COUNT(*) FILTER (WHERE is_suspicious = true)`
  - Query `orders` where `ref_code = referralCode` and `status IN ('PAID', 'PROCESSING', 'COMPLETED')`:
    - `convertedOrders = COUNT(*)`
    - `estimatedCommission = SUM(commission_amount)`
    - `conversionRate = validClicks > 0 ? round(convertedOrders * 100.0 / validClicks, 1) : 0`
    - `recentConversions`: 10 đơn gần nhất.

### 4.7. Spring Mail Automation & Cron Jobs

Copy 3 file HTML từ `FE_PetCare/src/email-templates/` vào `src/main/resources/templates/email/` và cấu hình biến chuẩn xác:

| Loại Email | File Template | Biến cần truyền | Cron / Trigger |
| :--- | :--- | :--- | :--- |
| **Xác nhận đơn & QR** | `booking-order-confirmed.html` | `customerName`, `orderCode`, `totalAmount`, `serviceName`, `petName`, `branchName`, `branchAddress`, `bookingTime`, `bookingDate`, `qrCodeImageUrl`, `invoicePdfUrl` | `@Async` ngay sau VNPay IPN `PAID` *(chú ý: nếu đơn chỉ có sản phẩm không có booking, dùng nhánh/template phù hợp hoặc ẩn khối lịch hẹn)* |
| **Nhắc giỏ bỏ quên** | `abandoned-cart-reminder.html` | `customerName`, `itemCount`, `cartTotal`, `voucherCode`, `voucherDescription`, `resumeCartUtmUrl` | `@Scheduled(cron = "0 */15 * * * *")`: tìm các đơn `CANCELLED` (do `EXPIRED_5M_UNPAID`) hoặc `FAILED` sau 15–30 phút mà khách chưa có đơn `PAID` kế tiếp và `abandoned_email_sent_at IS NULL` |
| **Nhắc tiêm/Spa định kỳ** | `vaccine-spa-reminder.html` | `customerName`, `reminderType`, `petName`, `lastBranchName`, `recommendedServiceName`, `dueDate`, `rebookUtmUrl` | `@Scheduled(cron = "0 0 8 * * *")`: tìm `care_reminders` có `status = 'PENDING'` và `due_date <= CURRENT_DATE + 3 days` -> gửi mail & gọi `markSent()` |

> [!TIP]
> Trong `booking-order-confirmed.html`, lưu ý biến `{{qrToken}}` có được nhắc trong `TEAM_CONTRACTS.md` nhưng chưa có trong thẻ HTML của mẫu; nên giữ nguyên các placeholder HTML hiện có hoặc hiển thị thêm dòng chữ nhỏ `Mã vé: {{qrToken}}` bên dưới ảnh QR để dự phòng trường hợp email client chặn tải ảnh mặc định.

### 4.8. Hỗ trợ Pipeline & Seed Data 3–6 Tháng cho SV3
- Cung cấp tài khoản PostgreSQL Read-Only (hoặc SQL View) trên Neon DB để **SV3 (Analytics Dashboard)** truy vấn trực tiếp các bảng:
  - `orders`, `bookings`, `order_items`, `branch_time_slots` -> **Time-slot utilization heatmap**, **Cross-sell rate**, **Customer Lifetime Value (CLV)**.
  - `tracking_events` -> **Phễu chuyển đổi** (`page_view` -> `service_view`/`product_view` -> `select_timeslot` -> `add_to_cart` -> `begin_checkout` -> `purchase`), **Doanh thu theo `utm_source`**, và **Báo cáo click ảo (`is_suspicious`)**.
  - `security_audit_logs` -> **Giám sát an toàn hệ thống**.
- Viết Flyway script (hoặc profile `--spring.profiles.active=seed-history`) sinh tối thiểu **300–500 đơn hàng**, **800+ bookings** và **5.000+ tracking_events** rải đều 3–6 tháng gần nhất theo đúng enum chuẩn hóa của `TEAM_CONTRACTS.md`.

---

## 5. Đặc tả Đầy đủ REST API Endpoints

| Nhóm | Method & Path | Auth / Role | Request / Query | Response chính |
| :--- | :--- | :--- | :--- | :--- |
| **Auth** | `POST /api/auth/login` | Public | `{ email, password }` | `{ accessToken, user }` |
| **Auth** | `POST /api/auth/register` | Public | `{ fullName, email, phone, password }` | `{ accessToken, user }` |
| **Auth** | `GET /api/auth/me` | Authenticated | — | `UserProfile` |
| **Catalog** | `GET /api/products` | Public | `?search=&category=&petType=&minPrice=&maxPrice=&sortBy=&page=&pageSize=` | `PaginatedResult<Product>` |
| **Catalog** | `GET /api/products/{slug}` | Public | — | `Product` (kèm `reviews`) |
| **Catalog** | `GET /api/services` | Public | — | `PetService[]` |
| **Catalog** | `GET /api/services/{slug}` | Public | — | `PetService` (kèm `reviews`) |
| **Catalog** | `GET /api/combos` | Public | — | `ComboPackage[]` |
| **Branch** | `GET /api/branches` | Public | `?lat=&lng=` *(tùy chọn)* | `Branch[]` |
| **Branch** | `GET /api/branches/{slug}` | Public | — | `Branch` |
| **Slot** | `GET /api/branches/{branchId}/slots` | Public | `?serviceId=&date=YYYY-MM-DD` | `TimeSlot[]` |
| **Pet** | `GET /api/pets` | Authenticated | — | `Pet[]` của user |
| **Pet** | `POST /api/pets` | Authenticated | `{ name, species, weightKg, lastVaccineDate, notes }` | `Pet` |
| **Voucher** | `POST /api/vouchers/validate` | Public / Auth | `{ code, subtotal }` | `{ valid, code, discountAmount, description, message }` |
| **Checkout** | `POST /api/orders/checkout` | **Authenticated** | `CheckoutPayload` | `{ orderId, orderCode, totalAmount, vnpayPaymentUrl, expiresAt }` |
| **VNPay** | `GET /api/payments/vnpay/return` | Public | Toàn bộ `vnp_*` query params | `{ success, order, message }` |
| **VNPay** | `GET /api/payments/vnpay/ipn` | Public (VNPay) | Toàn bộ `vnp_*` query params | `{ RspCode, Message }` |
| **Orders** | `GET /api/orders/me` | **Authenticated** | — | `OrderRecord[]` (kèm `bookings[].qrToken`, `invoicePdfUrl`) |
| **Invoice** | `GET /api/orders/{orderId}/invoice.pdf` | **Auth (Owner/Admin)** | — | `application/pdf` binary |
| **QR Image** | `GET /api/qr/{bookingId}.png` | Signed URL (`?sig=`) | `?sig=` | `image/png` binary |
| **Check-in** | `POST /api/bookings/check-in` | **STAFF / ADMIN** | `{ qrToken }` | `{ valid, message, orderCode }` |
| **Affiliate** | `GET /api/affiliate/summary` | **Authenticated** | — | `AffiliateSummary` |
| **Review** | `POST /api/reviews` | **Authenticated** | `{ targetType, targetId, orderId?, rating, comment }` | `ReviewItem` |
| **Tracking** | `POST /api/events/batch` | Public / Opt-Auth | `{ events: TrackingEventPayload[] }` | `202 Accepted` |
| **Admin** | `GET /api/admin/audit-logs` | **ADMIN** | `?anomalousOnly=&page=` | `PaginatedResult<SecurityAuditLog>` |

---

## 6. Lộ trình Triển khai Chi tiết Theo Từng Phase

### Phase 0: Chuẩn bị & Khởi tạo Hạ tầng (Ngày 1)
- [ ] Tạo project Spring Boot 3 (Maven, Java 21) trong `d:\tmdt\BE_PetCare`.
- [ ] Tạo database trên **Neon PostgreSQL**, lấy JDBC URL và cấu hình `application-dev.yml` / `.env`.
- [ ] Đăng ký tài khoản **VNPay Sandbox** (`vnp_TmnCode`, `vnp_HashSecret`) và **Gmail App Password** cho Spring Mail.
- [ ] Cấu hình `GlobalExceptionHandler`, CORS, Swagger UI (`springdoc-openapi`).

### Phase 1: Database Migration & Seed Data (Ngày 1–2)
- [ ] Viết `V1__init_schema.sql` đầy đủ 17 bảng, khóa ngoại, check constraints, unique constraints, `@Version` và indexes.
- [ ] Viết `V2__seed_catalog_branches_vouchers.sql` khớp 100% **4 chi nhánh**, **10 dịch vụ**, **44 sản phẩm**, **4 combo**, **3 voucher**, và **3 tài khoản mẫu** (`CUSTOMER`, `STAFF`, `ADMIN`).
- [ ] Ánh xạ toàn bộ JPA Entities + Repositories + MapStruct/Mapper DTOs.

### Phase 2: Auth, Security & Audit Log (Ngày 2–3)
- [ ] Cài đặt `JwtTokenProvider`, `JwtAuthenticationFilter`, `SecurityConfig` với phân quyền RBAC (`CUSTOMER`, `STAFF`, `ADMIN`).
- [ ] Hoàn thiện `POST /api/auth/login`, `POST /api/auth/register`, `GET /api/auth/me`.
- [ ] Hoàn thiện `SecurityAuditService` ghi log đăng nhập sai/bất thường theo IP.
- [ ] Unit test chặn `401` khi guest gọi `/api/orders/checkout`, `/api/orders/me`, `/api/affiliate/summary` và `403` khi `CUSTOMER` gọi `/api/bookings/check-in`.

### Phase 3: Catalog, Chi nhánh, Time-Slot & Hồ sơ Thú cưng (Ngày 3–4)
- [ ] Triển khai `ProductSpecification` cho `GET /api/products` (search, filter, sort, pagination).
- [ ] Triển khai `GET /api/products/{slug}`, `/api/services`, `/api/services/{slug}`, `/api/combos`.
- [ ] Triển khai `BranchController` + `HaversineUtil` (`distanceToKm`) + `SlotGeneratorService` (tự sinh 9 khung giờ/ngày khi query ngày hợp lệ).
- [ ] Triển khai `GET/POST /api/pets` cho khách đã đăng nhập.

### Phase 4: Unified Checkout, Giữ chỗ 5 phút & Tự hủy (Ngày 4–6)
- [ ] Triển khai `VoucherService.validateVoucher()` hỗ trợ cả `FLAT` và `PERCENT` (kèm `maxDiscount`).
- [ ] Triển khai `CheckoutService.checkout()` trong `@Transactional`:
  - Tính giá server-side (Cross-sell -10%, Freeship >= 499k / Pickup, Combo, Voucher).
  - Giữ chỗ ngay lập tức (`BranchTimeSlot.bookedCount + 1`, `Product.stockQty - qty`, `Voucher.usedCount + 1`) bằng atomic update + `@Version`.
  - Gán `expiresAt = now + 5 minutes`, tính `commissionAmount` 5% (nếu `refCode != buyer.referralCode`).
  - Sinh `qrToken` + `qrSignature` HMAC-SHA256.
- [ ] Triển khai `OrderExpirationJob` (`@Scheduled` mỗi 30s) hủy đơn quá 5 phút bằng atomic conditional update (`WHERE status = 'PENDING_PAYMENT'`) và hoàn trả slot, tồn kho, voucher.
- [ ] Viết **Concurrency Test** giả lập 10 luồng đặt cùng slot cuối cùng (`capacity = 1` còn lại) và giả lập đặt hết flash sale stock -> xác nhận chỉ 1 luồng thành công, các luồng còn lại nhận `409 Conflict`.

### Phase 5: VNPay Sandbox, QR Check-in & Hóa đơn PDF (Ngày 6–7)
- [ ] Cài đặt `VnpayService` ký `HMAC-SHA512`, `GET /api/payments/vnpay/return`, `GET /api/payments/vnpay/ipn` (kiểm tra chữ ký, số tiền, idempotency và xử lý xung đột hết hạn 5 phút).
- [ ] Triển khai `POST /api/bookings/check-in` cho `STAFF`/`ADMIN` (xác thực `qrSignature`, ghi `staffId` từ JWT, cập nhật `CHECKED_IN`).
- [ ] Triển khai `GET /api/orders/me`, `GET /api/qr/{bookingId}.png` (ZXing), `GET /api/orders/{orderId}/invoice.pdf` (OpenPDF + `invoiceSignature`).

### Phase 6: Tracking, Anti-Fraud Affiliate, Review & Email Automation (Ngày 7–9)
- [ ] Triển khai `POST /api/events/batch` (`202 Accepted`) + rule đánh dấu `isSuspicious` cho click lặp theo IP/session/User-Agent.
- [ ] Triển khai `GET /api/affiliate/summary` lọc theo `validClicks` vs `suspiciousClicks`.
- [ ] Triển khai `GET/POST /api/reviews` kiểm tra `verifiedPurchase` từ đơn hàng `PAID`/`COMPLETED` của chính user.
- [ ] Tích hợp 3 Email Templates (`booking-order-confirmed`, `abandoned-cart-reminder`, `vaccine-spa-reminder`) + 2 Cron Jobs gửi mail nhắc giỏ bỏ quên và nhắc lịch định kỳ.

### Phase 7: Seed Lịch sử SV3, Kiểm thử Tích hợp FE ↔ BE & Deploy (Ngày 9–10)
- [ ] Chạy script `V3__seed_analytics_history.sql` (3–6 tháng dữ liệu cho SV3).
- [ ] Cấu hình `FE_PetCare/.env` với `VITE_USE_MOCK=false`, `VITE_API_BASE_URL=http://localhost:8080/api` và test E2E toàn bộ 18 màn hình.
- [ ] Viết `Dockerfile` và deploy lên **Render / Railway**, cập nhật CORS + `vnp_ReturnUrl` + `vnp_IpnUrl` trỏ về domain thật.

---

## 7. Danh sách Việc cần Đồng bộ lại bên `FE_PetCare`

Do đã chốt **bắt buộc đăng nhập khi Booking/Checkout** và **giữ chỗ 5 phút**, phía [`FE_PetCare`](../FE_PetCare) cần cập nhật thêm các điểm sau khi ghép Backend thật:

1. **Ép đăng nhập trước khi Booking / Checkout:**
   - Tại [`BookingPage.tsx`](../FE_PetCare/src/features/booking/BookingPage.tsx) & [`CheckoutPage.tsx`](../FE_PetCare/src/features/cart-checkout/CheckoutPage.tsx): kiểm tra `useAuthStore((s) => s.accessToken)`; nếu chưa đăng nhập thì hiện thông báo và điều hướng về `/dang-nhap?redirect=...` (thay vì cho phép điền form guest).
   - Xử lý HTTP `401` trong [`apiClient.ts`](../FE_PetCare/src/lib/apiClient.ts) để tự `logout()` và chuyển về `/dang-nhap` khi JWT hết hạn.
2. **Sửa lỗi đã phát hiện tại Booking Wizard:**
   - Đồng bộ tên thuộc tính giữa [`BookingPage.tsx`](../FE_PetCare/src/features/booking/BookingPage.tsx) (`selectedAddonIds`, `toggleAddon`, `estimatedTotal`) và [`useBookingFlow.ts`](../FE_PetCare/src/features/booking/hooks/useBookingFlow.ts) (`selectedAddOnIds`, `toggleAddOn`, thêm `estimatedTotal`).
   - Xử lý tham số `comboId` trên URL đặt lịch và truyền `comboId` từ combo khi xác nhận.
3. **Đồng bộ trạng thái `PENDING_PAYMENT` & Đếm ngược 5 phút:**
   - Thêm `'PENDING_PAYMENT'` vào `BookingStatus` và `BOOKING_STATUS_META` trong [`orderStatus.ts`](../FE_PetCare/src/common/constants/orderStatus.ts) để `/tai-khoan/don-hang` hiển thị chuẩn nếu user mở xem đơn đang chờ thanh toán trong cửa sổ 5 phút.
   - Có thể bổ sung `expiresAt` trong `CheckoutResponse` để hiển thị thông báo giữ chỗ 5 phút trước khi chuyển sang VNPay.
4. **Route Guards cho Staff & Admin:**
   - Bổ sung bảo vệ route theo `user.role` cho `/tai-khoan/don-hang`, `/staff/check-in` (`STAFF`/`ADMIN`), `/admin` (`ADMIN`) trong [`router.tsx`](../FE_PetCare/src/app/router.tsx).

---

## 8. Cấu hình Môi trường, Testing & Triển khai Production

### 8.1. Mẫu `.env` cho `BE_PetCare`

```env
# Neon PostgreSQL
SPRING_DATASOURCE_URL=jdbc:postgresql://<neon-host>/<db>?sslmode=require
SPRING_DATASOURCE_USERNAME=<user>
SPRING_DATASOURCE_PASSWORD=<password>

# Security & Signatures
JWT_SECRET=<random-64-char-base64-secret>
JWT_EXPIRATION_MS=86400000
QR_HMAC_SECRET=<random-32-char-secret>
INVOICE_HMAC_SECRET=<random-32-char-secret>

# CORS & URLs
CORS_ALLOWED_ORIGINS=http://localhost:5173,https://petcare-o2o.vercel.app
APP_PUBLIC_BASE_URL=https://<be-domain>.onrender.com
FE_PUBLIC_BASE_URL=https://petcare-o2o.vercel.app

# VNPay Sandbox
VNPAY_TMN_CODE=<tmn_code>
VNPAY_HASH_SECRET=<hash_secret>
VNPAY_PAY_URL=https://sandbox.vnpayment.vn/paymentv2/vpcpay.html
VNPAY_RETURN_URL=https://petcare-o2o.vercel.app/payment/vnpay-return

# Gmail SMTP (Spring Mail)
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USERNAME=<your-email@gmail.com>
MAIL_PASSWORD=<gmail-app-password>
```

### 8.2. Checklist Nghiệm thu Trước khi Nộp Đồ án
- [ ] `mvn test` pass 100%, bao gồm test concurrent booking (không overselling slot/stock) và test auto-cancel sau 5 phút.
- [ ] Test thành công VNPay Sandbox trọn luồng: Giữ chỗ -> Thanh toán -> IPN chuyển `PAID` -> Nhận Email QR thật qua Gmail -> Staff quét Check-in đổi sang `CHECKED_IN` -> Tải hóa đơn PDF tiếng Việt không lỗi font.
- [ ] Test trường hợp đóng tab không thanh toán: sau 5 phút đơn chuyển `CANCELLED`, slot & tồn kho được trả lại đúng số lượng ban đầu, không bị kẹt.
- [ ] Test anti-fraud Affiliate: spam click từ 1 IP bị gắn `is_suspicious = true` và bị loại khỏi `validClicks`; tự mua bằng mã của chính mình không được cộng hoa hồng.
- [ ] Kiểm tra `FE_PetCare` chạy `VITE_USE_MOCK=false` kết nối trơn tru với API production trên Render/Railway.
