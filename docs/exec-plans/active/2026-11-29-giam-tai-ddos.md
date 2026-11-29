# Giảm rủi ro cạn tài nguyên và DDoS

Ngày 29/11/2026. Dựa trên tài liệu người dùng cung cấp (pfSense/Snort/Suricata), tách bảo vệ mạng khỏi giới hạn HTTP và tránh thay đổi hạ tầng hoặc dữ liệu đang chạy. Không giả định giới hạn ứng dụng có thể ngăn bão hòa đường truyền hoặc thay IDS/IPS.

## Phạm vi

- Đọc giới hạn `result.json` CARLA ngay trong lúc nhận body, giữ mức 1 MiB hiện có, kiểm cả Content-Length và body không biết độ dài. Chỉ áp dụng sau kiểm quyền và hạn mức hiện có; không đổi bytes hợp lệ hoặc schema. Body quá giới hạn trả 413 sớm thay vì 400 sau khi đã đọc toàn bộ.
- Mẫu NGINX API edge tại `deploy/nginx/vehicsim-ddos-example.conf` là ví dụ độc lập, **không tự bật**. Có giới hạn theo IP cho auth/API, số kết nối, timeout và 429. Đây là giá trị thử, cần hiệu chuẩn theo tải bình thường, lưu lượng chung NAT và payload thực trước khi triển khai.
- Không cài pfSense/Snort/Suricata lên máy hiện tại; thử HTTP áp lực thấp trên Docker demo, tách khỏi mạng và dữ liệu thật. Đo kết quả không đại diện cho khả năng chịu DDoS phân tán hoặc năng lực sản xuất.

## Triển khai và giới hạn

1. Chỉ dùng mẫu khi NGINX trực tiếp nhận kết nối tin cậy; không tin `X-Forwarded-For` từ client. Nó ghi đè header bằng IP kết nối. Nếu đứng sau CDN/load balancer, phải cấu hình `real_ip` với đúng danh sách proxy tin cậy và chặn đường truy cập trực tiếp; không tin toàn bộ mạng riêng hoặc `0.0.0.0/0`.
2. Backend cần `FORWARD_HEADERS_STRATEGY=native`, giới hạn `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` theo đúng proxy, và chỉ cho proxy truy cập cổng backend; nếu không, người dùng cùng NAT/proxy có thể bị gom chung hoặc giả IP. CORS của phản hồi 429 trong mẫu chỉ cho hai origin dev; thay bằng origin thật và kết thúc TLS tại nơi tin cậy.
3. Mẫu API không phục vụ frontend và không tự bật TLS. Body 32 MiB, timeout, burst và hạn mức chỉ là ví dụ; kiểm tra payload, SSE, tải video, reverse proxy và trình duyệt trước khi áp dụng. Backend và ingress khác phải tránh cho phép bỏ qua lớp này.
4. Giới hạn theo IP không phân biệt người dùng sau NAT, không ngăn botnet phân tán và không bảo vệ băng thông đã bão hòa. Tích hợp firewall/IDS/IPS và dịch vụ chống DDoS phía upstream theo môi trường; thử detector và false-positive trên mạng cô lập trước khi bật chặn.
5. Access log edge ghi IP, phương thức, đường dẫn không kèm query, mã phản hồi và trạng thái limiter; IP vẫn là dữ liệu cần bảo vệ. Error log NGINX vẫn có thể chứa request target/query: cần xử lý ở nơi thu thập, không đưa token vào URL. Người vận hành phải xác định quyền xem, thời gian lưu và theo dõi 429 trước khi triển khai.

## Kiểm chứng 29/11/2026

- NGINX 1.27 demo, backend HTTP giả và mạng Docker riêng: `nginx -t` đạt; bốn yêu cầu auth cách nhau 0,3 s đều 200; 80 yêu cầu đồng thời hạn chế ở mức 16 luồng cho 11 phản hồi 200 và 69 phản hồi 429. Kết quả này chỉ là một lần thử nhỏ, không đại diện lưu lượng thật hay ngưỡng triển khai.
- Kiểm chứng chuyển tiếp `Authorization`, `Range` và header project, ghi đè X-Forwarded-For giả, trả JSON/CORS/Retry-After cho 429 và 413; access log không ghi query của yêu cầu mẫu thành công. Chưa kiểm SSE thật, chuyển tiếp video thật, hai máy, IPv6 hoặc tải bão hòa mạng.
- MySQL 8.4/Redis demo tmpfs cùng backend HTTP: test body quá 1 MiB có/không Content-Length, 12 yêu cầu đồng thời, từ chối project khác và bảo toàn project/tài khoản khác. Test đơn vị xác nhận chỉ đọc tối đa 1 MiB + 1 byte và giữ nguyên bytes tại giới hạn. Nhóm 50 test đạt sau điều chỉnh kỳ vọng quyền project khác từ 404 sang 403 theo luật hiện hành.
- Đã đọc `CLAUDE.md`, hướng dẫn tên gói và mục 7, ADR index, `carla-local.md`, ADR-043/055 và tài liệu PDF. Tài liệu ADR-043 có nhãn lịch sử `-xosc6`, nhưng cập nhật đổi tên và code hiện hành dùng `-xosc9` trở lên; thay đổi này không chạm mô phỏng. `docker-compose.yml` còn ghi chú 29 bảng cũ; không đổi schema trong công việc này.
