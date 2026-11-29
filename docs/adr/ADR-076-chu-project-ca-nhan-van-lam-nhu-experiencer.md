# ADR-076 — Chủ project cá nhân vẫn làm việc như Experiencer sau khi được nâng role

**Trạng thái:** Accepted 29/11/2026 theo yêu cầu của người dùng (mục 27 sheet lỗi UI/UX).
**Thay một phần:** câu "Được nâng role thì project cá nhân chỉ còn xem được" (CLAUDE.md, [exec plan project cá nhân](../exec-plans/active/2026-10-31-experiencer-project-ca-nhan.md))
và câu "Trang cài đặt project cá nhân cũ của kỹ sư chỉ xem" của [ADR-075](ADR-075-ky-su-chi-xem-project-workspace.md).
Phần còn lại của ADR-075 (Kỹ sư không sửa / lưu trữ / xóa / adopt project **của workspace**) giữ nguyên.

## Bối cảnh

Experiencer được Manager thêm vào workspace thì đổi role thành Kỹ sư hoặc Người duyệt. Project cá nhân cũ của họ (không có
`workspace_id`, do họ tạo) trước đây chỉ còn xem được: không mở để làm việc, không sửa, lưu trữ hay xóa. Người dùng muốn họ vẫn
làm tiếp project riêng của mình với đúng quyền như Experiencer.

## Quyết định

- **Vai trò hiệu lực theo request.** `PersonalProjectPersona` (gọi trong `JwtAuthenticationFilter`) đổi vai trò của request thành
  EXPERIENCER khi: tài khoản là ENGINEER hoặc REVIEWER, request nhắm một project cụ thể — header `X-VehicSim-Project` trên các route
  kỹ thuật (cùng danh sách ở `SecurityConfig`) hoặc đường dẫn `/projects/{id}/...` — và project đó có `workspace_id IS NULL` và
  `created_by_user_id` là chính người này. `CustomUserDetails.roleCode()` trả vai trò hiệu lực; `VehicSimAccess.roleOf`,
  `ProjectScope` và authority Spring đọc nó. Không ghi gì vào DB, role tài khoản không đổi.
- Trong phạm vi đó mọi luật của Experiencer áp nguyên: chỉ chủ project (`ProjectScope.requireOwner`), sửa / lưu trữ / xóa project,
  tự chọn baseline (ADR-046), xem lượt chạy của mình (`RunViewScope.own`), hạn mức ghi.
- Route workspace, thông báo, tài khoản, danh sách và tạo project (`/projects` không có id) giữ vai trò hệ thống. Danh sách project
  workspace để chọn (`reviewer_projects`) tính theo vai trò tài khoản (`VehicSimAccess.accountRoleOf`).
- `RunService.lockWritableProject` cho chủ project cá nhân ghi bất kể role tài khoản (trừ MANAGER, vốn không vào route kỹ thuật).
- Frontend: `VehicSimContext` coi Kỹ sư / Người duyệt đang mở project không thuộc workspace là Experiencer (`isExperiencer`,
  `canWrite` theo `project_writable`); thẻ project, trang chi tiết và cài đặt xét quyền theo `workspace_id` của project thay vì role.

## Hệ quả

- Người được nâng role không mất công việc cũ; project workspace vẫn theo luật ADR-064 / ADR-075.
- Mỗi request kỹ thuật của Kỹ sư / Người duyệt có header thêm một truy vấn `SELECT` theo khóa chính `projects`.
- Người duyệt làm trong project cá nhân của mình không có quyền Accept / Reject ở đó (project cá nhân không có Reviewer, ADR-046).

## Kiểm chứng

`PersonalProjectPersonaTest`: Kỹ sư / Người duyệt trong project cá nhân của mình thành EXPERIENCER (header và đường dẫn);
project workspace, project người khác, route workspace, `/projects`, MANAGER / ADMIN giữ nguyên vai trò.
