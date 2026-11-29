# MFA, phiên đăng nhập và tính toàn vẹn cảm biến

Ngày 28/11/2026. Mục tiêu: TOTP tự nguyện, thu hồi JWT khi đăng xuất, hạn mức đăng nhập đồng thời và tăng tính toàn vẹn cảm biến/CAN theo dữ liệu có thật.

- Bảo toàn các thay đổi local, role, dữ liệu cũ; chỉ migration mở rộng trên môi trường demo, không tự nâng DB đang dùng.
- TOTP: khóa mã hóa riêng, xác thực trước khi bật/tắt, chống phát lại, giới hạn thử, phương án khôi phục an toàn; mô tả rollout và giới hạn mixed-version.
- JWT: thu hồi phiên hiện tại, tương thích token cũ, fail-closed khi lưu trữ thu hồi lỗi; UI không báo thành công khi server chưa xác nhận.
- Login đồng thời: giới hạn atomic, không bỏ qua bảo vệ theo IP và không lộ email, kiểm cả thành công/xen thất bại.
- Cảm biến/CAN: chỉ kết luận dựa trên bằng chứng sẵn có; thiếu tín hiệu CAN/bánh xe phải thể hiện chưa kiểm chứng, không đổi AEB hoặc dữ liệu run.
- Kiểm thử tự động, Redis/MySQL demo, desktop/mobile nếu đổi UI; dọn đúng tài nguyên, chia commit, push.

## Cập nhật 29/11/2026

- TOTP tự nguyện, mã khôi phục dùng một lần/tạo lại, thu hồi JWT theo phiên, hạn mức các yêu cầu đăng nhập đồng thời và kiểm frame đã triển khai. Không đặt trần số phiên thiết bị hiện hoạt. Chi tiết triển khai, rollback, API và khóa tại [auth-security.md](../../vehicsim/auth-security.md).
- `mvnw -B clean test` trong bản sao cách ly: 1.635 test, 0 lỗi, 59 bỏ qua. Có test HTTP thật với MySQL/Redis demo, hai yêu cầu cùng dùng mã khôi phục, thiếu khóa, cập nhật auth version đồng thời, tài khoản khác, OTP Redis và token bị thu hồi. Migration 027/028 thử hai lần trên MySQL demo, giữ dòng fixture có sẵn. Frontend lint, TypeScript và build webpack đạt.
- @Browser báo không có truy cập trình duyệt trong chat; chưa xem trực quan giao diện mới trên desktop/mobile hoặc đối chiếu Figma. Cần kiểm thủ công trước nghiệm thu UI.
- CAN/ABS chưa có nguồn dữ liệu thực tương đương nghiên cứu (TD-69), chưa phát hiện/phân loại tấn công hoặc kiểm CARLA thật; frame sai chỉ là bằng chứng chất lượng dữ liệu. Các mục này tiếp tục mở, không suy ra trạng thái an toàn.
- Đã đọc `AGENTS.md`, `CLAUDE.md`, quy tắc tên gói, `database-schema.md`, `01_schema.sql`, hướng dẫn frontend, ADR index và bốn tài liệu người dùng. Schema cũ được mô tả 34 bảng trong chỉ dẫn bàn giao, trong khi code sau migration 026 có 36 bảng; sau 027/028 là 39. Không tự nâng database hoặc khởi động lại backend đang dùng.
- Đã xóa hai container demo và dữ liệu tmpfs; junction đến `frontend/node_modules` đã tháo an toàn. Bản sao kiểm thử trong thư mục temp còn lại vì lệnh xóa đệ quy bị kiểm duyệt tự động từ chối `blocked by policy`; cần người vận hành tự xử lý theo chính sách máy.

## Cập nhật tiếp 29/11/2026

- Đối chiếu timestamp giữa `frames` và `ground_truth` chuẩn hóa frame ID thập phân, nên `10` và `010` không thể che sai lệch đồng hồ; phép ghép sự kiện va chạm dùng cùng cách chuẩn hóa. Đây là kiểm tra tính nhất quán nguồn, không chứng minh giả mạo hay an toàn CAN.
- Trần số phiên đang hoạt động và chuyển tiếp JWT cũ vẫn chưa triển khai. Test ở trên không chứng minh các yêu cầu đó. TD-69 vẫn mở do chưa có trace CAN/bốn bánh và bằng chứng nguồn.

## Cập nhật cuối 29/11/2026 — một phiên

- Đăng nhập thành công tăng `auth_version` dưới khóa hàng người dùng và chỉ JWT mới nhất còn hiệu lực. Các JWT cấp trước nâng cấp tiếp tục hiệu lực đến khi hết hạn hoặc tài khoản đăng nhập lại; giai đoạn chuyển tiếp có thể còn nhiều JWT. Điều kiện rollout và giới hạn ở [auth-security.md](../../vehicsim/auth-security.md). Không cần migration hoặc thay dữ liệu hàng loạt.
- MySQL 8.4 và Redis demo cách ly: kiểm JWT legacy thiếu `jti`/`av`, đăng nhập đồng thời, đăng nhập sai, lỗi cập nhật DB, MFA/recovery/logout và tài khoản khác; 25 test liên quan đạt. `mvnw -B clean test` trong bản sao cách ly: 1.639 test, 0 lỗi, 70 bỏ qua (gồm test integration opt-in đã chạy riêng ở trên). Không chứng minh lỗi commit hoặc mất mạng trong bài thử lần này.
- CAN/ABS và kiểm giao diện MFA trên desktop/mobile vẫn chưa kiểm chứng như cập nhật trước; kế hoạch tiếp tục mở cho các mục đó.

## Kiểm chứng lỗi phiên 29/11/2026

- `SessionNetworkMysqlTest` chạy hai Spring backend với hai HTTP server và pool độc lập trong cùng JVM, chung MySQL 8.4/Redis demo; MySQL chỉ có schema demo mới tạo. Đăng nhập đồng thời qua hai backend để lại đúng một token hợp lệ, tài khoản khác vẫn truy cập được.
- Proxy MySQL cắt TCP trước khi gửi `COMMIT`: giao dịch rollback, phiên cũ còn hiệu lực. Proxy chuyển `COMMIT`, nhận OK từ MySQL rồi cắt phản hồi: DB đã commit nhưng HTTP không thành công, phiên cũ hết hiệu lực; đăng nhập lại tạo token mới. Không thể suy rollback chỉ từ lỗi mạng. Audit `auth.login` giờ ghi `success` sau commit được xác nhận, còn kết quả chưa xác nhận ghi `unconfirmed`.
- Ngắt mạng Docker thật của MySQL demo: kiểm tra token trả 503, đăng nhập không thành công; nối lại giữ trạng thái trước ngắt và đăng nhập lại thành công. Không thử ngắt Redis hoặc mất phản hồi khi dùng mã khôi phục MFA; hai backend chạy chung JVM, chưa thử hai máy hay hai tiến trình riêng.
- `mvnw -B -Dtest=SessionNetworkMysqlTest,JwtServiceTest,AuthPrivacyTest test`: 19 test đạt; `MfaHttpMysqlTest,RepoDocsTest`: 7 test đạt. Cơ sở và tài khoản demo lưu tmpfs; dọn container và mạng demo sau thử. Không nâng schema hay thay dữ liệu của hệ thống hiện có.

## Kiểm chứng hai tiến trình và MFA 29/11/2026

- `SessionProcessNetworkMysqlTest` chạy hai backend ở hai JVM riêng, hai HTTP server loopback, cùng MySQL 8.4/Redis demo; bật TOTP qua API, sau đó đăng nhập đồng thời với hai mã khôi phục khác nhau. Cả hai yêu cầu thành công nhưng chỉ một JWT còn hiệu lực; tài khoản khác không bị ảnh hưởng.
- Cắt TCP trước `COMMIT`: phiên cũ và mã khôi phục còn hiệu lực; cắt phản hồi OK sau commit: mã đã dùng bị tiêu thụ, phiên cũ vô hiệu và dùng mã khôi phục khác để đăng nhập lại. Đã kiểm trạng thái trong MySQL, không suy kết quả từ HTTP lỗi.
- Ngắt mạng Docker của Redis demo: đăng nhập trả 5xx, phiên hiện có vẫn dùng được qua MySQL, `auth_version` và số mã khôi phục không đổi; nối lại cho phép đăng nhập và vô hiệu phiên trước. Chưa thử mất Redis giữa các lệnh Lua, hai máy vật lý, hay MFA với mất đồng hồ/khóa.
- `mvnw -B -Dtest=SessionProcessNetworkMysqlTest,JwtServiceTest,AuthPrivacyTest,RepoDocsTest test`: 24 test đạt; chạy lại riêng test hai tiến trình với cả hai HTTP server chỉ bind loopback cũng đạt. Các container và mạng demo dùng tmpfs đã dọn; không thay dữ liệu hệ thống đang dùng. Nhật ký `target/surefire-reports/2026-11-29T11-56-32_875-jvmRun1.dumpstream` của lần thử cấu hình ban đầu còn lại vì lệnh xóa bị kiểm duyệt tự động từ chối `blocked by policy`.
