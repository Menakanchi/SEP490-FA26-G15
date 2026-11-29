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

## Cập nhật 29/11/2026 — tín hiệu xuất dữ liệu

- Thêm tín hiệu tham khảo `data.export_alert outcome=review`, **mặc định tắt** (`DLP_EXPORT_ALERT_ENABLED=false`). Khi bật, Redis đếm các tài nguyên xuất khác nhau thành công theo user và project đã resolve trong cửa sổ `DLP_EXPORT_ALERT_WINDOW_SECONDS` (mặc định 300 giây); chạm `DLP_EXPORT_ALERT_THRESHOLD` (mặc định 20) thì ghi một tín hiệu trong thời gian cửa sổ. Các giá trị trên là điểm khởi đầu cấu hình, không phải ngưỡng đã hiệu chuẩn.
- Không đếm video, URL video, file sensor, yêu cầu lỗi hoặc không xác định project/ID; đọc lại cùng báo cáo qua đường xem và download chỉ tính một. Redis lưu loại/ID và thời gian, không lưu nội dung/token/URL; khóa có TTL và tập ID được giới hạn kích thước bằng ngưỡng. Tín hiệu không chặn xuất, không chứng minh rò rỉ, không bao phủ URL S3 đã cấp hay mọi cách lấy dữ liệu. Redis lỗi thì không phát tín hiệu; khi bật có thêm độ trễ Redis trên request, cần cấu hình timeout và giám sát vận hành.
- Test Redis demo: 30 lần cùng báo cáo, yêu cầu lỗi, tua video và project khác không tạo tín hiệu; bốn tài nguyên khác nhau tạo một tín hiệu, 12 lượt đồng thời chỉ tạo một tín hiệu. Đây là dữ liệu tổng hợp nhỏ, không suy ra tỷ lệ cảnh báo sai hoặc bỏ sót trên người dùng thật. Cần tập dữ liệu gán nhãn, chính sách bảo mật log và hiệu chuẩn trước khi bật.
- S3-compatible Moto demo: upload video, tải qua URL ký, đối chiếu bytes và ngăn key/bucket khác; emulator không chứng minh AWS S3 thực thi chữ ký, hạn dùng hoặc chính sách bucket. Excel 16 desktop mở, lưu CSV UTF-8 và mở lại bảy mẫu vô hại; các ô không được nhận là công thức ở bài thử này. LibreOffice, các phiên bản Excel khác và trường hợp đầu vào khác chưa được kiểm chứng.
- Kiểm thử DLP và quyền: nhóm 43 test đạt, gồm HTTP wiring, Redis demo và S3-compatible demo; test HTTP MFA với MySQL/Redis demo đạt 2 test. Các container demo dùng dữ liệu tạm và đã được xóa. Chưa đo độ chính xác từ dữ liệu thực hay chứng minh S3 AWS, nên không tự bật cảnh báo ở môi trường hiện có.
- Hai CSV demo `target/vsos-dlp-csv-demo-d482.csv` và `target/vsos-dlp-csv-demo-d482-saved.csv` còn lại vì lệnh xóa bị kiểm duyệt tự động từ chối `blocked by policy`. Không xóa dữ liệu local khác.
