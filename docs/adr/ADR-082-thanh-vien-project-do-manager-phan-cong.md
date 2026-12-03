# ADR-082 — Manager thêm thành viên workspace vào project; số thành viên project tách khỏi workspace

**Trạng thái:** Accepted 03/12/2026 theo yêu cầu người dùng.
Bổ sung ADR-079 và ADR-037 (`project_members`); không thay quyết định nào đã Accepted.

## Bối cảnh

- ADR-079 giữ nguyên: thành viên workspace truy cập mọi project của workspace, không cấp quyền từng project.
- Cột "Thành viên" ở danh sách project của workspace đang đếm thẳng `workspace_members`, nên thêm một người vào workspace làm số này
  tăng ở **mọi** project dù không ai được phân công vào project nào.
- Bảng `project_members` (ADR-037, UC-72/73/74) đã có trong schema nhưng không có dòng code nào ghi vào nó.
- Manager chưa có màn xem chi tiết project; thao tác sửa / xóa chỉ mở được bằng cách bấm tên project nên khó thấy.

## Quyết định

1. **Giữ nguyên quyền truy cập.** Mọi thành viên workspace vẫn xem và làm việc trong mọi project của workspace (ADR-079).
   `project_members` **không** là quyền truy cập.
2. **`project_members` là danh sách phân công do Manager quản lý.** Số thành viên ở danh sách project (`ProjectItem.member_count`)
   bằng số dòng của project trong bảng này. Thêm người vào workspace **không** tự thêm vào project nào.
3. **Manager thêm / gỡ thành viên ở màn chi tiết project.** Chỉ chọn được người đang là thành viên hoạt động của workspace;
   thêm nhiều người một lượt (tối đa `ProjectService.MEMBERS_PER_ADD_MAX` = 100), tất cả hoặc không gì cả; thêm lại người đã có thì giữ
   nguyên. Project đã lưu trữ chỉ xem, không thêm hoặc gỡ.
4. **API** (chỉ Manager được giao workspace, qua `VehicSimAccess.requireMemberManager`; thêm / gỡ qua hạn mức `limitWrites("project")`):
   `GET` / `POST /api/v1/vehicsim/workspaces/{id}/projects/{projectId}/members` và
   `DELETE /api/v1/vehicsim/workspaces/{id}/projects/{projectId}/members/{userId}`; cả ba trả `{members, candidates}`
   (người đã thêm và thành viên workspace còn có thể thêm).
5. **Giao diện.** Danh sách project có cột "Thao tác" (Chi tiết, Sửa, Xóa) cho Manager; tên project dẫn tới
   `/workspace/{id}/projects/{projectId}` gồm thông tin project, sửa / lưu trữ / xóa và danh sách thành viên.
   Nhãn cột đổi từ "Thành viên workspace" thành "Thành viên".
6. **Thông báo.** Người vừa được thêm nhận thông báo `MEMBER_ADDED`; người bị gỡ nhận `SYSTEM` (enum chưa có loại "rời project",
   như khi bớt khỏi workspace). Cả hai mang `reference_type = PROJECT`, `reference_id` = project và `workspace_id`, nên chuông dẫn tới
   `/workspace/{workspace_id}/projects/{reference_id}`. Chỉ báo người thực sự đổi trạng thái (thêm lại người đã có, hoặc lượt lỗi, không báo);
   thông báo ghi cùng transaction với thao tác; Manager không tự nhận thông báo của mình. Không đổi enum nên không có migration.
7. **Thành viên workspace xem project, chỉ đọc.** `GET .../projects/{projectId}` và `GET .../projects/{projectId}/members` mở thêm cho Kỹ sư và
   Người duyệt thuộc workspace (người ngoài workspace nhận 404) để người được thêm vào project bấm thông báo tới được trang này. Họ không thấy
   danh sách người còn thêm được và không có nút sửa / xóa / thêm / gỡ; mọi route ghi vẫn chỉ Manager. Dữ liệu trả về họ vốn đã xem được
   (danh sách project, danh sách thành viên workspace).

## Hệ quả

- Không đổi schema, không có migration: bảng và khóa ngoại ghép đã có. Người rời workspace tự rời mọi project của workspace đó
  (`ON DELETE CASCADE` trên `fk_pm_ws_member`); xóa project xóa luôn các dòng thành viên của nó.
- Dữ liệu hiện có: `project_members` đang trống nên cột số thành viên về 0 cho tới khi Manager thêm người.
- Cột "Project" ở danh sách thành viên workspace và mục "Project tham gia" ở hồ sơ thành viên (ADR-074) bắt đầu phản ánh phân công thật.
- Người tạo project không tự thành thành viên (ADR-037: chủ project không cần dòng riêng).
- Ghi audit `project.member.add` / `project.member.remove`.
- Xóa project xóa luôn các thông báo `PROJECT` trỏ tới nó, để người nhận không bấm vào đường dẫn chết.

## Chưa làm

- Chưa dùng danh sách này để lọc project của Kỹ sư / Người duyệt; nếu muốn, cần ADR mới thay phần giữ quyền truy cập của ADR-079.
