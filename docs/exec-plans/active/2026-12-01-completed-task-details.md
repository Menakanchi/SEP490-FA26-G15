# Khóa chỉnh sửa task hoàn thành và xem chi tiết

- Chặn Manager sửa task `DONE` ở service; giữ khóa kiểm tra đồng thời để không ghi đè task vừa hoàn thành. Thành viên đã bị chặn cập nhật task hoàn thành. Thao tác xóa và nộp báo cáo giữ quy định hiện hành.
- Hiện trạng thái hoàn thành chỉ đọc trên trang workspace, khóa nút sửa/tiến độ; bổ sung nút chi tiết cho Manager và cho Engineer/Reviewer trong nhiệm vụ của mình. Quyền xem dựa trên danh sách và API hiện có.
- Kiểm thử: 63 test backend PASS (bao gồm cập nhật task hoàn thành và kiểm thay đổi đồng thời); lint, typecheck, build frontend PASS. Browser với HTTP fixture kiểm chi tiết và trạng thái chỉ đọc cho Manager, Engineer, Reviewer PASS; không phải E2E backend/DB thật. Không thay schema, deploy hoặc DB.
