# ADR-083 — Giao task có project: người nhận tự vào thành viên project, trang project hiện task

**Trạng thái:** Accepted 04/12/2026 theo yêu cầu người dùng.
Bổ sung ADR-082 (thành viên project do Manager phân công); không thay quyết định nào đã Accepted.

## Bối cảnh

- Task của workspace (`workspace_tasks`) đã có `project_id` tuỳ chọn và form giao task ở màn Task có ô chọn project, nhưng gắn project chỉ
  là nhãn: người nhận không vào danh sách thành viên project và trang project không hiện task.
- Sau ADR-082, "thành viên project" là danh sách phân công; một task giao trong project mà người nhận không có tên trong danh sách là mâu thuẫn.

## Quyết định

1. **Giao ở hai nơi, cùng một API** (`POST /workspaces/{id}/tasks`): màn Task của workspace (có ô chọn project) và ngay trong trang project
   (nút "Giao task", project cố định, không có ô chọn project; form dùng chung `TaskForm`).
2. **Task có project và người nhận → người nhận phải là thành viên project.** Chưa là thì được thêm tự động và nhận thông báo `MEMBER_ADDED`
   như khi Manager thêm tay (ADR-082), kèm thông báo `TASK_ASSIGNED` có tên project. Áp dụng khi giao mới, đổi người nhận hoặc đổi project;
   sửa trường khác (tiến độ, mô tả…) không đụng tới danh sách thành viên. Người đã thuộc project thì không thêm lại, không báo lại.
3. **Trong project, người nhận chọn từ thành viên workspace** (không chỉ thành viên project); người chưa thuộc project được ghi chú
   "sẽ được thêm vào project" ngay trong danh sách chọn. Ở màn Task, chọn cả project lẫn người nhận thì hiện gợi ý tương tự.
4. **Trang project hiện task của nó** (`GET /workspaces/{id}/tasks?project_id=`): Manager thấy mọi task của project; Kỹ sư / Người duyệt chỉ
   thấy task giao cho mình (cùng luật của màn Task).
5. **Project lưu trữ không nhận người mới.** Giao task mới vào project lưu trữ vẫn bị từ chối như trước; đổi người nhận của task cũ sang
   người chưa thuộc project lưu trữ trả 409 `PROJECT_ARCHIVED` (cả thao tác bị hoàn tác trong cùng transaction); đổi sang người đã thuộc project thì vẫn được.

## Hệ quả

- Không đổi schema, không có migration. Khoá theo thứ tự workspace → task → project (cùng thứ tự của các luồng quản lý project) nên không bế tắc.
- Gỡ người khỏi project: task chưa xong của họ trong project về chưa giao ai sau khi Manager xem và xác nhận (ADR-084).
- Xóa project đặt `project_id` của task về NULL (FK `ON DELETE SET NULL`, như trước) và xóa các thông báo `PROJECT` trỏ tới nó (ADR-082).

## Chưa làm

- Chưa sửa hoặc xóa task ngay trong trang project; việc đó vẫn ở màn Task của workspace.
