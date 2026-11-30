# Giảm chi phí xử lý MOBO

> **Cập nhật 01/12/2026 (gộp vào main):** migration `033`/`034`/`035` của nhánh `fix/main-bussinessflowChuvv` đổi số thành `035_2026-12-01_account_requests.sql`, `036_2026-12-01_account_request_delivery.sql`, `037_2026-12-01_simulation_run_repetition_index.sql` vì main đã có 033 (ẩn model xe, ADR-080) và 034 (ứng viên tối ưu chưa chọn về DRAFT); ADR-080 của nhánh đổi thành [ADR-081](../../adr/ADR-081-cap-tai-khoan-hang-loat-kich-hoat.md). Số cũ trong phần thân là số trước khi gộp.

Kiểm tra luồng chạy campaign, lưu kết quả FA và các yêu cầu giao diện; giữ nguyên thuật toán, objective và kiểm chứng handoff. Tách hàng đợi điều phối campaign khỏi hàng đợi run thông thường, giữ khóa CARLA; giảm đọc dữ liệu lặp, gom truy vấn danh sách và giảm polling thừa. Thêm chỉ mục cho truy vấn đếm repetition qua migration 035.

Đã đọc AGENTS và frontend/AGENTS, CLAUDE, ADR-040/044/055 và kế hoạch 20/10. Kế hoạch mô tả mục tiêu lịch sử; kết quả hiện nay phải đối chiếu source và dữ liệu từng run.

- Build frontend, TypeScript và ESLint các file sửa: PASS. Browser MOBO dùng HTTP fixture PASS, gồm polling, đổi campaign và chọn ứng viên; không phải kiểm thử CARLA thật.
- Bộ Java build từ source/output riêng sau thay đổi cuối: 368 ca, 367 PASS, 1 SKIP; gồm MOBO, JSON intake, FA, handoff, lưu kết quả, executor và hủy run chờ khóa CARLA. MySQL test bị skip không tính là pass.
- MySQL 8.4 cô lập: hai truy vấn MOBO mới đúng trên dữ liệu tổng hợp, kể cả campaign rỗng, trạng thái hỗn hợp và project khác. Migration 035 trên bảng tối thiểu 10.000 dòng giữ nguyên count; EXPLAIN chọn chỉ mục mới (ước tính 10 thay vì 5.000 dòng). Đây không phải benchmark production hoặc nghiệm thu toàn schema.
- Campaign vẫn chạy lần lượt các lượt trong trial; CARLA vẫn chỉ dùng một phiên mô phỏng. Chưa đo thời gian end-to-end trên CARLA hoặc DB production, không suy ra mức tăng tốc thực tế. Không bỏ các kiểm tra provenance, tập FA và hash, cũng không bỏ thu thập camera hay thay thuật toán.
- Run bị hủy khi đang chờ khóa CARLA sẽ thoát trước khi mở worker; hủy campaign hiện vẫn chỉ đặt trạng thái campaign và chưa truyền hủy vào run đang chạy/chờ, nên phải chờ run hiện tại kết thúc.
- Migration 035 phải được áp dụng riêng cho DB đã tồn tại sau khi kiểm lịch sử và sao lưu theo quy trình triển khai; chưa áp vào DB của nhóm. Chỉ mục có chi phí ghi và thời gian tạo tùy kích thước bảng.
