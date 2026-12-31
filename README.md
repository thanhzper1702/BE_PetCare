# PetCare O2O — Backend (`BE_PetCare`)

Backend REST API cho nền tảng TMĐT Đặt lịch Spa/Khám thú y & Bán phụ kiện O2O **PetCare**, xây dựng bằng **Spring Boot 3 (Java 21)** + **PostgreSQL (Neon)** + **Flyway** + **Spring Mail** + **VNPay Sandbox**.

## Tính năng & Quy tắc đã triển khai
- **Bắt buộc đăng nhập (JWT + RBAC):** Khách vãng lai không được đặt lịch/checkout (`401 Unauthorized`); phân quyền `CUSTOMER`, `STAFF`, `ADMIN` và ghi nhật ký `SecurityAuditLog`.
- [Tài liệu bảo mật và minh chứng kiểm thử](docs/BAO_MAT_VA_KIEM_THU.md)
- **Giữ chỗ ngay khi Checkout & Tự hủy sau 5 phút:** Nguyên tử hóa giữ `BranchTimeSlot`, trừ `Product.stockQty` (hỗ trợ `isFlashSale`), khóa lượt `Voucher` bằng Optimistic Locking (`@Version`) + SQL atomic update; `OrderExpirationJob` chạy mỗi 30 giây giải phóng các đơn quá 5 phút chưa thanh toán.
- **VNPay Sandbox (Return + IPN Idempotent):** Ký/verify `HMAC-SHA512`, chống ghi trùng đơn `PAID`, xử lý xung đột thanh toán trễ sau khi đơn hết hạn.
- **QR Check-in & Hóa đơn PDF ký số:** Sinh `qrToken` + `qrSignature` (`HMAC-SHA256`), ảnh QR PNG (ZXing) và hóa đơn PDF tiếng Việt (OpenPDF) kèm `invoiceSignature`.
- **Tracking & Affiliate Anti-Fraud:** Thu thập batch `POST /api/events/batch` (`202`), phát hiện spam click ảo theo IP/User-Agent (`isSuspicious`), tính hoa hồng 5% (chặn tự giới thiệu).
- **Email Automation:** Gửi mail xác nhận kèm QR ngay khi thanh toán thành công, Cron Job nhắc đơn bỏ quên và nhắc lịch tiêm phòng/Spa định kỳ (`CareReminder`).

## Dashboard doanh thu

Báo cáo theo ngày tạo đơn và trạng thái hiện tại. Trong `GET /api/admin/analytics/overview`, các chỉ số dùng cùng bộ lọc thời gian, chi nhánh, danh mục, kênh và loại đơn.

- `kpis.totalRevenue` cộng giá trị sau giảm giá của các đơn `PAID`, `COMPLETED` và đơn `PROCESSING` đã có giao dịch `SUCCESS`. Danh sách đơn trả về cờ `revenueRecognized` để đối chiếu với biểu đồ.
- `kpis.processingOrderValue` là giá trị các đơn `PROCESSING` chưa có giao dịch thành công. Danh sách công việc hiện tại có thể bao gồm đơn ngoài kỳ báo cáo.
- `kpis.completedOrders` chỉ đếm trạng thái `COMPLETED`.

Flyway V7 khởi tạo mục tiêu tháng dùng chung với giá trị ban đầu là `null`. Tại `/api/admin/analytics/revenue-target`, Admin và người xem phân tích có quyền `GET`. Chỉ Admin có thể đặt mục tiêu bằng `PUT` với nội dung `{"monthlyTarget":30000000}` (số nguyên VND dương, tối đa 14 chữ số) hoặc xóa bằng `DELETE`. Mức này áp dụng cho mọi tháng, kể cả khi xem báo cáo quá khứ.

## Chạy cục bộ
1. Sao chép `.env.example` thành `.env` (hoặc cấu hình biến môi trường DB Neon PostgreSQL).
2. Chạy kiểm thử toàn bộ hệ thống (H2 PostgreSQL compatibility mode + Flyway `V1`–`V7`):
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
- [Dữ liệu demo hiện tại, tài khoản thực hành và bảng đối chiếu Dashboard](./docs/DEMO_HISTORY_2026-12-30.md)
