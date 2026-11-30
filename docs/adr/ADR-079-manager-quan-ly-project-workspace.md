# ADR-079 — Manager quản lý project workspace

**Trạng thái:** Accepted 30/11/2026 theo yêu cầu người dùng.
Thay phần Kỹ sư tạo project của ADR-064 và bổ sung quyền quản lý project vào ADR-071/075.

- Manager được giao workspace đang hoạt động tạo, sửa, lưu trữ, mở lại và xóa project trong workspace đó,
  kể cả project do người khác tạo trước đây. Xóa tiếp tục kiểm tra tên, việc đang chạy, transaction và hàng đợi dọn file.
- Kỹ sư không tạo hoặc quản lý project workspace; vẫn làm việc kỹ thuật trong project workspace mình tham gia.
- Thành viên workspace giữ quyền truy cập các project của workspace; không chuyển sang cấp quyền từng project.
- Project cá nhân đã có của Kỹ sư/Reviewer vẫn theo ADR-076. Experiencer vẫn tạo và quản lý project cá nhân.
- Manager thêm thành viên và giao task theo quyền workspace hiện hành; Admin tiếp tục tạo tài khoản.
- Không đổi schema hoặc dữ liệu cũ; không tự chuyển người tạo project hay membership.
