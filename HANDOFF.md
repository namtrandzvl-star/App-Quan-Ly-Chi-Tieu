# Bàn giao app Quản lý chi tiêu

## Bản 0.2.15

- Thông báo rà soát tự dọn khi hết giao dịch cần xem lại. Tắt thông báo nổi sẽ dọn các thông báo tính năng. Receiver đọc tùy chọn từ bản cũ trước khi quyết định gửi.
- Trình chọn tệp giữ yêu cầu khi Android tạo lại Activity. Tệp xuất dùng vùng tạm riêng và được dọn sau khi hoàn thành hoặc hủy.
- Android QA có job smoke test Rust chạy trên emulator Android 15. CI chỉ dùng gói Preview. Kịch bản tài chính và kịch bản cập nhật Preview được mô tả trong README.

### Kết quả kiểm tra

- APK 0.2.15 được dựng và qua lint từ snapshot Git sạch đã stage. Gói có ARM64 và x86_64, dùng cùng chứng thư với 0.2.14. APK và bằng chứng nằm trong `rust-app/build/verified/`.
- 17 bài kiểm thử Rust và kiểm thử JVM, lint của bản Compose đã qua.
- Smoke test Android trên MuMu đạt cho nhận thông báo, đọc lại sau kết nối, loại trùng và OTP, ba kênh thông báo và phục hồi thông tin trình chọn tệp.
- Cài đè Preview từ mã phiên bản 20 lên 21 trên MuMu x86_64 giữ nguyên giao dịch chia khoản và bản sao lưu mẫu.
- Đã thu hồi tiến trình hai lần khi trình chọn thực tế đang mở. Xuất ra được JSON hợp lệ và dọn tệp tạm. Mở lại bản sao lưu đến bước xem trước khôi phục.
- Đã xác nhận qua giao diện MuMu rằng tìm `QA215MATCH` chỉ duyệt đúng một giao dịch, giao dịch bị ẩn vẫn chờ, kỳ hóa đơn 2020-02-29 được thanh toán và lịch 2099-01-31 giữ nguyên. Fixture xác minh đã dọn dữ liệu thử.

### Việc còn mở

- Chạy kịch bản cài đè trên thiết bị dùng ARM64 nguyên bản. MuMu hiện báo ABI chính là x86_64.
- Kiểm tra kết quả GitHub Actions sau lần đẩy tiếp theo. Luồng UI tài chính hiện gồm fixture xác minh SQLite và thao tác giao diện theo README.
- Rà việc hủy nhắc hóa đơn riêng khi xử lý hết hóa đơn đang chờ. Rà bộ nhớ chống trùng khi ngân hàng tái sử dụng ID thông báo sau khi listener mất kết nối.
- Tăng độ bền của kết quả chọn tệp khi Activity đóng đúng lúc cầu nối đã nhận kết quả nhưng Slint chưa xử lý. Các ca thu hồi tiến trình trong lúc trình chọn đang mở đã qua trên MuMu.

## Bản 0.2.13

Mã nguồn đang làm nằm trong `rust-app`. Bản cài kiểm thử trên MuMu Android 15 dùng gói `vn.namtran.chitieu.preview`. Gói phân phối dùng `vn.namtran.chitieu`, mã phiên bản 19. Mọi thay đổi nghiệp vụ trong lượt này giữ nguyên cấu trúc SQLite.

| Luồng | Hành vi hiện tại |
| --- | --- |
| Xác nhận giao dịch | Áp dụng tìm kiếm và bộ lọc danh mục, nguồn, tag, từ ngày và đến ngày vào Cần xem lại. Khi mở hộp xác nhận, lưu danh sách ID đang xem và hiển thị số lượng. Với thao tác xác nhận mục đánh dấu, lấy giao của danh sách đánh dấu và danh sách đang xem. |
| Hóa đơn định kỳ | Hiển thị nút thanh toán theo từng kỳ đã phát sinh và còn chờ. Cập nhật đúng kỳ trong sổ giao dịch. Nếu ngày đến hạn và chu kỳ giữ nguyên, lưu chỉnh sửa với mốc ngày lặp cũ. |
| Ngân sách, quy tắc phân loại | Ghi nhận khóa gốc khi sửa. Cập nhật nguyên tử và báo trùng nếu khóa đích đã tồn tại. |
| Khoản chia | Dùng chung mức 2–12 phần khi có phân bổ. Áp dụng giới hạn trong trình sửa, xem trước sao kê và SQLite. |

Các điểm vào chính nằm trong `rust-app/native/src/controller.rs`, `rust-app/native/src/store.rs` và `rust-app/native/src/finance.rs`.

## Kiểm tra bàn giao

- APK đã xác minh ở `rust-app/build/verified/chitieu-rust-0.2.13.apk`. Android lint qua. Gói gồm ARM64 và x86_64, đạt kiểm tra zipalign và dùng cùng chứng thư với 0.2.12.
- Rust app có 15 bài kiểm thử đạt, trong đó có hồi quy cho phạm vi xác nhận, kỳ hóa đơn, mốc cuối tháng, đổi khóa và số phần phân bổ.
- Statement core có 3 bài kiểm thử đạt.
- Trên MuMu, tìm `28543` trong Cần xem lại, mở xác nhận và quan sát hộp thoại báo đúng 2 kết quả. Đóng hộp thoại để giữ dữ liệu mẫu. Ảnh lưu tại `rust-app/build/verified/qa-0.2.13-xac-nhan.png`.
- Cài đặt thử trên MuMu dùng APK preview x86_64. Hai luồng ghi thật được kiểm thử ở lớp SQLite bằng cơ sở dữ liệu tạm.

```sh
cargo test --locked --no-default-features --manifest-path rust-app/native/Cargo.toml
cargo test --locked --manifest-path statement-core/Cargo.toml
./gradlew :rust-app:lintDebug :rust-app:assembleDebug
```

## Việc nên làm ở lượt tiếp theo

1. Đưa `rust-app/` và `statement-core/` vào Git cùng các cấu hình nguồn liên quan. Chạy dựng từ checkout sạch. Khi bàn giao, hai thư mục nguồn vẫn hiện là untracked trên checkout hiện tại. Rà các thay đổi Kotlin và cấu hình đang có trước khi gom commit.
2. Nối `RustSmokeInstrumentation` vào CI cho APK preview. Thêm kịch bản giao diện xác nhận có lọc và thanh toán kỳ định kỳ trên emulator với dữ liệu tạm, có dọn dữ liệu sau mỗi lần chạy.
3. Hủy thông báo rà soát khi hàng đợi về 0 hoặc khi người dùng tắt thông báo nổi. Dùng chung bước đọc tùy chọn cũ cho Activity và receiver, để quy tắc tắt thông báo có hiệu lực ngay sau khi cập nhật.
4. Lưu trạng thái trình chọn tệp để khôi phục thao tác nhập hoặc xuất nếu Android thu hồi tiến trình. Bổ sung ca kiểm thử quy trình cập nhật APK trên thiết bị ARM64 với dữ liệu sao lưu mẫu.

Khi chuẩn bị APK cập nhật, đối chiếu mã gói, mã phiên bản và chứng thư với APK đang phân phối. Tiếp tục dùng biến thể preview trên MuMu để tránh cài vào gói chính.
