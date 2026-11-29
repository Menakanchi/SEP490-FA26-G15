# Bảo vệ dữ liệu xuất và giảm rủi ro rò rỉ

Ngày 29/11/2026. Áp dụng có chọn lọc hai tài liệu người dùng cung cấp về DLP: phân quyền theo ngữ cảnh, bảo vệ dữ liệu trong lưu trữ và truyền tải, ghi nhận sự kiện phù hợp và kiểm chứng trước khi tự động chặn. Không gửi dữ liệu project tới dịch vụ quét bên ngoài hoặc thêm dữ liệu mồi vào kết quả mô phỏng.

## Đã thực hiện

- Bộ mã hóa CSV dùng chung cho `failures.csv` và báo cáo regression bổ sung xử lý ô chuỗi bắt đầu bằng LF hoặc dấu công thức toàn chiều rộng. Không thay đổi artifact gốc, số âm dạng số hoặc dữ liệu trong DB.
- Đã kiểm tra mã cấp bundle của run và collection của biến thể: truy vấn đầu vào gắn với project hiện hành; không suy rằng mọi đường tải khác đã được kiểm quyền đầy đủ.
- Thêm `data.export` vào logger audit cho các đường tải run, họ, collection, regression, failures và Failure Analysis V3, video/URL video và xuất xosc từ mô tả. Chỉ ghi user ID, loại, ID yêu cầu, HTTP status và project khi được server resolve; không ghi URL, query, token hoặc nội dung. ID yêu cầu không chứng minh tài nguyên tồn tại/được phép. ADMIN xem CARLA toàn hệ thống nên log có thể thiếu project; video Range có thể tạo nhiều sự kiện. Trạng thái HTTP không chứng minh tải đủ bytes.
- Test mẫu kiểm URL tương tự không tạo sự kiện xuất, yêu cầu bị từ chối không bị ghi là thành công; đây là kiểm thử phạm vi log, không phải đánh giá false-positive của hệ thống phát hiện rò rỉ.
- Đã chạy test role Engineer/Reviewer, dự án khác, CSV, Failure Analysis và video CARLA bằng mock/fixture; 45 test trong đó có MySQL 8.4 demo cách ly, 12 test DB thật, không dùng database người dùng. Container demo tmpfs đã dọn. Dữ liệu ngoài phạm vi và token/URL ký số không được đưa vào log test.

## Giới hạn và bước tiếp theo

- Đây chưa phải hệ thống DLP: chưa phân loại dữ liệu, giám sát toàn bộ luồng xuất, cảnh báo bất thường hay phát hiện rò rỉ bằng shingling/Rabin. Không kết luận hay quy trách nhiệm cho người dùng từ dấu hiệu tương đồng.
- Tiếp tục kiểm thử từng đường tải theo role/project bằng dữ liệu demo, bao gồm chia sẻ video và truy cập trực tiếp URL ký số. Người vận hành cần quy định thời gian lưu, quyền xem log và cách thu thập tập trung; log hiện dùng cấu hình logging sẵn có, không tự thêm retention hay lưu DB. Cần tập dữ liệu gán nhãn trước khi đo cảnh báo sai hoặc triển khai cảnh báo tự động.
- CSV có nhiều cách spreadsheet diễn giải và lưu lại; dấu nháy đơn không bảo đảm an toàn trong mọi ứng dụng hay sau lưu/mở lại. Kiểm Excel và LibreOffice trong môi trường cách ly, xác định hợp đồng CSV cho máy đọc trước khi thay chính sách xử lý toàn bộ ký tự. Xem [OWASP CSV Injection](https://community.owasp.org/attacks/CSV_Injection).
- Trước khi xây bộ quét nội dung hoặc canary, cần dữ liệu kiểm thử được phép sử dụng, đánh giá false positive/negative, nguy cơ lộ dữ liệu qua chính bộ quét và tác động vận hành.
