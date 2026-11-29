# Giao diện xác thực và danh sách

- Đối chiếu trang giới thiệu và hai chế độ đăng ký; giữ API, quyền và dữ liệu.
- Rút gọn biểu mẫu, cho xem mật khẩu và hiển thị lỗi gần trường liên quan.
- Rà soát phân cấp trang danh sách/phân tích, chỉ ẩn thông tin phụ khi không cản thao tác.
- Kiểm lint, kiểu và giao diện desktop/mobile; ghi rõ giới hạn kiểm chứng.

## Cập nhật 29/11/2026

- Xác thực: một ô họ tên, hiện/ẩn mật khẩu; lỗi ràng buộc nhập liệu, email trùng khi xin OTP và OTP sai nằm cạnh ô. Lỗi đăng nhập chung và lỗi mạng vẫn báo toàn biểu mẫu.
- Danh sách ứng viên và hồi quy có thẻ cho màn hẹp; thông số ứng viên và bộ lọc phụ thu gọn. Danh sách phân tích thu gọn bộ lọc trong trang. Thanh đầu trang giữ các thao tác tại 320 px.
- Kiểm thử Edge với API giả lập cách ly: đăng nhập, MFA, đăng ký một bước/OTP (thành công và lỗi), 320 và 1440 px; danh sách ứng viên/hồi quy có dữ liệu tại hai kích thước; `analysis-overview.mjs` dùng fixture. Không gửi dữ liệu tới backend thật.
- Còn lại: các danh sách/phân tích khác chưa được rà đầy đủ; chưa kiểm thử đăng nhập/đăng ký với backend và email thật, các vai trò và trạng thái dữ liệu khác; chưa đối chiếu Figma.

## Gộp fix/carla-MFA 29/11/2026

- Fast-forward tới 4dc5cea5; kết hợp hộp thoại MFA với hiển thị/ẩn mật khẩu và lỗi tại ô của bản local. Bài test xác thực giả lập cập nhật theo luồng MFA hai bước.
- Đã đọc hướng dẫn đổi gói, quy tắc đặt tên, auth-security, carla-local, ADR-043/055, hợp đồng chỉ số, kế hoạch baseline và hai kế hoạch của nhánh mới. Kế hoạch baseline cũ có định danh simulator cũ; theo tài liệu cập nhật và code hiện hành.
- Kiểm thử trong môi trường frontend giả lập; Docker không hoạt động nên test tích hợp MySQL/Redis và CARLA thật chưa được xác nhận trong lần gộp này.
- Kết quả lần gộp: Maven clean test 1718, thất bại 0, bỏ qua 78; worker Ruff và 101 pytest; frontend lint, TypeScript, build webpack, 82 test phân tích, 2 test lưới và các test trình duyệt MFA, nhãn, xác thực, danh sách bằng fixture đạt.

## Kiểm thử cách ly sau khi gộp — cập nhật 29/11/2026

- MySQL 8.4/Redis 7.4 chạy container tạm trên loopback: `MfaHttpMysqlTest` 3/3, `OtpAtomicRedisTest` 9/9; `MainFlowMysqlTest`, `ProjectScopeTest`, `ReviewerScopeTest` 17/17. Luồng chính dùng động học Java và API thật, không phải CARLA.
- Test phát hiện truy vấn chọn project đầu tiên không loại workspace lưu trữ; đã sửa điều kiện và kiểm cả trường hợp không còn workspace hoạt động. Hai kịch bản dùng chung schema được sắp thứ tự và kiểm run theo kịch bản để không nhầm run đã dừng của luồng trước.
- CARLA 0.9.16 và ScenarioRunner chạy trên cổng riêng 22000 với fixture CP_CROSSING xosc16, camera và lõi Java: hoàn thành, 456 khung kết quả, 458 dòng frames, 912 dòng ground truth; MP4 1.562.842 byte giải mã thành công, moov trước mdat. Đây là một kịch bản trực tiếp, không xác minh luồng CARLA qua API, toàn bộ vai trò hay mọi điều kiện vật lý. Lần đầu chạy đồng thời với MySQL thiếu bộ nhớ và bị dừng; lần sau chạy riêng thành công.
- Hai container demo và hai thư mục CARLA demo đã xóa, tiến trình CARLA riêng đã dừng. Khởi động Docker Desktop làm một số container có sẵn tự khởi động theo chính sách của chúng; giữ nguyên, không xóa hoặc dừng chúng.
