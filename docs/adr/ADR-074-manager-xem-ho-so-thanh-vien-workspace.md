# ADR-074 — Manager xem hồ sơ thành viên trong workspace

**Trạng thái:** Accepted 29/11/2026 — theo yêu cầu người dùng.
**Bổ sung:** [ADR-071](ADR-071-manager-quan-ly-workspace.md) (Manager quản lý workspace). Không thay quyết định nào.

## Bối cảnh

Manager đã xem danh sách thành viên (tên, email, vai trò, số project, task mở) nhưng chưa xem được thông tin của từng người
để quản lý nhóm: liên hệ, hoạt động gần đây và công việc của người đó trong workspace.

## Quyết định

- Thêm `GET /api/v1/vehicsim/workspaces/{id}/members/{userId}` trả hồ sơ một thành viên: họ tên, email, vai trò, trạng thái,
  số điện thoại, giới tính, giới thiệu, ảnh đại diện, lần đăng nhập cuối, ngày tạo tài khoản, ngày vào workspace, người thêm;
  project của workspace mà người đó tham gia hoặc tạo; số task theo trạng thái và 10 task mới cập nhật; số báo cáo theo trạng thái.
- Chỉ Manager được gán của workspace đó hoặc ADMIN. Thành viên khác, Manager khác và người ngoài nhận 404 như mọi route workspace;
  người không thuộc workspace cũng 404. Mỗi lần xem ghi audit `workspace.member_view`.
- Không trả ngày sinh và địa chỉ (không cần cho quản lý nhóm). Không có thao tác sửa hồ sơ người khác; thêm / bớt thành viên giữ
  nguyên luật ADR-045. Không đổi schema.
- Frontend: trang `/workspace/{id}/members` (tìm kiếm, lọc vai trò / trạng thái) và `/workspace/{id}/members/{userId}` cho Manager.

## Kiểm chứng

`WorkspaceServiceTest`: Manager được gán và ADMIN xem được; Manager khác, thành viên thường và người ngoài workspace nhận 404.
