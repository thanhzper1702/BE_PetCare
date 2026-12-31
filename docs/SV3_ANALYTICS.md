# Chương 6 · Dữ liệu và phân tích PetCare O2O

> Bản 340 đơn bên dưới là bộ dữ liệu cũ. PostgreSQL của nhóm đã chuyển sang [bộ thực hành 496 đơn ngày 30/12/2026](./DEMO_HISTORY_2026-12-30.md). Dùng bảng số liệu mới khi đối chiếu với Dashboard.

## 6.1 Nguồn dữ liệu và mô hình quan hệ

Danh mục sản phẩm, dịch vụ, chi nhánh, combo và voucher lấy từ PostgreSQL sau Flyway V1–V6. Dữ liệu giao dịch và hành vi mô phỏng bổ sung 180 ngày lịch sử, kết thúc vào ngày được chọn. Khi chạy mới, ngày kết thúc mặc định là hôm qua. Dữ liệu trực tiếp phát sinh từ checkout, thanh toán, thu thập sự kiện frontend và nhật ký vận hành.

```mermaid
erDiagram
    USERS ||--o{ PETS : so_huu
    USERS ||--o{ ORDERS : dat
    ORDERS ||--o{ ORDER_ITEMS : gom
    PRODUCTS ||--o{ ORDER_ITEMS : duoc_mua
    ORDERS ||--o{ BOOKINGS : gom
    PETS ||--o{ BOOKINGS : duoc_dat_lich
    BRANCHES ||--o{ BRANCH_TIME_SLOTS : cung_cap
    BRANCH_TIME_SLOTS ||--o{ BOOKINGS : nhan
    PET_SERVICES ||--o{ BOOKINGS : duoc_dat
    ORDERS ||--o{ PAYMENT_TRANSACTIONS : thanh_toan
    BOOKINGS ||--o{ CARE_REMINDERS : sinh
    USERS o|--o{ TRACKING_EVENTS : tuong_tac
    USERS o|--o{ SECURITY_AUDIT_LOGS : ghi_nhan
```

Sự kiện `purchase` khớp với mã đơn hoặc UUID của đơn và cùng `session_id`. Đây là quan hệ logic dùng khi phân tích vì sự kiện có thể xuất hiện trước khi người dùng đăng nhập và cột `tracking_events.order_id` là chuỗi. Danh mục ở bản mẫu có 44 sản phẩm, 10 dịch vụ và 4 combo. Tổng là 54 sản phẩm hoặc dịch vụ, hoặc 58 mục nếu tính combo riêng.

## 6.2 Luồng dữ liệu và ETL

```mermaid
flowchart LR
    FE["Cửa hàng và trình theo dõi sự kiện"] --> API["Spring Boot REST API"]
    API --> PG[("PostgreSQL · giao dịch, lịch hẹn, tracking, audit")]
    SEED["Python · sinh dữ liệu lịch sử cho DB demo"] --> PG
    PG --> EXTRACT["Extract · đọc dữ liệu trong kỳ"]
    EXTRACT --> TRANSFORM["Transform · chuẩn hóa UTM và đối soát đơn, phiên, lịch, log"]
    TRANSFORM --> CSV["Load · bảy CSV tổng hợp"]
    CSV --> BI["Báo cáo hoặc công cụ BI"]
    PG --> LIVE["API Analytics · số liệu trực tiếp"]
    LIVE --> ADMIN["Dashboard /admin · lọc và drill-down"]
```

ETL Python đọc một snapshot nhất quán, chuẩn hóa UTM về chữ thường, quy giá trị trống về `direct`, loại phiên nghi vấn khỏi phễu, tách giá trị đơn đã tiếp nhận với giá trị của đơn đã trả tiền hoặc đã hoàn tất, rồi tính RFM theo tập đơn trong kỳ. CLV ở đây là giá trị quan sát trong kỳ theo khách. CSV chỉ chứa tổng hợp và kích thước tập dữ liệu. Dashboard đọc API trực tiếp để giao dịch mới hiển thị sau khi tải lại trang.

Các CSV gồm `table_summary`, `distribution`, `monthly`, `heatmap`, `cross_sell`, `clv` và `funnel`. File phễu phân theo tháng, chi nhánh và UTM, kèm nhóm `ALL`. Tỷ lệ lấp đầy chia số lịch xác nhận, đã check-in hoặc hoàn tất cho tổng sức chứa của các khung giờ có dữ liệu trong kỳ. Khi lọc UTM trên dashboard, tử số là lịch thuộc kênh được chọn và mẫu số là sức chứa của chi nhánh trong kỳ. Nhật ký xác thực có phạm vi hệ thống vì bản ghi audit không lưu UTM và chi nhánh.

## 6.3 Thống kê mô tả của bản mẫu

Bảng dưới đây lấy từ ETL offline chạy với ngày kết thúc **30/11/2026**. Khoảng giao dịch là 04/06–30/11/2026. Ngày tạo hồ sơ có thể sớm hơn ngày bắt đầu giao dịch và ngày đến hạn nhắc lịch có thể muộn hơn ngày kết thúc.

| Bảng | Số dòng | Phạm vi thời gian |
| --- | ---: | --- |
| `users` | 40 | 30/04–03/06/2026 |
| `pets` | 60 | 30/04–03/06/2026 |
| `branch_time_slots` | 132 | 05/06–30/11/2026 |
| `orders` | 340 | 04/06–30/11/2026 |
| `order_items` | 445 | Theo đơn liên kết |
| `bookings` | 218 | 05/06–30/11/2026 |
| `payment_transactions` | 323 | 04/06–30/11/2026 |
| `care_reminders` | 54 | 06/07/2026–30/11/2027 theo ngày đến hạn |
| `tracking_events` | 3.486 | 04/06–30/11/2026 |
| `security_audit_logs` | 45 | 18/06–15/11/2026 |

- Đơn theo trạng thái gồm 231 hoàn tất, 48 đã trả tiền, 17 đang xử lý, 27 hủy và 17 thất bại. Theo loại có 109 đơn chỉ dịch vụ, 122 đơn chỉ sản phẩm và 109 đơn mua kèm.
- Đơn quy về chi nhánh gồm Quận 1 có 109, Phú Nhuận có 72, Thủ Đức có 57 và Cầu Giấy có 28. 74 đơn giao tận nơi chỉ có sản phẩm nên không quy về chi nhánh.
- Sáu nguồn UTM lần lượt là Google SEO 90, Facebook 85, truy cập trực tiếp 60, TikTok 56, affiliate 31 và email 18 đơn.
- Trong 1.250 phiên có `page_view`, có 566 phiên mobile, 540 phiên desktop và 144 phiên tablet. Bộ đối soát trích riêng các lượt affiliate để đo gian lận.

## 6.4 Diễn giải kết quả và đề xuất

1. **Xu hướng giao dịch.** Số đơn tăng từ 35 trong tháng 6 lên 77 trong tháng 11. Tháng 11 có 30,16 triệu đồng giá trị đơn tiếp nhận và 20,91 triệu đồng giá trị đơn đã trả tiền hoặc hoàn tất. Khi lập báo cáo dòng tiền, dùng cột giá trị đã trả tiền và theo dõi riêng 17 đơn COD đang xử lý.
2. **Giờ cao điểm.** Trong bản mẫu, Phú Nhuận lúc 15:30 tháng 10 đạt 7 lịch trên 8 chỗ, tương đương 87,5%. Khung 15:30 tại Quận 1 đạt 75% trong tháng 10. Khi có dữ liệu lịch mở bán đầy đủ, so thêm theo thứ trong tuần trước khi điều chuyển nhân sự.
3. **Cross-sell.** Giá trị đơn mua kèm trung bình khoảng 696.891₫, cao hơn khoảng 41% so với đơn chỉ sản phẩm (494.222₫). Ưu tiên thử gợi ý sản phẩm ở bước chọn dịch vụ và theo dõi thêm lợi nhuận sau chiết khấu.
4. **CLV.** Bản mẫu có 18 khách mới, 12 khách quay lại, 7 khách thân thiết và 3 VIP. Do dữ liệu quy nhiều đơn vào nhóm VIP để giữ đủ 40 khách, mức 32,65 triệu đồng/khách VIP là kết quả mô phỏng. Có thể dùng phân nhóm này để dựng chiến dịch giữ chân rồi đánh giá lại bằng dữ liệu thực.
5. **Phễu.** 1.250 → 810 → 480 → 350 → 296 phiên, tương đương **23,7%** chuyển đổi tổng. Bước từ xem chi tiết sang thêm giỏ hoặc chọn giờ mất 40,7%, cao nhất trong mẫu. Có thể thử làm rõ giá, tình trạng còn chỗ và lời kêu gọi hành động ngay trên trang chi tiết.
6. **An toàn vận hành.** Có 48 lượt affiliate nghi vấn, 20 bất thường xác thực, 17 đơn thất bại và 27 đơn hủy. Dashboard dùng số liệu này để theo dõi tỷ lệ lỗi, xem log gần đây và kiểm tra các kỳ có biến động.

## 6.5 Quy ước khi các chỉ tiêu trong phân công xung đột

- Giữ 40 khách, 340 đơn và phân bố trạng thái. Giữ ba nhóm CLV đầu theo phân công và đưa các đơn hợp lệ còn lại vào ba khách VIP.
- Giữ đủ năm bước phễu theo số phiên mục tiêu, 296 lượt mua khớp đơn và 228 click affiliate. Vì riêng năm bước đã có 3.186 bản ghi, tổng số sự kiện cao hơn mức 2.400.
- Tạo khung giờ cho lịch sử đặt thật trong bộ mô phỏng và giữ sức chứa bằng bốn. Ngưỡng sử dụng cao phụ thuộc các ngày có mở slot trong dữ liệu, từng tháng và lượng đặt thực tế.
- Đơn đã nhận gồm `PAID`, `COMPLETED` và `PROCESSING` ở bước cuối phễu. Cột doanh thu đã trả tiền của ETL dùng `PAID` và `COMPLETED`.
- Phí giao hàng lịch sử dùng quy tắc mẫu trong file phân công. Checkout trực tiếp dùng biểu phí của phiên bản backend đang chạy.
- Tài khoản mô phỏng vô hiệu hóa đăng nhập và email, dùng miền dành riêng `.invalid`. QR lịch sử chỉ dùng để hiển thị dữ liệu mô phỏng. Khi demo check-in, tạo lịch thật từ giao diện. Seed không sửa kho, voucher, đánh giá hay tài khoản demo gốc.

## 6.6 Chạy và nghiệm thu

Chạy từ thư mục `BE_PetCare`. Xem số lượng và xuất CSV với danh mục lấy từ migration cục bộ.

```bash
python3 scripts/sv3/seed_history.py --end 2026-11-30
python3 scripts/sv3/export_analytics.py --preview --end 2026-11-30 --output /tmp/petcare-sv3-preview
```

Dùng cơ sở dữ liệu demo riêng đã áp dụng Flyway, chẳng hạn một database PostgreSQL cục bộ hoặc một nhánh Neon dùng để demo. Cấu hình biến môi trường `PETCARE_SV3_DATABASE_URL` bằng chuỗi kết nối PostgreSQL của môi trường đó. Với Neon, giữ tham số `sslmode=require` trong chuỗi kết nối. Chạy seed và ETL từ môi trường Python đã cài `requirements.txt`.

```bash
python3 -m pip install -r scripts/sv3/requirements.txt
python3 scripts/sv3/seed_history.py --apply
python3 scripts/sv3/export_analytics.py --output /tmp/petcare-sv3-bi
```

Seed dùng một giao dịch và khóa riêng cho lần chạy. Chạy lại trên cùng cơ sở dữ liệu sẽ giữ nguyên bộ seed đã nạp. Muốn đổi mốc lịch sử, dùng một database demo mới. Bộ nạp giữ những slot lịch sử đã tồn tại và chỉ tăng sức chứa đã dùng nếu lịch mô phỏng mới còn chỗ. Trang quản trị cũng có thao tác xóa log tracking, nên demo và chạy kiểm thử trên các database riêng.

1. Chạy `mvn clean test` với profile kiểm thử hiện có. Script Python chạy ngoài bộ test và ngoài Flyway.
2. Kết nối frontend với backend bằng `VITE_USE_MOCK=false`. Vào `/admin` chọn 6 tháng và kiểm tra biểu đồ phễu với bộ lọc mặc định. Với database demo sạch, kỳ 180 ngày đầy đủ phải khớp dãy 1.250 → 810 → 480 → 350 → 296.
3. Đổi kỳ 30/90 ngày, chọn tháng, kênh và chi nhánh. Kiểm tra tooltip của heatmap và biểu đồ sẵn có, năm mức phễu, tỷ lệ rời bỏ và xuất CSV. Với bộ lọc trống, phễu trả năm giá trị 0 và giao diện hiển thị trạng thái chưa có dữ liệu.
4. Dùng một phiên cửa hàng mới, xem trang chi tiết sản phẩm, thêm vào giỏ, bắt đầu thanh toán và chọn COD. Sau khi trang kết quả đã gửi tracking, tải lại dashboard và kiểm tra số đơn, doanh thu và phễu với bộ lọc bao gồm phiên vừa tạo.
5. Đối soát PostgreSQL qua truy vấn bên dưới với database demo sạch.

```sql
SELECT status, COUNT(*) FROM orders
WHERE order_code ~ '^PC7[0-9]{5}$' GROUP BY status ORDER BY status;

SELECT COUNT(*) AS oversold_slots FROM branch_time_slots
WHERE booked_count > max_capacity;

SELECT COUNT(*) AS invalid_order_totals FROM orders
WHERE order_code ~ '^PC7[0-9]{5}$'
  AND total_amount <> subtotal - discount_amount + shipping_fee;

SELECT COUNT(*) AS unmatched_seed_purchases
FROM tracking_events e
LEFT JOIN orders o ON e.order_id = o.id::text AND e.session_id = o.session_id
WHERE e.event_id LIKE 'sv3-%' AND e.event_name = 'purchase'
  AND (o.id IS NULL OR o.status NOT IN ('PAID', 'COMPLETED', 'PROCESSING'));
```
