# Hiển thị lượt CARLA theo họ đang chọn

## Cập nhật 30/11/2026: lấy 30 lượt sau khi lọc họ

`GET /carla/runs` nhận `scenario_id` tùy chọn và áp dụng điều kiện họ trước `LIMIT 30`, sau các điều kiện quyền xem.
Danh sách chọn họ lấy 30 lượt mới nhất của họ đó; tùy chọn xem tất cả vẫn lấy 30 lượt mới nhất của phạm vi đang xem.
Chạy backend mới trước frontend mới khi triển khai; không cần migration. Chi tiết kiểm chứng ở
[kế hoạch 30 lượt theo họ](2026-11-30-30-luot-carla-theo-ho.md).

- Danh sách mặc định chỉ hiện họ đang chọn; có thể xem lại tất cả họ, kèm nhắc rằng hủy / xóa hàng loạt vẫn theo họ được chọn.
- API vẫn trả tối đa 30 lượt mới nhất trước khi lọc; trạng thái trống và mô tả cho biết có thể còn lượt cũ hơn. Xem trước số lượt xóa và việc xóa vẫn áp dụng toàn họ như cũ.
- Không đổi API, schema, quyền hoặc dữ liệu; khi đổi họ trở về chế độ xem họ đó và xóa thông báo thao tác cũ.

## Kiểm chứng

- Đọc `CLAUDE.md`, `frontend/AGENTS.md`, hướng dẫn CARLA, ADR-043, ADR-055 và [kế hoạch quyền xóa](2026-11-30-quyen-xoa-luot-carla.md). Không phát hiện khác biệt cần thay đổi tài liệu nghiệp vụ.
- `npm run lint`, `npx tsc --noEmit`: đạt. `carla-family-scope-ui.mjs`: đạt các nhánh đổi họ, họ trống, xem tất cả, project khác và yêu cầu quản lý theo họ. `carla-delete-permissions-ui.mjs`: đạt các vai trò / trạng thái ở 320 và 1440 px.
- `EngineerProjectPermissionsMysqlTest#browserDeletesCarlaBaselinesAgainstRealDemoBackend`: đạt với Spring Boot thật, MySQL 8.4 / Redis 7.4 demo loopback, Edge/Chromium 320 và 1440 px. Mỗi lượt kiểm tra lọc giữa hai họ, xem tất cả, rồi xóa từng lượt và theo họ; các lượt được giữ và project khác còn nguyên.
- Đã xem ảnh giao diện desktop / mobile dùng dữ liệu giả lập; không có Figma để đối chiếu. Không chạy bộ mô phỏng CARLA thật vì thay đổi chỉ ở danh sách.
