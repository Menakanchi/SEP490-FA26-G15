# Ngăn gửi báo cáo cho task đã hoàn thành

Ẩn lựa chọn task hoàn thành khỏi hai biểu mẫu và khóa nút báo cáo tại danh sách task. Backend từ chối cả JSON và multipart gắn task DONE; lock row theo workspace/project/người nhận và trạng thái trước khi ghi để xử lý duyệt/đổi người nhận đồng thời. Báo cáo không gắn task và các task chưa hoàn thành giữ luồng cũ.

Đã đối chiếu AGENTS, frontend/AGENTS, CLAUDE, ADR-038 và mã task/báo cáo hiện tại; quy định API task hoàn thành cập nhật từ yêu cầu mới. Không đổi schema hay deploy.

Kiểm chứng: 57 test backend PASS; TypeScript, lint và build frontend PASS. Browser HTTP fixture cho Engineer và Reviewer xác nhận nút báo cáo bị khóa, task DONE không còn trong hai biểu mẫu và task đang làm vẫn chọn được; fixture không phải backend thật. MySQL 8.4 cô lập với hai transaction kiểm tra task hoàn thành đồng thời: câu khóa đợi commit và từ chối task DONE; không thay DB nhóm.
