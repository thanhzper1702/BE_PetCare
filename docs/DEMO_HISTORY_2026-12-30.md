# PetCare O2O · Dữ liệu thực hành tháng 7–12/2026

**Ảnh chụp PostgreSQL ngày 30/12/2026, giờ Việt Nam.** Dữ liệu dùng để học và demo theo mục I.2, I.4, I.5 và đề C1. Đây là kịch bản mô phỏng, không đại diện cho doanh thu, đánh giá hay chứng từ ngoài đời. Giao dịch, lượt xem và thay đổi trạng thái sau thời điểm chốt có thể làm số liệu thay đổi.

## 1. Mở nhanh bản demo

- Tải lại Dashboard, chọn Năm 2026, bỏ lọc danh mục, UTM, chi nhánh và loại đơn. Xem lại tháng 12 rồi chuyển sang ngày 30/12/2026. Khi đối chiếu doanh thu cần phân biệt tổng số đơn với số đơn ghi nhận.
- Tài khoản `pc141@demo.petcare.invalid` có 10 đơn, 6 lịch và 9 đánh giá. `pc090@demo.petcare.invalid` có 11 đơn, 5 lịch và 6 đánh giá. Đăng nhập ở trang khách hàng để xem lịch sử.
- Các tài khoản từ `pc001` đến `pc144` dùng email ở miền thử nghiệm, tên người và địa chỉ hư cấu, điện thoại giả, mật khẩu riêng băm BCrypt. Đã tắt nhận email quảng cáo và nhắc lịch. Không dùng tài khoản này để thử gửi thư ra ngoài.
- Trên đúng máy và tài khoản Windows đã nạp dữ liệu, mở PowerShell tại thư mục `BE_PetCare`. Lệnh sau chỉ hiển thị mật khẩu của khách demo được chọn trên máy của bạn. Không chạy lúc đang chia sẻ màn hình.

```powershell
$account = Import-Clixml -LiteralPath .\.petcare-demo\accounts.xml |
    Where-Object UserName -eq 'pc141@demo.petcare.invalid'
$account.GetNetworkCredential().Password
```

Tệp thông tin đăng nhập được bảo vệ bằng Windows DPAPI và bị loại khỏi Git. Không gửi tệp này cho nhóm. Dùng một tài khoản thử đã được phép nhận thư và tạo đơn mới khi cần trình diễn VNPay Sandbox, xác thực chữ ký, QR hoặc gửi email.

## 2. Dữ liệu được thay và dữ liệu giữ lại

| Đối tượng | Nhóm tạo mới | Toàn bộ sau khi thay |
|---|---:|---:|
| Tài khoản | 144 khách hàng | 155 khách, 1 admin, 1 nhân viên |
| Thú cưng | 172 | 184 |
| Đơn hàng | 460 | 496 |
| Dòng hàng vật lý | 484 | 511 |
| Lịch dịch vụ | 261 | 278 |
| Giao dịch thanh toán | 460 | 496 |
| Đánh giá | 254 | 266 |
| Thông báo | 414 | 448 |
| Lịch nhắc | 113 | 123 |
| Sự kiện tracking | 10.387 | 11.559 |
| Phiên tracking | 4.068 | 4.162 |
| Nhật ký an toàn | 8 | 170 |

- Thay đúng 40 khách SV3 bị khóa, 364 đơn có UUID khớp hai script cũ, lịch sử liên kết, 3.612 sự kiện và 45 nhật ký mẫu. Bản sao dữ liệu bị thay được lưu trong schema `petcare_sv3_before_demo2` ngoài `public`. Đây là bản sao theo phạm vi thay thế. Trước khi khôi phục cần đối chiếu các đơn và lượt tương tác mới.
- Giữ 13 tài khoản, 36 đơn và 12 đánh giá cũ ngoài nhóm SV3. 8 đánh giá cũ thiếu mã đơn, nên tách khỏi phân tích mua hàng đã xác minh. Không suy diễn nguồn gốc các bản ghi được giữ.
- Dùng nguyên 63 sản phẩm, 17 dịch vụ, 4 chi nhánh, 4 combo và 3 voucher. Bảo toàn ảnh, giá, tồn kho cuối kỳ và cấu hình dashboard. Cập nhật lượt dùng voucher, số chỗ đã đặt và điểm trung bình từ dữ liệu liên quan.
- Mẫu mới có 24 đơn dùng combo và 88 khách có nhiều hơn một đơn ghi nhận. 100 khách để lại 181 nhận xét sản phẩm và 73 nhận xét dịch vụ, bao phủ 63/63 sản phẩm và 17/17 dịch vụ. Điểm bình quân riêng mẫu mới lần lượt là 4,41 và 4,14 trên 5.

## 3. Đối chiếu trực quan

Đơn tính theo ngày tạo. Giá trị là tổng sau giảm giá và gồm phí vận chuyển của các đơn ghi nhận. Tại thời điểm chốt có 417 đơn hoàn tất, 21 đã trả, 5 đang xử lý, 36 đã hủy và 17 thất bại. 219 đơn chỉ có sản phẩm, 162 chỉ dịch vụ và 115 đơn hỗn hợp.

| Kỳ | Tổng đơn | Đơn ghi nhận | Giá trị ghi nhận |
|---|---:|---:|---:|
| Tháng 7 | 52 | 45 | 14.767.200 đ |
| Tháng 8 | 61 | 57 | 18.762.900 đ |
| Tháng 9 | 77 | 71 | 23.027.600 đ |
| Tháng 10 | 75 | 68 | 24.739.650 đ |
| Tháng 11 | 89 | 84 | 26.756.650 đ |
| Tháng 12 | 142 | 113 | 38.534.550 đ |
| **Năm 2026** | **496** | **438** | **146.588.550 đ** |

Ngày 30/12 có 7 đơn ghi nhận, tổng 2.594.100 đ. Trong 460 đơn tạo mới có 422 đơn ghi nhận với tổng giá trị 139.963.950 đ. Các đơn trước đó còn lại tập trung trong tháng 12, cần lưu ý điều này khi giải thích tăng trưởng.

| Kênh | Đơn tạo | Đơn ghi nhận | Giá trị |
|---|---:|---:|---:|
| Google SEO | 130 | 125 | 38.138.100 đ |
| Facebook | 104 | 90 | 28.474.350 đ |
| Trực tiếp | 106 | 85 | 27.605.100 đ |
| Affiliate | 77 | 66 | 24.970.350 đ |
| TikTok | 50 | 46 | 17.290.100 đ |
| Email | 29 | 26 | 10.110.550 đ |

Theo phương thức thanh toán, 313 đơn VNPay đạt 104.804.950 đ và 125 đơn tại quầy đạt 41.783.600 đ. Google SEO dẫn đầu trong kịch bản này. Các trọng số kênh, ngày cuối tuần và tần suất quay lại được chọn trước để luyện phân tích, chưa thể dùng để quyết định chi phí tiếp thị thực tế.

## 4. Cấu trúc và kiểm tra

```mermaid
erDiagram
    USERS ||--o{ PETS : owns
    USERS ||--o{ ORDERS : places
    ORDERS ||--o{ ORDER_ITEMS : includes
    PRODUCTS ||--o{ ORDER_ITEMS : sold
    ORDERS ||--o{ BOOKINGS : reserves
    PETS ||--o{ BOOKINGS : receives
    PET_SERVICES ||--o{ BOOKINGS : supplies
    BRANCHES ||--o{ BRANCH_TIME_SLOTS : opens
    BRANCH_TIME_SLOTS ||--o{ BOOKINGS : accepts
    ORDERS ||--o{ PAYMENT_TRANSACTIONS : pays
    USERS ||--o{ REVIEWS : writes
    ORDERS o|--o{ REVIEWS : references
    PRODUCTS o|--o{ REVIEWS : rated
    PET_SERVICES o|--o{ REVIEWS : rated
    USERS o|--o{ TRACKING_EVENTS : visits
    BOOKINGS ||--o{ CARE_REMINDERS : schedules
```

1. Lịch sử 180 ngày lấy danh mục hiện có trong PostgreSQL. Mỗi khách có một hoặc hai thú cưng. Chọn sản phẩm và dịch vụ phù hợp với loài, chi nhánh và số chỗ còn lại. Có mua lặp, khách mới, đơn thất bại và hủy.
2. Tính phí giao hàng 25.000 đ khi giao tại nhà và giá trị sản phẩm dưới 499.000 đ. Đơn hỗn hợp giảm 10% hàng vật lý hoặc áp mức combo tốt hơn cho cặp hợp lệ, sau đó tính voucher. Lưu giá và tên tại lúc đặt. Tồn kho hiện tại được coi là tồn cuối kỳ, không mô phỏng chứng từ nhập kho.
3. Các giao dịch lịch sử dùng mã mô phỏng, không có callback cổng thanh toán và không đánh dấu đã xác minh chữ ký. QR lịch sử không dùng để check-in. Không phát sinh thanh toán hay gửi thư từ script.
4. Đánh giá chỉ gắn đúng khách, đúng sản phẩm hoặc dịch vụ đã hoàn tất. Hiện nhãn [Mô phỏng] và không bật huy hiệu mua thật. Giao dịch thật từ các lần thử ứng dụng vẫn đi qua quy trình của backend.
5. Chuỗi sự kiện gắn UTM, thiết bị, đối tượng và phiên. Nối purchase với đơn theo cả mã đơn/UUID và session_id. Có 4.060 phiên xem trang ở bộ mẫu mới, 680 phiên bắt đầu checkout, 422 phiên mua và 8 phiên có click nghi vấn. Đây là số đếm theo loại sự kiện trước khi lọc. Có 3.600 phiên không tạo đơn giúp mô phỏng rơi rụng qua từng bước.
6. Nhận diện dữ liệu mẫu qua hậu tố email `@demo.petcare.invalid`, tiền tố phiên `pcdemo2-`, metadata synthetic và mã đơn PCD2. Tách các bản ghi này khỏi mọi báo cáo hoạt động kinh doanh thực tế.

## 5. Chạy lại kiểm tra

Script [refresh_demo.py](../scripts/sv3/refresh_demo.py) đọc kết nối của backend từ `.env`. Từ thư mục `BE_PetCare` trên máy hiện tại có thể dùng lệnh sau để xác nhận số lượng và kiểm tra quan hệ mà không ghi dữ liệu.

```powershell
$env:PYTHONPATH = 'target/petcare-seed-libs'
python -B scripts/sv3/refresh_demo.py
```

Nếu đã dọn thư mục build, cài lại các gói trong `scripts/sv3/requirements.txt` vào môi trường Python riêng. [demo_history.py](../scripts/sv3/demo_history.py) sinh các bản ghi trong bộ nhớ. Chế độ ghi chỉ dành cho việc thay chính xác bộ SV3 cũ một lần và được bảo vệ bằng kiểm tra UUID, khóa giao dịch và bản sao lưu. Lần chạy lại sau khi nạp đã nhận diện dữ liệu v2 và không nạp trùng.

Các kiểm tra trên dữ liệu đã ghi gồm liên kết đơn, giá, lịch, quyền sở hữu thú cưng, thanh toán, sự kiện, sức chứa, hạn mức voucher, thời điểm, tài khoản và điểm đánh giá. Đã đối chiếu riêng 144 mật khẩu trong kho cục bộ với 144 bản băm BCrypt. Chưa thử đăng nhập qua trình duyệt từng tài khoản hoặc kiểm tra mọi bộ lọc Dashboard qua API.
