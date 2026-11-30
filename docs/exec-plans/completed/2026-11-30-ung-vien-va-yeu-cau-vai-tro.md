# Chọn ứng viên tối ưu và yêu cầu vai trò workspace

- Lưu thử nghiệm tối ưu là DRAFT; chỉ chuyển thành CANDIDATE trong giao dịch chọn và tạo regression.
- Chặn Manager tự đổi role EXPERIENCER; bổ sung yêu cầu, Admin duyệt/từ chối và thông báo, bảo đảm đổi role cùng thêm thành viên trong một giao dịch.
- Giữ nguyên dữ liệu lịch sử; kiểm thử MySQL demo cách ly, phân quyền và giao diện desktop/mobile.

## Quyết định và giới hạn

- Trial mới có `source=OPTIMIZATION` là DRAFT. Chọn trial đủ điều kiện chuyển trạng thái và tạo/tìm regression cùng transaction.
  Trial cũ đã là CANDIDATE không tự đổi vì không thể suy lại ý định chọn; candidate thủ công không đổi.
- Manager được thêm Engineer/Reviewer có sẵn; với Experiencer phải đề nghị Admin duyệt (ADR-078). Migration 032 chỉ thêm bảng;
  phải áp migration trước backend mới. Role do Admin cấp không tự hạ khi rời workspace; membership cũ giữ nguyên nguồn gốc.
- Đã đọc CLAUDE.md, frontend/AGENTS.md, hướng dẫn đổi package, quy tắc đặt tên, ADR-040/044/055/045,
  kế hoạch 20/10, database-schema.md và schema. Schema trước đây mô tả mọi trial là candidate; đã cập nhật mô tả.
- MySQL 8.4 demo và Redis cách ly: xác nhận chọn, rollback khi tạo regression lỗi (regression được stub);
  gửi/duyệt/từ chối, khóa tài khoản, workspace lưu trữ, lỗi ghi membership và rollback.
  Migration 032 đã chạy trên DB demo đã có dữ liệu. Quyền API kiểm bằng MockMvc.
- Chromium 320 và 1440 px: hai luồng chạy với API fixture; đã xem ảnh màn Manager và Admin. Chưa chạy CARLA thật,
  chưa kiểm đầu cuối UI nối backend thật, chưa đối chiếu Figma.
