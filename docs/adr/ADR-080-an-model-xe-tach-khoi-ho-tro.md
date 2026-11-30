# ADR-080 — Ẩn model xe dùng cột riêng `is_hidden`, tách khỏi `is_supported`

**Trạng thái:** Accepted 01/12/2026 theo yêu cầu của người dùng (xe tải HGV biến khỏi danh mục).
**Thay một phần:** [ADR-077](ADR-077-admin-quan-tri-model-xe.md), câu "Ẩn dùng cột có sẵn `is_supported = FALSE`". Phần còn lại của ADR-077
(thêm, đổi tên, không xoá, không sửa thông số, không ẩn model cho chọn cuối cùng) giữ nguyên.

## Bối cảnh

`is_supported` có nghĩa từ trước (migration 011): `FALSE` = **chỉ để xem** — vẫn hiện trong danh mục Phương tiện nhưng project không chọn được
(xe tải CarlaMotors European HGV, phanh tối đa 1,77 m/s²). ADR-077 dùng lại cột này cho chức năng "Ẩn" của Admin và lọc danh mục theo nó,
nên xe tải biến khỏi danh mục của mọi role và trang Admin hiển thị nó là "Đã ẩn" dù không ai ẩn.

## Quyết định

- Thêm `carla_vehicle_models.is_hidden` (migration 033, mặc định `FALSE`). Admin ẩn / hiện ghi cột này, không đụng `is_supported`.
- Danh mục Phương tiện (`GET /vehicles`) lọc `is_hidden = FALSE`; model `is_supported = FALSE` vẫn hiện với nhãn "Chỉ xem".
- Lựa chọn xe khi tạo / cài đặt project lọc `is_supported = TRUE AND is_hidden = FALSE`.
- Không cho ẩn model cuối cùng còn cho chọn (`is_supported = TRUE AND is_hidden = FALSE`); model chỉ để xem ẩn được tự do.
- Trang Admin: trạng thái Đang hiện / Đã ẩn theo `is_hidden`, thêm ghi chú "Chỉ xem" cho model `is_supported = FALSE`.
- Migration không đánh dấu ẩn các model đang `is_supported = FALSE`; model nào đã bị ẩn qua trang Admin trước bản này (ghi nhầm vào
  `is_supported`) cần Admin ẩn lại sau khi chạy migration.

## Kiểm chứng

`AdminVehicleServiceTest#hidingUsesIsHiddenAndKeepsAtLeastOneSelectableModel`, `#viewOnlyModelCanBeHiddenWithoutTheSelectableGuard`;
`VehicleCatalogServiceTest#listQueriesOnlyVisibleModels`.
