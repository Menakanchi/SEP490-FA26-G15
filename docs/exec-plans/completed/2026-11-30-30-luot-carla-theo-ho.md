# Lấy 30 lượt CARLA mới nhất theo họ

- `GET /api/v1/vehicsim/carla/runs?scenario_id=...` lọc họ trước giới hạn 30; thiếu tham số giữ hành vi cũ. Phạm vi ADMIN, project workspace và lượt cá nhân vẫn áp dụng, `project_id` chỉ ADMIN chọn được.
- Giao diện gọi API theo họ hoặc xem tất cả; phản hồi cũ sau khi đổi họ / project không thay kết quả mới. Các thao tác xóa giữ điều kiện và phạm vi cũ.
- Không thay schema hoặc dữ liệu. Triển khai backend trước frontend để hỗ trợ tham số mới.

## Kiểm chứng

- Đã đọc `CLAUDE.md`, `frontend/AGENTS.md`, CARLA local, ADR-043, ADR-055, kế hoạch baseline và [kế hoạch lọc họ](2026-11-30-loc-luot-carla-theo-ho.md); giới hạn lọc sau 30 trong kế hoạch cũ được cập nhật ở đầu tài liệu.
- `EngineerProjectPermissionsMysqlTest#browserDeletesCarlaBaselinesAgainstRealDemoBackend`, `RunDeletePreviewMysqlTest`, `CarlaWebTest`, `RunViewScopeTest`, `RepoDocsTest`: 52 test đạt. MySQL 8.4 / Redis 7.4 demo riêng; 35 lượt mới của họ khác không che các lượt họ được chọn, kiểm tra 30 lượt mới nhất và phạm vi cá nhân / project / admin.
- Edge/Chromium thật ở 320 / 1440 px, backend và dữ liệu demo thật: đổi họ, xem tất cả, xóa từng lượt và theo họ; giữ lượt khác, tham chiếu và project khác. Trình duyệt fixture kiểm thêm đổi họ nhanh, phản hồi chậm, họ trống và phân quyền.
- `npm run lint`, `npx tsc --noEmit`: đạt. Đã xem ảnh giao diện desktop/mobile; không có Figma để đối chiếu. Không chạy bộ mô phỏng CARLA vì thay đổi chỉ liên quan truy vấn lịch sử.
