# Quản lý chi tiêu Android

MVP Android tiếng Việt để ghi tiền thu, tiền chi và xem báo cáo. Ứng dụng lưu dữ liệu cục bộ trong Room, không yêu cầu tài khoản và không có quyền Internet.

## Chạy và kiểm tra

Dùng JDK 17, Android SDK 35, NDK 28.2.13676358 và Rust stable (cài bằng rustup). App hỗ trợ từ Android 8.0 (API 26). Gradle gọi Cargo để build thư viện nhập sao kê cho Android và cho JVM test trên máy phát triển.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android
sdkmanager "ndk;28.2.13676358"
cargo test --locked --manifest-path statement-core/Cargo.toml
```

Trên Windows, Cargo cần toolchain host có linker hoạt động. Có thể dùng stable GNU hoặc stable MSVC với Visual Studio Build Tools.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

APK nằm ở `app/build/outputs/apk/debug/app-debug.apk`. Mở ứng dụng và dùng nút `+` để nhập giao dịch. Báo cáo dùng múi giờ Việt Nam, tuần bắt đầu thứ Hai và loại chuyển nội bộ cùng giao dịch chờ duyệt khỏi tổng. Chọn kỳ ngày, tuần, tháng, năm hoặc khoảng ngày. Chạm mục trong biểu đồ để xem các khoản chi liên quan. Thanh tab chỉ hiện biểu tượng, với hiệu ứng phóng to tab đang mở. Lịch tháng dùng để chọn ngày giao dịch hoặc khoảng ngày lọc báo cáo. Giao diện mặc định vàng cam. Chênh lệch hiển thị dấu + hoặc -. Mũi tên xanh lá đánh dấu tiền nhận vào, mũi tên đỏ đánh dấu tiền trả ra. Giao dịch chuyển nội bộ cũ được giữ trong dữ liệu cục bộ và ẩn khỏi danh sách Thu, Chi.

## Nhập từ thông báo

Vào **Cài đặt → Mở cài đặt quyền Android**, bật quyền cho **Nhập giao dịch ngân hàng**, rồi bật từng nguồn. Tắt từng nguồn trong ứng dụng hoặc thu hồi quyền trong Android để dừng nhập. Giao dịch đã nhận được đưa vào **Cần xem lại**. Sau khi bạn xác nhận, chúng mới đi vào báo cáo.

| Nguồn | Trạng thái MVP |
| --- | --- |
| MB Bank (`com.mbmobile`) | Thử nghiệm bằng mẫu tổng hợp, chưa xác minh thông báo thật |
| VCB Digibank (`com.VCB`) | Thử nghiệm bằng mẫu tổng hợp, chưa xác minh thông báo thật |
| Nhập tay | Thu và chi |
| Thông báo mẫu | Bản debug phát thông báo Android để kiểm thử listener và luồng duyệt |

Bộ nhận dạng chỉ xử lý thông báo VND có chiều giao dịch rõ từ nguồn được bật. Android có thể che hoặc không chuyển tiếp nội dung. Dữ liệu được chuẩn hóa trên máy, ứng dụng không lưu nội dung thông báo gốc. Có thể xóa dữ liệu trong Cài đặt.

## QA

[Dữ liệu tổng hợp](docs/qa/transactions-fixture.json) và [checklist](docs/qa/qa-checklist.md) do Muse chuẩn bị và đã được Codex rà soát. Kiểm thử JVM dùng dữ liệu này để đối chiếu toàn bộ 9 báo cáo mong đợi. Thiết kế và phân công gốc ở [PROMPT-ANDROID.md](PROMPT-ANDROID.md).

## Kiểm thử Android độc lập

Gradle quản lý thiết bị Pixel 6 chạy API 34. Workflow Android QA chạy các ca kiểm thử trên Ubuntu với KVM. Trên máy đã thiết lập Android SDK và bộ tăng tốc, chạy:

    .\gradlew.bat :app:pixelApi34DebugAndroidTest

## Xác minh APK cập nhật

Giữ APK đang dùng làm bản đối chiếu trước khi build. Lệnh dưới đây xác minh chữ ký, application ID và versionCode:

    .\gradlew.bat :app:verifyDebugUpdate '-PpreviousApk=C:/duong-dan/app-cu.apk'

Để cài đè, máy xây dựng cần đúng keystore đã ký APK cũ. Lưu keystore riêng ngoài kho mã nguồn.

## Bản Android viết lại bằng Rust

Module `:rust-app` dùng Rust cho nghiệp vụ và SQLite, Slint cho giao diện và Java cho các điểm kết nối với Android. Module `:app` là bản Compose dùng để đối chiếu.

- Android SDK 35, Android NDK 30.0.16248370, JDK 17 và Rust stable. Khi build trên Windows cần toolchain C tương thích với Rust host để biên dịch SQLite và công cụ sinh mã.
- Build thử song song với app hiện có bằng `gradlew :rust-app:assembleDebug -PrustPreview=true`. Bản thử có mã `vn.namtran.chitieu.preview` và thư mục dữ liệu riêng.
- Build cùng mã ứng dụng bằng `gradlew :rust-app:assembleDebug`. APK debug sử dụng khóa debug của môi trường build.
- Chạy kiểm thử Rust bằng `cargo test --locked --no-default-features --manifest-path rust-app/native/Cargo.toml`.

### Kiểm tra cập nhật Preview trên Android

Job Android QA chạy smoke test của Rust trên emulator API 35. Chạy cùng kịch bản khi APK ứng dụng và APK instrumentation đã được build với `-PrustPreview=true` và thiết bị thử đã kết nối.

```sh
bash scripts/check-rust-smoke.sh
python scripts/verify-rust-preview-update.py --serial SERIAL old-preview.apk new-preview.apk new-preview-test.apk
```

Kịch bản cập nhật mặc định dùng thiết bị ARM64. Dùng `--abi x86_64` để kiểm tra trên emulator x86_64. Cả hai APK Preview phải có cùng chữ ký và mã phiên bản tăng dần. Kịch bản tạo một giao dịch và một bản sao lưu mẫu, xác minh chúng còn nguyên sau khi cài đè, rồi dọn dữ liệu thử.

### Kiểm tra xác nhận có lọc và thanh toán đúng kỳ

Sau khi cài APK Preview và APK instrumentation trên thiết bị thử, tạo dữ liệu thử bằng lệnh sau.

```sh
adb shell am instrument -w -e finance_phase prepare vn.namtran.chitieu.preview.test/vn.namtran.chitieu.RustSmokeInstrumentation
```

1. Mở **Giao dịch → Cần xem lại**, tìm `QA215MATCH`, rồi xác nhận kết quả đang xem. Hộp thoại phải hiển thị 1 giao dịch.
2. Mở **Cài đặt → Hóa đơn định kỳ → QA215BILL**. Chọn thanh toán kỳ **2020-02-29**.
3. Chạy pha `verify` để kiểm tra giao dịch ẩn vẫn chờ duyệt, hóa đơn được thanh toán đúng kỳ và lịch tương lai giữ nguyên. Pha thành công sẽ dọn dữ liệu thử. Dùng pha `cleanup` nếu dừng giữa chừng.

```sh
adb shell am instrument -w -e finance_phase verify vn.namtran.chitieu.preview.test/vn.namtran.chitieu.RustSmokeInstrumentation
```
