# CARLA API và phân quyền — thử nghiệm cách ly

- Tạo MySQL/Redis chỉ trên loopback và CARLA riêng; chỉ cho phép chạy test khi khai báo đúng schema demo trống.
- Tạo workspace, project, vai trò demo; chạy một baseline qua HTTP và kiểm tra trạng thái, dữ liệu, video và giới hạn quyền.
- Thử hủy/xóa với run demo, kiểm project ngoài phạm vi; ghi rõ các trường hợp chưa kiểm chứng.
- Dừng tiến trình và xóa container, dữ liệu do thử nghiệm tạo; giữ các dữ liệu và thay đổi local khác.

## Kết quả 30/11/2026

- `CarlaApiDemoMysqlTest` chạy với MySQL 8.4 và Redis 7.4 riêng trên loopback, backend HTTP cổng ngẫu nhiên, CARLA/ScenarioRunner 0.9.16 riêng trên 22000; schema demo trống và thư mục output phải chưa tồn tại. Không dùng .env, DB hoặc dữ liệu project thật.
- ENGINEER tạo họ và chạy một biến thể CP_CROSSING qua API; run `COMPLETED` là `carla-0.9.16-xosc16`. ADMIN, ENGINEER, REVIEWER đọc telemetry, frames và MP4; Range `0-99` trả 206 với 100 byte. Danh sách có run; MANAGER và khách chưa đăng nhập bị chặn, ENGINEER ngoài workspace không xem được, EXPERIENCER có project cá nhân riêng không xem được run của project nhóm. REVIEWER/MANAGER không được tạo hoặc chạy baseline.
- Run hoàn tất không xóa được (409); REVIEWER không được tạo lại/xóa. ENGINEER chạy lại rồi hủy khi RUNNING: STOPPED, API từ chối xóa vì mục đích EVALUATION. Một baseline mới được hủy khi RUNNING, sau đó xóa được; baseline hoàn tất và project cá nhân còn nguyên. CARLA trả về synchronous=false và không còn actor.
- Hai lượt đầu test dừng do kỳ vọng test sai: project người khác trả 403 thay vì 404, và run EVALUATION không xóa được như baseline. Lượt thứ ba đạt đầy đủ, không sửa code sản phẩm.
- Sau thử đã dừng CARLA riêng, xóa container và ba thư mục artifact demo. Không có tài khoản demo ngoài DB tạm.
- Giới hạn: một kịch bản CP_CROSSING, một simulator và lưu video local; chưa kiểm S3, chạy baseline do EXPERIENCER/ADMIN tạo, regression CARLA, lỗi/mất mạng và nhiều server. Không kết luận về độ an toàn vật lý hay các trường hợp khác.
- Đã đọc AGENTS.md, CLAUDE.md, carla-local, ADR-043, ADR-055, ADR-049/064, kế hoạch vòng đời CARLA, kế hoạch baseline và hợp đồng chỉ số; định danh cũ trong thân kế hoạch baseline được thay bằng cập nhật và code xosc16.
