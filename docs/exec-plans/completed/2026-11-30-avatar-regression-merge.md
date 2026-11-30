# Ảnh đại diện, regression và gộp main

- Lưu ảnh mới và URL trong cùng transaction MySQL; giữ khả năng đọc ảnh cũ trên đĩa, không tự xóa dữ liệu cũ.
- Kiểm rollback và dữ liệu ngoài phạm vi trên MySQL demo, kiểm trang regression với payload đúng hợp đồng.
- Chạy Redis và CARLA thật trong môi trường riêng, dọn tài nguyên thử nghiệm.
- Gộp main vào nhánh local, xử lý xung đột, chạy lại kiểm thử liên quan.

## Bằng chứng tạm thời

- MySQL 8.4 / Redis 7.4 và CARLA 0.9.16 riêng: `CarlaApiDemoMysqlTest` đạt, gồm đọc ảnh cũ, rollback thay/xóa, xác nhận thay/xóa, baseline, quyền vai trò, video, hủy và xóa run. Migration 031 chạy hai lần trên schema demo thành công.
- `AvatarServiceTest,RepoDocsTest` 10/10; frontend lint và `tsc --noEmit` đạt; browser fixture trang regression có số liệu ở desktop/320px đạt cho bốn role kỹ thuật, không có lỗi JavaScript trong trang được kiểm.
- CARLA trở về asynchronous và 0 actor, tiến trình riêng và container MySQL/Redis demo đã dừng/xóa. Thư mục `target/carla-api-isolated-demo-third` còn lại: bộ kiểm duyệt tự động từ chối cả lệnh xóa đệ quy lẫn một file cụ thể với lý do `blocked by policy`.
- Đã fetch `origin/main` tại `bb299fb6`; chưa merge vì yêu cầu dọn sạch trước. `git merge-tree` dự đoán 10 file xung đột. Các thay đổi công việc chưa commit, dữ liệu khác được giữ nguyên.

## Kết quả sau gộp

- Người dùng đã xóa thư mục demo, xác nhận không còn thư mục, container và tiến trình thử nghiệm.
- Gộp `origin/main` bb299fb6: giữ ảnh đại diện theo quyền, chọn biến thể CARLA và chế độ chỉ đọc project lưu trữ; thêm đính kèm chat, quản trị xe, hướng dẫn và quyền làm tiếp project cá nhân theo ADR-076/077. Menu ảnh có ngôn ngữ/giao diện, giữ đăng xuất sidebar và dùng nút/đường dẫn rõ ràng cho bảng. Nhóm Quản lý đứng trước Quy trình 5 bước theo yêu cầu tiếp theo.
- Java `mvnw -B test`: 1.744 test, 0 lỗi, 80 bỏ qua. Worker: 101 pytest và Ruff đạt. `FamilyArchiveMysqlTest` đạt trên MySQL tmpfs riêng, gồm khóa ghi đồng thời và bảo toàn project khác; container đã xóa. Migration 030 rồi 031 trên schema cũ MySQL riêng tạo đủ 41 bảng; container đã xóa.
- Browser fixture: 7/7 bộ quản trị, điều hướng/menu năm vai trò ở desktop và 320 px, regression có dữ liệu, CARLA scope 320 px, thao tác workspace và tám trạng thái quyền project đều đạt. Đã chụp và xem desktop/mobile; không có thiết kế Figma để đối chiếu, chưa kiểm auth và UI với backend thật sau gộp. CARLA thật chỉ chạy trước gộp như trên; chưa chạy lại sau gộp.
- Đã đọc AGENTS, CLAUDE, frontend/AGENTS, hướng dẫn đổi gói, tài liệu auth/security/schema/CARLA, ADR-043/055/076/077 và kế hoạch baseline. Một số phần lịch sử trong CLAUDE/exec plan vẫn nêu xosc15 hoặc thấp hơn; code và AGENTS hiện dùng xosc16.
