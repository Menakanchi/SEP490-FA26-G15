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
