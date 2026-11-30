# Phase 01 — Yêu cầu cấp tài khoản hệ thống

> **Cập nhật 01/12/2026 (gộp vào main):** migration `033`/`034`/`035` của nhánh `fix/main-bussinessflowChuvv` đổi số thành `035_2026-12-01_account_requests.sql`, `036_2026-12-01_account_request_delivery.sql`, `037_2026-12-01_simulation_run_repetition_index.sql` vì main đã có 033 (ẩn model xe, ADR-080) và 034 (ứng viên tối ưu chưa chọn về DRAFT); ADR-080 của nhánh đổi thành [ADR-081](../../adr/ADR-081-cap-tai-khoan-hang-loat-kich-hoat.md). Số cũ trong phần thân là số trước khi gộp.

Ngày 01/12/2026. Nền triển khai: `main` tại `06ee345f47bbcac5d89af54c849b2c1ea968bf08`; working tree sạch khi bắt đầu. Đã đọc AGENTS, bảng tài liệu CLAUDE, schema/migrations, ADR-078 và code auth, admin, quyền, notification, workspace. Đây là luồng cấp tài khoản mới, độc lập với luồng yêu cầu thay đổi vai trò và membership workspace của ADR-078.

## Phạm vi và contract

- Migration `033_2026-12-01_account_requests.sql` thêm `users.personal_email`, `users.must_change_password`, hai bảng `account_requests` và `account_request_items`; `01_schema.sql` dành cho DB mới đã đồng bộ. Không tự áp dụng migration lên DB đang sử dụng. Bản sao lưu và đối chiếu lịch sử migration cần thực hiện trước khi vận hành production.
- `pending_personal_email` nullable, unique giúp ngăn hai ticket đang chờ cùng email khi gửi đồng thời. Khi từ chối, trường này được giải phóng cùng transaction. `users.personal_email` unique cho các tài khoản mới sau này; email đăng nhập vẫn là `users.email`. Không lưu mật khẩu. Phase 02 khi duyệt cần khóa ticket, kiểm lại email và giải phóng reservation trong cùng transaction, bảo đảm tạo tài khoản đúng một lần; phải xử lý riêng việc gửi mail/retry an toàn.
- Manager xác thực: `POST /api/v1/vehicsim/account-requests/preview` nhận multipart `file`; `POST /account-requests` nhận `file`, `title`, `description`; `GET /account-requests`, `GET /account-requests/{id}`, `GET /account-requests/{id}/attachment`, `GET /account-requests/template`. Tất cả yêu cầu role MANAGER, mỗi Manager chỉ xem file/ticket do mình gửi.
- Admin: `GET /api/v1/vehicsim/admin/account-requests`, `GET /admin/account-requests/{id}`, `GET /admin/account-requests/{id}/attachment`, `POST /admin/account-requests/{id}/reject` với JSON `{"reason":"..."}`. API danh sách nhận `page` bắt đầu từ 0, `size` 1–100, `search`, `status`; trả `items`, `page`, `size`, `total`. Detail trả metadata và `items`; file gốc chỉ có trong API attachment. ID người gọi lấy từ phiên xác thực; không nhận workspace/project.
- Preview trả `items` đã parse, không ghi DB. Lỗi file hoặc từng dòng trả HTTP 400 với `detail`, `errors` gồm `rowNumber`, `column`, `message`; dòng 0 là lỗi toàn file. Email không sử dụng được trả lý do chung, không phân biệt tài khoản hiện hữu với ticket đang chờ. Title, description và lý do bắt buộc. Chỉ `.xlsx` tối đa 5 MiB, một sheet và 500 dòng, đúng năm cột, không formula, macro hoặc external link. Giới hạn giải nén để giảm nguy cơ ZIP bomb; file gốc và item ghi cùng transaction. Gửi ticket thông báo SYSTEM cho Admin đang hoạt động; từ chối ghi lý do và thông báo Manager trong cùng transaction.
- Phase 01 không có endpoint duyệt, không tạo tài khoản, không gửi email hay thêm membership, không thay frontend, login/register/forgot password hoặc workflow ADR-078.

## Giới hạn cần tiếp tục

- Parser từ chối file có quá 5.000 ô, dòng hoặc chuỗi vật lý trước khi nạp workbook, kể cả ô/dòng chỉ dùng định dạng. Khi gặp giới hạn này, cần dùng lại file mẫu. Giới hạn không chứng nhận toàn bộ nguy cơ cạn bộ nhớ đã được loại bỏ.

- Kiểm tra email hiện có khi preview/create là kiểm tra tại thời điểm gọi; một luồng tạo tài khoản khác đồng thời có thể tạo tài khoản sau lúc kiểm tra. Reservation chỉ bảo vệ giữa các ticket. Phase 02 phải kiểm tra lại ngay khi duyệt, dựa vào unique DB và xử lý xung đột giao dịch; không coi preview là bảo đảm cấp tài khoản. Preview chỉ dành cho Manager, có rate limit và trả lỗi chung; dù vậy kết quả hợp lệ/không hợp lệ vẫn tiết lộ rằng email có hoặc chưa có xung đột, cần đánh giá privacy với nghiệp vụ.
- Chưa có enforced change-password/login hay cấp thông tin đăng nhập: `must_change_password` chỉ là trường nền cho Phase 02. Không khẳng định dữ liệu/cấu hình mail hay DB production đã được thay đổi.
- Test MySQL 033 dùng schema tối thiểu riêng và chỉ bật với DB localhost rỗng tên dành riêng; không thay thế kiểm thử đầy đủ chuỗi migration và hệ thống production.

## Kiểm chứng

- Build Java 21 từ source với output riêng trong `target`: full backend regression **2.168 bài, 2.092 PASS, 76 SKIP, 0 failure/error**. Trong đó `AccountRequestExcelParserTest` 8/8, `AccountRequestServiceTest` 8/8, `AccountRequestSecurityTest` 6/6, `AdminSecurityTest` 7/7 và `ArchitectureRulesTest` 6/6 PASS. Security test dùng MockMvc; service test dùng mock, không phải integration DB thật.
- `AccountRequestMigrationMysqlTest` 1 SKIP: Docker engine không khả dụng, không có MySQL cô lập; chưa xác minh migration, SQL kiểm trùng theo lô hay rollback với MySQL thật. Test opt-in đã chuẩn bị để kiểm user cũ, reservation, từ chối và rollback trên schema tối thiểu khi có DB riêng; không tính SKIP là PASS.
- Lượt đầu full regression phát hiện repository phụ thuộc ngược service; đã sửa phụ thuộc và chạy lại toàn bộ thành công. `git diff --check` được kiểm trước bàn giao.

Không commit, push, deploy hoặc sửa `.env`.
