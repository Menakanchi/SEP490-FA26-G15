# Manager quản lý project workspace

- Manager được giao workspace tạo và quản lý project thuộc workspace đang hoạt động; Kỹ sư không tạo hoặc sửa project workspace.
- Giữ quyền project cá nhân và phạm vi truy cập project hiện tại của thành viên; giữ quyền Manager quản lý thành viên và giao task.
- Giữ chức năng Admin tạo tài khoản hiện có, kiểm tra lại phân quyền.
- Kiểm tra quyền API, giao dịch, workspace khác, project cũ và giao diện; không sửa dữ liệu hiện có.

## Kết quả và giới hạn

- API quản lý đặt dưới workspace, khóa workspace và project để kiểm lại Manager được giao; project do người khác tạo trước đây
  vẫn được quản lý. Project có báo cáo công việc không thể xóa, task không có báo cáo được giữ nhưng bỏ liên kết project.
- Không đổi schema; giữ project cá nhân của người đã đổi role theo ADR-076. ADR-064 trước đây cho Kỹ sư tạo project,
  nay thay bằng ADR-079. Admin đã có màn và API tạo tài khoản; không thêm luồng trùng.
- Đã đọc CLAUDE.md, frontend/AGENTS.md, hướng dẫn đổi package, quy tắc đặt tên, ADR-064/071/075/076,
  kiến trúc và kế hoạch project cá nhân; khác biệt nêu tại ADR-079.
- Test quyền/service, MySQL 8.4 và Redis demo qua HTTP thật: Manager tạo/sửa/lưu trữ/mở lại/xóa project demo,
  thêm thành viên và giao task; từ chối Engineer và Manager khác; giữ project khác, bảo vệ báo cáo; Admin tạo tài khoản và đăng nhập.
- Chromium 320/1440 với API fixture kiểm tạo/sửa và chặn nút tạo của Engineer; đã xem ảnh màn hình.
- Kiểm thử trình duyệt thật nối backend và MySQL/Redis demo cách ly: Admin tạo tài khoản Engineer và Admin,
  tài khoản Admin mới đăng nhập; Manager thêm Engineer, tạo/sửa project và giao task; Engineer không thấy nút tạo/sửa
  và API từ chối tạo/sửa. Workspace/project đối chứng không đổi. Hai container và dữ liệu demo được dọn sau thử.
  Phép thử đầu dùng sai bộ chọn task, phép thử tiếp theo đóng context khi còn tải ảnh; đã sửa bộ thử và chạy lại đạt.
- Chưa đối chiếu Figma hoặc chạy toàn bộ test của repo.
