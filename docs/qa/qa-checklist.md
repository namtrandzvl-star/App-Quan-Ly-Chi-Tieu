# Checklist QA — Quản lý chi tiêu Android

Tài liệu kiểm thử thủ công cho MVP tiếng Việt. Dữ liệu dùng trong mọi ca dưới đây lấy từ
`docs/qa/transactions-fixture.json` và **hoàn toàn là dữ liệu tổng hợp** — không dùng dữ liệu
người dùng thật, không dùng sao kê hay thông báo ngân hàng thật.

## Quy tắc chung cần đối chiếu

- Múi giờ **Asia/Ho_Chi_Minh** (UTC+07:00). Kỳ báo cáo dùng `[from, toExclusive)`: giao dịch
  đúng thời điểm bắt đầu được tính, giao dịch đúng thời điểm kết thúc không được tính.
- Tuần bắt đầu từ **thứ Hai**. Tháng là tháng dương lịch.
- Tổng chỉ tính giao dịch **thu/chi đã xác nhận (confirmed)**. Giao dịch **chuyển nội bộ
  (transfer)** và giao dịch **chờ duyệt (pending)** không cộng vào tổng thu, tổng chi hay
  chênh lệch, dù vẫn xuất hiện trong lịch sử và bộ lọc tương ứng.
- Chênh lệch = tổng thu − tổng chi.
- Lọc nhiều tag: giao dịch khớp ít nhất một tag là được chọn, và mỗi giao dịch chỉ được
  tính **đúng một lần** dù khớp nhiều tag.
- Hai giao dịch cùng số tiền nhưng khác ID là hai giao dịch riêng, đều được tính.

## Điều kiện chuẩn bị

- **QA-01 và QA-02 — dữ liệu cô lập:** chạy hai ca này trên dữ liệu cô lập, không nạp toàn
  bộ fixture. Chỉ nạp đúng các giao dịch ghi trong phần Chuẩn bị của từng ca, để tổng hiển
  thị chỉ phản ánh các giao dịch đó.
- **QA-02:** nạp trước tx-005 (chi 50.000 ₫) và tx-006 (chi 250.000 ₫) rồi mới nhập tx-017;
  tổng chi khi đó là 300.000 ₫ thì chênh lệch ngày 01/12 mới là 1.700.000 ₫.
- **QA-03 đến QA-15 — khôi phục fixture gốc trước mỗi ca:** trước khi chạy từng ca, khôi
  phục lại toàn bộ fixture gốc (17 giao dịch). Việc đổi tag ở QA-04 hay xóa toàn bộ dữ liệu
  ở QA-14 không được ảnh hưởng đến ca chạy sau.

## Danh mục mẫu

| Danh mục | Dùng cho |
| --- | --- |
| Ăn uống | Ăn sáng, cơm tối, cà phê |
| Đi lại | Xe ôm, xăng xe |
| Mua sắm | Văn phòng phẩm, mua sắm cuối năm |
| Hóa đơn | Tiền điện, tiền nước |
| Sức khỏe | Khám sức khỏe định kỳ |
| Giải trí | Xem phim |
| Thu nhập | Lương, thưởng, bán đồ cũ |
| Chuyển nội bộ | Chuyển sang tài khoản tiết kiệm |
| Chưa phân loại | Khoản chưa rõ, cần xem lại trước khi phân loại |

## Tag mẫu

`Công việc`, `Cà phê`, `Ăn sáng`, `Gia đình`, `Bạn bè`, `Tiết kiệm`, `Lương`,
`Thưởng`, `Điện nước`, `Khám định kỳ`, `Cần xem lại`, `Tết`, `Bán đồ cũ`.

## Tổng mong đợi để đối chiếu

Lấy từ `expectedReports` trong fixture (đã tự tính lại độc lập từ `transactions`):

| Ca | Kỳ | Tổng thu | Tổng chi | Chênh lệch |
| --- | --- | --- | --- | --- |
| Ngày 01/12/2026 | 01/12 → 02/12 | 2.000.000 ₫ | 300.000 ₫ | 1.700.000 ₫ |
| Tuần 30/11–06/12/2026 (bắt đầu thứ Hai) | 30/11 → 07/12 | 4.000.000 ₫ | 1.354.000 ₫ | 2.646.000 ₫ |
| Tháng 12/2026 | 01/12 → 01/01/2027 | 2.000.000 ₫ | 1.159.000 ₫ | 841.000 ₫ |
| Kết quả rỗng — ngày 20/12/2026 | 20/12 → 21/12 | 0 ₫ | 0 ₫ | 0 ₫ |
| Lọc nhiều tag Cà phê + Ăn sáng, tuần 30/11–06/12 | 30/11 → 07/12 | 0 ₫ | 75.000 ₫ | −75.000 ₫ |
| Ngày 30/11/2026 (mốc ngày và tháng) | 30/11 → 01/12 | 2.000.000 ₫ | 425.000 ₫ | 1.575.000 ₫ |
| Tháng 11/2026 | 01/11 → 01/12 | 2.000.000 ₫ | 545.000 ₫ | 1.455.000 ₫ |
| Lọc loại Chi, tuần 30/11–06/12 | 30/11 → 07/12 | 0 ₫ | 1.354.000 ₫ | −1.354.000 ₫ |
| Lọc loại Chuyển nội bộ, ngày 01/12/2026 | 01/12 → 02/12 | 0 ₫ | 0 ₫ | 0 ₫ |

## Ca kiểm tra

### QA-01 — Nhập tay một giao dịch chi

- **Chuẩn bị:** Dùng dữ liệu cô lập, chỉ nhập giao dịch trong ca này.
- **Thao tác:** Thêm giao dịch chi 75.000 ₫, danh mục “Ăn uống”, nhập đủ 3 tag “Công việc”,
  “Cà phê”, “Ăn sáng”, ngày 30/11/2026 lúc 00:05 (theo mẫu tx-002).
- **Kết quả mong đợi:** Giao dịch lưu được và xuất hiện trong danh sách ngày 30/11; tổng chi
  ngày 30/11 là 75.000 ₫; số tiền hiển thị dạng 75.000 ₫.

### QA-02 — Nhập tay một giao dịch thu

- **Chuẩn bị:** Dùng dữ liệu cô lập. Nạp trước tx-005 (chi 50.000 ₫) và tx-006
  (chi 250.000 ₫) rồi mới nhập tx-017.
- **Thao tác:** Thêm giao dịch thu 2.000.000 ₫, danh mục “Thu nhập”, ngày 01/12/2026
  (theo mẫu tx-017).
- **Kết quả mong đợi:** Giao dịch lưu được; tổng thu ngày 01/12 là 2.000.000 ₫ và chênh lệch
  ngày là 1.700.000 ₫.

### QA-03 — Đổi danh mục của giao dịch chưa phân loại

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Mở giao dịch 99.000 ₫ ngày 03/12/2026 đang ở “Chưa phân loại” (tx-010),
  đổi danh mục sang “Ăn uống” rồi lưu.
- **Kết quả mong đợi:** Giao dịch hiển thị danh mục mới; tổng chi ngày 03/12 và tháng 12
  không đổi (vẫn 99.000 ₫ trong tổng chi tháng); mục “Chưa phân loại” không còn giao dịch này.

### QA-04 — Giao dịch nhiều tag

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Mở giao dịch tx-002 (75.000 ₫, tag “Công việc”, “Cà phê”, “Ăn sáng”),
  kiểm tra danh sách tag rồi sửa tag: bỏ “Ăn sáng”, thêm “Gia đình”.
- **Kết quả mong đợi:** Cả ba tag ban đầu đều hiển thị; sau khi sửa chỉ còn “Công việc”,
  “Cà phê”, “Gia đình”; tổng chi không đổi.

### QA-05 — Lọc nhiều tag chỉ tính một lần

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Trong tuần 30/11–06/12/2026, lọc tag “Cà phê” và “Ăn sáng” cùng lúc.
- **Kết quả mong đợi:** Chỉ một giao dịch tx-002 xuất hiện; tổng chi của kết quả lọc là
  75.000 ₫ (không phải 150.000 ₫).

### QA-06 — Lọc theo loại giao dịch

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Trong tuần 30/11–06/12/2026, lần lượt lọc loại Thu, Chi, Chuyển nội bộ.
- **Kết quả mong đợi:** Lọc Thu hiển thị các khoản thu đã xác nhận tx-003 và tx-017
  (tổng thu 4.000.000 ₫); khoản thu chờ duyệt tx-011 (300.000 ₫) vẫn hiển thị trong danh
  sách với chỉ báo chờ duyệt riêng nhưng không cộng vào tổng. Lọc Chi hiển thị 8 giao dịch
  chi đã xác nhận tx-002, tx-004, tx-005, tx-006, tx-007, tx-010, tx-012, tx-013
  (tổng chi 1.354.000 ₫); khoản chi chờ duyệt tx-009 (180.000 ₫) vẫn hiển thị với chỉ báo
  chờ duyệt riêng nhưng không cộng vào tổng. Lọc Chuyển nội bộ thấy tx-008 (500.000 ₫)
  nhưng tổng thu/chi/chênh lệch đều bằng 0.

### QA-07 — Lọc theo kỳ ngày, tuần, tháng

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Xem lần lượt ngày 01/12/2026, tuần 30/11–06/12/2026 và tháng 12/2026.
- **Kết quả mong đợi:** Tổng thu/chi/chênh lệch khớp bảng “Tổng mong đợi” ở trên:
  ngày 2.000.000 / 300.000 / 1.700.000 ₫; tuần 4.000.000 / 1.354.000 / 2.646.000 ₫;
  tháng 2.000.000 / 1.159.000 / 841.000 ₫.

### QA-08 — Mốc qua ngày và qua tháng

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** So sánh ngày 30/11 với ngày 01/12, và tháng 11 với tháng 12.
- **Kết quả mong đợi:** tx-004 (350.000 ₫, 30/11 lúc 23:58) thuộc ngày 30/11 và tháng 11,
  không thuộc ngày 01/12 hay tháng 12; tx-005 (50.000 ₫, 01/12 lúc 00:02) thuộc ngày
  01/12 và tháng 12, không thuộc tháng 11. Tổng tháng 11 là 2.000.000 / 545.000 /
  1.455.000 ₫.

### QA-09 — Mốc đầu tuần (thứ Hai) và cuối tuần

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Xem tuần 30/11–06/12/2026, kiểm tra giao dịch đầu tuần và cuối tuần.
- **Kết quả mong đợi:** tx-002 (30/11 lúc 00:05, thứ Hai) thuộc tuần này; tx-013
  (06/12 lúc 23:59, Chủ nhật) vẫn thuộc tuần này; tx-014 (07/12 lúc 00:01, thứ Hai tuần
  sau) không thuộc tuần này mà thuộc tuần sau; tx-001 (29/11, Chủ nhật tuần trước) không
  thuộc tuần này.

### QA-10 — Mốc cuối tháng và đầu năm

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Xem tháng 12/2026, kiểm tra giao dịch cuối tháng và đầu tháng sau.
- **Kết quả mong đợi:** tx-015 (150.000 ₫, 31/12 lúc 23:55) thuộc tháng 12; tx-016
  (1.000.000 ₫, 01/01/2027 lúc 00:05) không thuộc tháng 12.

### QA-11 — Hai khoản cùng số tiền

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Tìm các khoản 250.000 ₫ trong tháng 12 (tx-006 ngày 01/12 và tx-007
  ngày 02/12) và các khoản thu 2.000.000 ₫ (tx-003 ngày 30/11 và tx-017 ngày 01/12).
- **Kết quả mong đợi:** Cả hai khoản 250.000 ₫ đều xuất hiện riêng và đều được tính
  (tổng 500.000 ₫); cả hai khoản thu 2.000.000 ₫ đều được tính. App không tự gộp hay
  loại trùng khi chưa có mã giao dịch để xác định trùng lặp.

### QA-12 — Giao dịch chờ duyệt nằm ngoài tổng

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Xem tuần 30/11–06/12/2026, tìm tx-009 (chi 180.000 ₫, chờ duyệt) và
  tx-011 (thu 300.000 ₫, chờ duyệt).
- **Kết quả mong đợi:** Hai giao dịch này có chỉ báo “chờ duyệt”/“cần xem lại” riêng và
  **không** cộng vào tổng tuần (tổng tuần vẫn là thu 4.000.000 ₫, chi 1.354.000 ₫).
  Sau khi duyệt tx-009, tổng chi tuần tăng thêm 180.000 ₫ thành 1.534.000 ₫.

### QA-13 — Chuyển nội bộ chỉ xuất hiện trong lịch sử

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Xem ngày 01/12/2026 và tháng 12/2026, tìm tx-008 (chuyển 500.000 ₫).
- **Kết quả mong đợi:** tx-008 xuất hiện trong lịch sử giao dịch và khi lọc loại Chuyển nội
  bộ; tổng thu, tổng chi và chênh lệch của ngày và tháng không thay đổi vì khoản này.

### QA-14 — Dữ liệu trống

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Xem ngày 20/12/2026 (không có giao dịch nào trong fixture). Sau đó xóa
  toàn bộ dữ liệu test (có xác nhận) và mở lại màn hình Tổng quan.
- **Kết quả mong đợi:** Ngày 20/12 hiển thị tổng 0 ₫ và trạng thái trống, không hiển thị số
  liệu của ngày khác. Sau khi xóa, Tổng quan hiển thị trạng thái trống, tổng bằng 0,
  không còn giao dịch nào.

### QA-15 — Đối chiếu tổng từ fixture

- **Chuẩn bị:** Khôi phục fixture gốc trước khi chạy ca này.

- **Thao tác:** Nhập toàn bộ 17 giao dịch trong fixture vào bản test, rồi đối chiếu từng ca
  trong `expectedReports` (ngày, tuần, tháng, kết quả rỗng, lọc nhiều tag, lọc theo loại).
- **Kết quả mong đợi:** Cả 9 ca đều khớp đúng tổng thu, tổng chi, chênh lệch và danh sách ID
  được tính (`countedIds`) trong file fixture.

## Ghi chú

- Mọi số tiền trong checklist đều là VND, số nguyên, không có phần thập phân.
- Nếu một ca không khớp, ghi lại: mã ca, kỳ/bộ lọc đang xem, số app hiển thị, số mong đợi
  trong fixture và ID giao dịch liên quan, rồi gửi lại cho Muse để cập nhật cùng nhánh.
