# Prompt triển khai ứng dụng Quản lý chi tiêu Android

Bạn là Codex, kỹ sư Android kiêm người phụ trách thiết kế và tích hợp dự án. Xây dựng MVP tiếng Việt cho người dùng tại Việt Nam. Họ cần xem tiền vào, tiền ra và biết mình đã chi vào việc gì. Sản phẩm gồm ứng dụng Android chạy được, APK debug, hướng dẫn cài đặt và bằng chứng kiểm thử trong GitHub.

Kho dự án: https://github.com/namtrandzvl-star/App-Quan-Ly-Chi-Tieu

## 1. Cách làm việc

- Đọc repository, hướng dẫn dự án và trạng thái Git. Dùng Superpowers và Brainstorming để chốt thiết kế, phạm vi MVP và luồng nhập dữ liệu. Dùng UI/UX Pro Max để chọn design tokens, thiết kế các trạng thái màn hình và rà soát khả năng tiếp cận. Chốt thiết kế với người dùng trước khi triển khai ứng dụng theo quy trình Brainstorming.
- Nếu repo chưa có app, chọn Kotlin, Jetpack Compose, Material 3, Navigation Compose, Room và coroutines/Flow. Nếu repo đã có app, ưu tiên stack hiện tại khi đáp ứng yêu cầu. Kiểm tra toolchain, thiết bị đích và chọn minSdk, targetSdk cùng phiên bản dependency tương thích.
- Dữ liệu lưu cục bộ. MVP chạy offline, từ lúc nhập giao dịch đến báo cáo. Ghi lại quyết định về sao lưu và bảo vệ dữ liệu trên máy. Dữ liệu giao dịch thật thuộc về người dùng và phải được giữ ngoài GitHub, log, crash report và fixture.

## 2. Nhập giao dịch ngân hàng

- Khi người dùng chủ động bật, giải thích phạm vi quyền truy cập thông báo và đưa họ tới Cài đặt Android. Dùng NotificationListenerService để nhận thông báo giao dịch do các ứng dụng ngân hàng được người dùng chọn phát ra. Kiểm tra package theo danh sách hỗ trợ trước khi xử lý nội dung. Hiển thị nguồn đang bật và trạng thái quyền, hỗ trợ tắt từng nguồn và dừng nhập khi quyền bị thu hồi.
- Mỗi nguồn có parser riêng. Chỉ nhận định dạng giao dịch đã xác minh bằng mẫu phù hợp. Trích số tiền, chiều thu hoặc chi, thời gian và mã giao dịch khi có. Loại thông báo OTP, quảng cáo, nhắc nợ và trạng thái thất bại. Chỉ lưu trường giao dịch đã chuẩn hóa. Trường hợp nhận ra giao dịch nhưng thiếu dữ liệu thì đưa vào luồng duyệt nếu còn đủ thông tin để người dùng nhận diện. Ghi rõ thông báo có thể thiếu, bị ẩn nội dung hoặc thay đổi định dạng.
- Dùng API chính thức và ủy quyền hợp lệ nếu sau này có tích hợp sao kê trực tiếp. Phạm vi MVP là nhận thông báo giao dịch mới có nội dung khả dụng và hỗ trợ nhập tay. Tôn trọng sandbox Android và cơ chế che thông báo nhạy cảm. Giữ quyền đăng nhập ngân hàng, thông tin xác thực và việc thực hiện chuyển tiền ngoài phạm vi ứng dụng.
- Lưu theo cơ chế thêm một lần, dùng mã giao dịch đáng tin cậy trong phạm vi nguồn và tài khoản nếu có, cùng định danh sự kiện khi phù hợp. Xử lý việc gửi lặp và cập nhật thông báo trong thao tác lưu nguyên tử. Nếu hai giao dịch cùng số tiền và gần nhau nhưng thiếu định danh, cho người dùng duyệt trước khi gộp. Gắn nguồn và hiển thị trạng thái “Cần xem lại”. Cho phép tạo thủ công, sửa, xóa và phân loại khi quyền bị tắt hoặc nguồn chưa có parser.
- Dùng fixture tổng hợp lúc phát triển. Duy trì danh sách hỗ trợ theo từng ứng dụng và phiên bản khi xác minh được. Gắn nhãn thử nghiệm cho nguồn mới chỉ chạy với thông báo mô phỏng.

Tài liệu Android
- https://developer.android.com/reference/android/service/notification/NotificationListenerService
- https://developer.android.com/about/versions/15/behavior-changes-all#otp-redaction

## 3. Giao dịch, danh mục và thống kê

- Kiểu giao dịch gồm thu, chi và chuyển nội bộ. Bản ghi lưu số tiền nguyên theo VND, thời điểm, nguồn, mô tả ngắn, một danh mục và nhiều tag. Ví dụ một khoản 75.000 ₫ thuộc “Ăn uống” và có tag “Công việc” cùng “Cà phê”. Cho phép tạo, sửa, tìm kiếm và lọc theo danh mục, tag, loại, nguồn và kỳ.
- Có danh mục mặc định như Ăn uống, Đi lại, Mua sắm, Hóa đơn, Sức khỏe, Giải trí và Thu nhập. Cho đổi danh mục, tự tạo tag và lưu giao dịch vào “Chưa phân loại”. Gợi ý theo từ khóa có thể chỉnh, ưu tiên lựa chọn đã lưu của người dùng.
- Dùng múi giờ Asia/Ho_Chi_Minh và tuần bắt đầu thứ Hai. Xem theo ngày, tuần, tháng, quý, năm và khoảng ngày tùy chọn. Hiển thị tổng thu, tổng chi, chênh lệch và tỷ trọng chi theo danh mục. Chuyển nội bộ chỉ xuất hiện trong lịch sử và bộ lọc tương ứng. Các giao dịch chờ duyệt nằm ngoài tổng đã xác nhận và có chỉ báo riêng.
- Donut thống kê theo danh mục. Tâm vòng hiển thị tổng chi hoặc số tiền của lát đang chọn. Chú giải có tên, tiền, tỷ lệ. Chạm lát hoặc dòng chú giải để mở giao dịch tương ứng trong kỳ. Gộp các nhóm nhỏ vào “Khác” khi có nhiều lát và giữ khả năng xem các giao dịch bên dưới. Bộ lọc nhiều tag cần tính mỗi giao dịch có mặt đúng một lần. Ví dụ thu 2.000.000 ₫, chi 350.000 ₫ và chuyển nội bộ 500.000 ₫ thì chênh lệch thu chi là 1.650.000 ₫.

## 4. Giao diện Liquid Glass vàng cam

Tham khảo hình dáng và hành vi của các thành phần tại NameThatUI. Tạo hệ icon và bố cục riêng cho Android.

- Thư viện tham chiếu: https://namethatui.com/
- Bottom Navigation: https://namethatui.com/web/bottom-navigation
- Liquid Glass: https://namethatui.com/styles/liquid-glass
- Pie và Donut Chart: https://namethatui.com/web/pie-donut-chart

- Dùng vàng hổ phách #FFC44D, cam #F5842A, nền sáng #FFF7EC và chữ #2B1A12 làm điểm xuất phát. Dark mode dùng nền nâu đen, chữ kem và vàng cam làm điểm nhấn. Dùng token theo vai trò cho mặt nền, chữ, viền, nhấn, thu và chi. Dùng kiểu chữ có đầy đủ dấu tiếng Việt, tiền dùng chữ số đồng độ rộng nếu font hỗ trợ.
- Dùng kính mờ có sắc vàng nhẹ, viền sáng mảnh và bo capsule ở thanh điều hướng hoặc bộ chọn kỳ. Dùng bề mặt đặc cho số tiền, danh sách giao dịch và biểu đồ để giữ độ đọc. Hạn chế vùng blur, thêm nền thay thế khi thiết bị yếu hoặc độ tương phản giảm. Giữ màu và hiệu ứng ổn định khi cuộn.
- Thanh đáy nổi có bốn điểm đến với icon vector cùng bộ và nhãn tiếng Việt: Tổng quan (lưới), Giao dịch (hai mũi tên), Thống kê (donut), Cài đặt (bánh răng). Mục đang chọn có nền capsule, icon và nhãn rõ. Nút “Thêm giao dịch” là hành động riêng. Hỗ trợ system insets, nút Back và khôi phục trạng thái tab.
- Tổng quan ưu tiên thu, chi, chênh lệch và giao dịch gần đây. Giao dịch có tìm kiếm, bộ lọc, mục cần duyệt và chi tiết chỉnh sửa. Thống kê có đổi kỳ, donut và danh sách danh mục có thể thao tác. Cài đặt chứa quyền thông báo, nguồn ngân hàng, danh mục, tag và thao tác xóa dữ liệu có xác nhận.
- Vùng chạm từ 48 dp, chữ thường đạt tương phản 4,5:1, giao dịch thu/chi có chữ hoặc dấu cùng màu. TalkBack đọc tiền, mục đang chọn và từng dòng chú giải. Kiểm tra font phóng to, nền sáng/tối, chế độ giảm chuyển động và các trạng thái trống, chưa cấp quyền, mất quyền, lỗi nhập, chưa phân loại và chưa có số liệu.

## 5. Giao việc và duyệt đóng góp của Muse

Dùng tài khoản Muse do chủ dự án cung cấp riêng. Xác minh phiên và kênh giao việc trước khi gửi. Giao việc thật qua tài khoản đó và lưu mã nhiệm vụ hoặc link PR khi có.

| Người phụ trách | Công việc | Điều kiện bàn giao |
| --- | --- | --- |
| Muse | Tạo bộ fixture tiếng Việt hoàn toàn tổng hợp, gồm thu, chi, chuyển nội bộ, tình huống hai khoản giống nhau, nhiều tag, mốc qua ngày hoặc tháng và expected totals | File fixture đọc được, có ID ổn định, mô tả kỳ và kết quả mong đợi tính được từ dữ liệu |
| Muse | Soạn danh mục và tag mẫu kèm checklist QA cho nhập tay, bộ lọc, số liệu tổng hợp và dữ liệu trống | Tài liệu có bước chạy và kết quả mong đợi, sử dụng dữ liệu giả |
| Codex | Thiết kế và triển khai toàn bộ UI, điều hướng, Liquid Glass, icon, biểu đồ và khả năng tiếp cận | Kiểm tra luồng thật trên thiết bị hoặc emulator |
| Codex | Kiến trúc, Room, bảo mật dữ liệu, nhận thông báo, parser, chống trùng, nghiệp vụ báo cáo, kiểm thử và tích hợp | Build được APK và có kết quả kiểm thử đầu cuối |

- Phạm vi của Muse chỉ gồm tài liệu, fixture và QA checklist. Giao kèm cấu trúc dữ liệu và thư mục được phép sửa. UI, quyền Android, tài khoản ngân hàng, logic tiền và dữ liệu người dùng do Codex phụ trách.
- Review diff và kiểm tra fixture bằng kết quả độc lập. Nếu thiếu ca hoặc tổng sai, gửi nhận xét cụ thể kèm dữ liệu tái hiện, yêu cầu Muse cập nhật cùng nhánh rồi kiểm tra lại. Chỉ chấp nhận khi nội dung đúng và không lẫn thay đổi ngoài phạm vi. Nếu chưa có phiên Muse, ghi rõ phần chờ và tiếp tục phần Codex. Ghi chính xác tác giả của mỗi đóng góp.

## 6. Kiểm tra và cập nhật GitHub

- Triển khai theo các mốc có thể kiểm tra được gồm giao dịch thủ công và Room, báo cáo và UI, rồi nhập thông báo. Dùng TDD cho parser, chống trùng và thống kê. Kiểm tra hai khoản cùng số tiền, gửi lặp, quyền bị thu hồi, dữ liệu không hợp lệ, chuyển nội bộ, giao dịch chờ duyệt, nhiều tag và các mốc thời gian.
- Chạy Gradle unit test, lint và assembleDebug. Chạy luồng thao tác trên emulator hoặc máy Android. Kiểm tra nhập thử bằng app mô phỏng phát thông báo. Báo riêng những cấu hình ngân hàng chưa được xác minh trên thiết bị với sự đồng ý của người dùng.
- Tạo nhánh riêng cho Codex và Muse, commit rõ nội dung và đẩy lên GitHub. Với kho trống, tạo nhánh mặc định trước khi tách nhánh. Review PR của Muse, yêu cầu sửa khi cần và tích hợp phần đạt yêu cầu qua PR. Giữ lịch sử commit và quyền bảo vệ nhánh.
- Khi bàn giao, cung cấp README chạy dự án, cách tải hoặc tạo APK debug, hướng dẫn bật và tắt nguồn ngân hàng, bảng nguồn đã xác minh, kết quả kiểm thử và link commit hoặc PR thực tế của từng người. Ghi rõ blocker và mọi bước chưa kiểm chứng.
