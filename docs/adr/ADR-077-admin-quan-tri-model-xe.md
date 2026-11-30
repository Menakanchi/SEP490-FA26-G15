# ADR-077 — ADMIN quản trị danh mục model xe (thêm, đổi tên, ẩn; không xoá, không sửa thông số)

**Trạng thái:** Accepted 29/11/2026 theo yêu cầu của người dùng.
**Bổ sung:** [ADR-038](ADR-038-bo-phien-ban-xe-admin-tao-workspace.md) (thông số xe cố định theo mẫu xe), [ADR-072](ADR-072-manager-xem-danh-muc-phuong-tien.md) (Manager xem danh mục). Không thay quyết định nào.

## Bối cảnh

Danh mục `carla_vehicle_models` chỉ thêm được bằng SQL / bootstrap. ADMIN cần thêm model mới và ẩn model không dùng nữa
mà không làm hỏng lượt chạy cũ: so sánh baseline / candidate / regression dựa trên đúng thông số xe lúc chạy (bất biến 4).

## Quyết định

- Trang `/admin/vehicles` và API `/api/v1/vehicsim/admin/vehicles` (chỉ ADMIN): danh sách gồm cả model đã ẩn, chi tiết,
  `POST` thêm model (blueprint CARLA `vehicle.<hãng>.<mẫu>` duy nhất + đủ thông số), `PUT` **chỉ đổi tên hiển thị**,
  `POST /{id}/hide` và `/{id}/show`.
- **Không xoá** model (khoá ngoại từ project, run, regression) và **không sửa thông số vật lý** sau khi tạo; muốn thông số khác
  thì thêm model mới.
- Ẩn dùng cột có sẵn `is_supported = FALSE`, không đổi schema. Model đã ẩn biến khỏi danh mục Phương tiện (`GET /vehicles`) và
  lựa chọn xe khi tạo / cài đặt project của mọi role khác. Project và lượt chạy đang dùng model đó giữ nguyên; chi tiết
  `GET /vehicles/{id}` vẫn đọc được để xem lại run cũ.
- Không cho ẩn model cuối cùng đang hiện (tạo project cần ít nhất một xe). Mỗi thao tác ghi audit `vehicle.create|rename|hide|show`
  và qua hạn mức ghi `admin`.

## Kiểm chứng

`AdminVehicleServiceTest` (thêm, chặn blueprint trùng / số bánh sai / trọng tâm thiếu, đổi tên chỉ cập nhật `display_name`,
không ẩn model cuối cùng); `VehicleCatalogServiceTest#listQueriesOnlyVisibleModels`.
