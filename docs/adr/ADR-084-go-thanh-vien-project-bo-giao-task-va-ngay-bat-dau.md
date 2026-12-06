# ADR-084 — Gỡ thành viên project: Manager xem task còn dở rồi xác nhận, task về chưa giao; ngày bắt đầu tính từ lúc có người phụ trách

**Trạng thái:** Accepted 04/12/2026 theo yêu cầu người dùng (chọn cách "gỡ và bỏ giao").
Bổ sung ADR-083; cần migration 039.

## Bối cảnh

ADR-083 giữ quy tắc "task có project và người nhận thì người nhận là thành viên project". Gỡ một người khỏi project mà vẫn để task chưa xong giao cho họ
làm hai danh sách lệch nhau. Task cũng chưa có khái niệm "ngày bắt đầu": task giao sau (hoặc bỏ giao rồi giao lại) không có mốc nào ngoài ngày tạo.

## Quyết định

1. **Gỡ thành viên còn task chưa xong → Manager xem rồi xác nhận.** Bấm "Gỡ" mở hộp thoại liệt kê từng task chưa xong của người đó trong project
   (trạng thái, tiến độ, ngày bắt đầu, hạn). Người không còn task chưa xong thì gỡ như trước (xác nhận một dòng).
2. **Gỡ thì các task chưa xong về "chưa giao ai"**: `assigned_to_user_id` và `started_at` về NULL, tiến độ và trạng thái giữ nguyên (cùng cách khi bớt khỏi
   workspace). Task `DONE` giữ người làm để còn lịch sử. Người bị gỡ nhận thông báo `SYSTEM` nêu số task đã chuyển về chưa giao.
3. **Xác nhận có số task.** `DELETE .../members/{userId}?confirm_open_tasks=N`: N là số task chưa xong Manager đã xem. Số thực tế khác N (có task vừa được
   giao thêm hoặc vừa xong từ lúc xem) thì trả 409 `MEMBER_OPEN_TASKS_UNCONFIRMED` và không đổi gì; giao diện tải lại danh sách để xác nhận lại.
   `GET .../members/{userId}/open-tasks` trả danh sách để xem trước. Cả hai chỉ Manager được giao.
4. **Ngày bắt đầu của task = lúc người phụ trách hiện tại được giao** (cột `workspace_tasks.started_at`, migration 039):
   - tạo task không giao ai: trống; giao ngay khi tạo: bắt đầu từ lúc tạo;
   - chưa giao → có người, hoặc đổi sang người khác: tính lại từ lúc đó;
   - bỏ người nhận (Manager sửa task, bớt khỏi workspace, gỡ khỏi project): trống;
   - sửa trường khác (tiến độ, mô tả…) hoặc giữ nguyên người nhận: giữ nguyên.
   Hiển thị ở cột "Bắt đầu" (màn Task, trang project) và chi tiết task; task chưa có người phụ trách hiện "—".
5. Task vẫn tạo được mà không giao ai và giao sau (đã có từ trước); giao sau cho người chưa thuộc project thì người đó được thêm vào project (ADR-083).

## Hệ quả

- Migration 039: thêm cột `started_at DATETIME NULL`; task đang có người nhận lấy `created_date` làm mốc (không có dữ liệu chính xác hơn), task chưa giao giữ NULL.
  DB dựng mới từ `01_schema.sql` đã có cột.
- Đổi người nhận trực tiếp (người này → người khác) cũng đặt lại ngày bắt đầu: coi là người phụ trách mới bắt đầu từ lúc được giao. Tiến độ cũ được giữ.
- Xóa người dùng (FK `SET NULL` ở `assigned_to_user_id`) không đụng `started_at`; trường hợp này không đi qua giao diện.

## Chưa làm

- Chưa lưu lịch sử các lần giao / bỏ giao của một task; chỉ giữ mốc của người phụ trách hiện tại.
