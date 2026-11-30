# Manager thêm Engineer / Reviewer vào workspace

## Phạm vi

- Tìm chính xác email của tài khoản đang hoạt động; thêm Engineer / Reviewer với role hiện có, không cho đổi role qua thao tác thêm.
- Experiencer vẫn được cấp role như ADR-045; nguồn gốc role được giữ khi người đó tham gia workspace khác, để trả role sau khi rời workspace cuối.
- Chỉnh bố cục phần thành viên trên màn hình hẹp; không đổi schema hay dữ liệu hiện có.

## Kiểm chứng 30/11/2026

- Đã đọc `CLAUDE.md`, ADR-035, ADR-038, ADR-045, hướng dẫn đổi tên gói, quy tắc đặt tên và `frontend/AGENTS.md`. ADR-045 cũ chỉ cho thêm Experiencer; khối cập nhật ghi lại quyết định mới.
- `mvnw.cmd -B -Dtest=EngineerProjectPermissionsMysqlTest#managerAddsExistingRolesThroughRealBrowser,WorkspaceServiceTest,WorkspaceSecurityTest,RepoDocsTest test`: 45 test đạt.
- MySQL 8.4 và Redis 7.4 loopback riêng, MySQL tmpfs; backend thật và Edge/Chromium thật đăng nhập Manager demo, thêm và bớt từng role tại 1440 px và 320 px; role do Admin cấp và workspace đối chứng giữ nguyên. Frontend chuyển mọi API tới backend demo.
- `npm run lint`, `npx tsc --noEmit`: đạt. Ảnh chụp được xem; không có Figma để đối chiếu.
- Container demo, backend thử và frontend thử đã dừng. Chính sách môi trường chặn xóa `C:\Users\trung\AppData\Local\Temp\vsos-member-ui-20261130`, còn ảnh và log demo cần người dùng xóa thủ công. Container khác được giữ nguyên.
