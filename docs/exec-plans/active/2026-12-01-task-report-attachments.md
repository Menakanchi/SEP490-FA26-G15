# Duyệt báo cáo và đính kèm tệp công việc

> **Cập nhật 01/12/2026 (gộp vào main):** migration `036_2026-12-01_task_report_attachments.sql` của plan này đổi số thành `038_2026-12-01_task_report_attachments.sql` vì main đã dùng 033–037; “migration 036” trong phần thân là số trước khi gộp.

Manager duyệt báo cáo gắn task thì xác nhận task hoàn thành; Engineer và Reviewer được gửi tệp kèm báo cáo, Manager và người nộp được tải theo quyền báo cáo. Giữ báo cáo không gắn task, link cũ và quyền workspace. Kiểm tra atomicity, bảo vệ dữ liệu, giới hạn upload, phân quyền, file cũ, UI và test MySQL cô lập; không áp migration vào DB nhóm.

Đã đối chiếu AGENTS, CLAUDE, ADR-038, schema và code workspace hiện tại. ADR-038 còn ghi chưa có API workspace, nhưng source hiện đã có.

## Kết quả

- Khi duyệt báo cáo gắn task cùng project/workspace, task chuyển DONE và 100% cùng transaction; từ chối hoặc báo cáo không gắn task không đổi task. Nếu task đã giao lại cho người khác thì từ chối duyệt, giữ báo cáo chờ và yêu cầu kiểm tra; tránh ghi đè tiến độ khi Manager sửa đồng thời.
- Một báo cáo có thể kèm một tệp tối đa 5 MiB, các loại như giao diện liệt kê; lưu bytes trong DB cùng transaction. Quyền tải theo quyền báo cáo: Manager workspace và người nộp còn là thành viên. Đường dẫn đính kèm cũ được giữ. API multipart và JSON cũ cùng được hỗ trợ.
- 63 test Java nghiệp vụ/quyền PASS, 5 test tài liệu PASS sau khi bổ sung từ điển cột; lần đầu test tài liệu phát hiện thiếu bảng cột, đã sửa. Build frontend, lint/typecheck và browser với fixture HTTP PASS. Browser fixture không phải E2E backend thật.
- MySQL 8.4 cô lập: tạo schema mới đầy đủ thành công; migration 036 chạy trên schema tối thiểu với báo cáo có sẵn, nội dung và file giữ đúng; test SQL duyệt, rollback, giao lại và cạnh tranh hai phiên PASS. Không thay DB nhóm; chưa xác minh toàn chuỗi API với MySQL, SMTP hoặc production.
- Khi triển khai cần kiểm lịch sử migration, sao lưu và áp migration 036 lên DB hiện có trước backend mới; schema mới đã chứa bảng và không chạy lại migration. Chưa commit/push/deploy.
