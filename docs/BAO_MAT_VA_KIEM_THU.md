# Bảo mật và đối soát tích hợp PetCare

## Cơ chế trong hệ thống

| Hạng mục | Triển khai | Minh chứng kiểm thử |
| --- | --- | --- |
| Mật khẩu | `SecurityConfig` dùng BCrypt cost 10. CSDL lưu bản băm. | `AuthAndSecurityIntegrationTest` kiểm tra đăng ký, đăng nhập và email trùng. |
| Xác thực và phân quyền | `JwtAuthenticationFilter` nhận JWT qua header Authorization. API không tạo phiên đăng nhập phía máy chủ. Spring Security kiểm vai trò và các service kiểm quyền trên từng tài nguyên. | Kiểm tra khách chưa đăng nhập nhận 401, khách gọi API nhân viên hoặc quản trị nhận 403 và có nhật ký. |
| SQL Injection | Spring Data JPA dùng phương thức repository và truy vấn ràng buộc tham số. Dữ liệu nhập được truyền dưới dạng giá trị. Tên cột và hướng sắp xếp lấy từ lựa chọn do ứng dụng định nghĩa. | Kiểm tra đăng ký, tra cứu và đăng nhập với email có dấu nháy đơn hợp lệ. Dấu nháy nằm trong dữ liệu, kết quả tra cứu vẫn khớp đúng tài khoản. |
| XSS | React hiển thị nội dung đánh giá và tin nhắn dưới dạng văn bản. `serializeSchema` mã hóa dấu phân cách HTML trước khi đưa dữ liệu đánh giá vào JSON-LD. JWT ở localStorage nên kiểm soát mọi vị trí hiển thị HTML vẫn là yêu cầu quan trọng. | `order-and-review.test.mjs` xác nhận dấu phân cách HTML được mã hóa và nội dung JSON gốc được giữ lại. |
| CSRF và CORS | Yêu cầu cần đăng nhập phải mang Bearer header. Cookie không cấp quyền cho API. Spring CSRF dành cho mô hình dùng thông tin xác thực được trình duyệt tự gửi đang tắt trong cấu hình Bearer này. CORS cho phép các origin cấu hình và tắt gửi kèm thông tin xác thực tự động. | Kiểm tra yêu cầu thay đổi dữ liệu chỉ có cookie nhận 401 và CORS từ origin ngoài cấu hình bị từ chối. |
| Thanh toán | `VnpayController` xác minh chữ ký callback, mã giao dịch và số tiền khớp với đơn trước khi ghi nhận. Callback lặp được xử lý một lần. | `CheckoutHoldAndExpirationIntegrationTest` kiểm tra chữ ký sai, số tiền sai, thanh toán thất bại, thành công và thông báo lặp. |
| Nhật ký | `SecurityAuditService` lưu các sự kiện xác thực, từ chối quyền và bất thường thanh toán. `OrderHistory` ghi thay đổi trạng thái đơn và thao tác vận hành. | Kiểm tra vi phạm quyền, đăng nhập lỗi nhiều lần và thay đổi trạng thái đơn trong các bài kiểm thử backend. |

Các ca trên xác nhận kiểm soát ở đường dẫn đã xét. Khi bổ sung HTML từ dữ liệu nhập hoặc chuyển JWT sang cookie, cần đánh giá lại ngữ cảnh hiển thị và thiết kế chống CSRF.

Tài liệu tham chiếu gồm [OWASP SQL Injection Prevention](https://cheatsheetseries.owasp.org/cheatsheets/SQL_Injection_Prevention_Cheat_Sheet.html), [OWASP XSS Prevention](https://cheatsheetseries.owasp.org/cheatsheets/Cross_Site_Scripting_Prevention_Cheat_Sheet.html) và [OWASP CSRF Prevention](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html).

## Kiểm thử luồng nghiệp vụ

- **UTM và VNPay.** Bài kiểm thử ghi nhận lượt truy cập có UTM trên một phiên, đặt đơn bằng cùng phiên, đối soát IPN và truy vấn API dashboard. Xác nhận kênh có đúng một đơn, đúng doanh thu và đúng số phiên mua hàng kể cả khi IPN được gửi lặp.
- **Email nhắc lịch.** `CareReminderJob` chỉ đánh dấu đã gửi khi dịch vụ gửi thư trả về thành công. `BrevoEmailDeliveryTest` chạy với máy chủ HTTP giả lập tại loopback để kiểm tra nội dung và phản hồi của nhà cung cấp. Xác nhận tới hộp thư cần một địa chỉ thử được phép nhận và môi trường có kênh gửi đã cấu hình.
- **Minh chứng Sandbox ngày 31/12/2026.** Đơn thử `PC623076` trên H2 giá 114.000 đ đã đi qua cổng Sandbox bằng [thẻ thử NCB do VNPay công bố](https://sandbox.vnpayment.vn/apis/vnpay-demo/). VNPay đưa trình duyệt về PetCare với mã `00`, trang hiển thị thanh toán thành công và dashboard có đúng một đơn với 114.000 đ cho nguồn `sandbox-e2e`. IPN từ máy chủ VNPay đến môi trường công khai chưa được xác minh. Các ca IPN trong bộ test dùng callback ký bằng cấu hình thử và xác nhận cách hệ thống xử lý.
