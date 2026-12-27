# PetCare O2O — Backend (`BE_PetCare`)

Backend REST API cho nền tảng TMĐT Đặt lịch Spa/Khám thú y & Bán phụ kiện O2O **PetCare**, xây dựng bằng **Spring Boot 3 (Java 21)** + **PostgreSQL (Neon)** + **Flyway** + **Spring Mail** + **VNPay Sandbox**.

## Tính năng & Quy tắc đã triển khai
- **Bắt buộc đăng nhập (JWT + RBAC):** Khách vãng lai không được đặt lịch/checkout (`401 Unauthorized`); phân quyền `CUSTOMER`, `STAFF`, `ADMIN` và ghi nhật ký `SecurityAuditLog`.
- **Giữ chỗ ngay khi Checkout & Tự hủy sau 5 phút:** Nguyên tử hóa giữ `BranchTimeSlot`, trừ `Product.stockQty` (hỗ trợ `isFlashSale`), khóa lượt `Voucher` bằng Optimistic Locking (`@Version`) + SQL atomic update; `OrderExpirationJob` chạy mỗi 30 giây giải phóng các đơn quá 5 phút chưa thanh toán.
- **VNPay Sandbox (Return + IPN Idempotent):** Ký/verify `HMAC-SHA512`, chống ghi trùng đơn `PAID`, xử lý xung đột thanh toán trễ sau khi đơn hết hạn.
- **QR Check-in & Hóa đơn PDF ký số:** Sinh `qrToken` + `qrSignature` (`HMAC-SHA256`), ảnh QR PNG (ZXing) và hóa đơn PDF tiếng Việt (OpenPDF) kèm `invoiceSignature`.
- **Tracking & Affiliate Anti-Fraud:** Thu thập batch `POST /api/events/batch` (`202`), phát hiện spam click ảo theo IP/User-Agent (`isSuspicious`), tính hoa hồng 5% (chặn tự giới thiệu).
- **Email Automation:** Gửi mail xác nhận kèm QR ngay khi thanh toán thành công, Cron Job nhắc đơn bỏ quên và nhắc lịch tiêm phòng/Spa định kỳ (`CareReminder`).

## Chạy cục bộ
1. Sao chép `.env.example` thành `.env` (hoặc cấu hình biến môi trường DB Neon PostgreSQL).
2. Chạy kiểm thử toàn bộ hệ thống (H2 PostgreSQL compatibility mode + Flyway `V1` & `V2`):
   ```bash
   mvn clean test
   ```
3. Chạy ứng dụng:
   ```bash
   mvn spring-boot:run
   ```
4. Xem tài liệu Swagger UI: `http://localhost:8080/swagger-ui.html`.

## Tài liệu liên quan
- [ROADMAP.md](./ROADMAP.md)
- [docs/class-diagram-petcare.png](./docs/class-diagram-petcare.png)
- [docs/class-diagram-petcare.puml](./docs/class-diagram-petcare.puml)

- [Chương 6 và hướng dẫn chạy seed/ETL SV3](./docs/SV3_ANALYTICS.md)
