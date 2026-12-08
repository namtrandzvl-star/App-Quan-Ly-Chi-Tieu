# Quản lý chi tiêu Android

MVP Android tiếng Việt để ghi tiền thu, tiền chi và xem báo cáo. Ứng dụng lưu dữ liệu cục bộ trong Room, không yêu cầu tài khoản và không có quyền Internet.

## Chạy và kiểm tra

Dùng JDK 17, SDK Android 35 và Android Studio hoặc Gradle Wrapper. Thiết bị cần Android 8.0 (API 26) trở lên.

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
