# Hộp thoại MFA khi đăng nhập

- Chỉ hỏi MFA sau khi mật khẩu đúng và tài khoản đã bật MFA; không tiết lộ trạng thái MFA chỉ từ email.
- API trả mã lỗi ổn định, giữ hỗ trợ client/backend cũ; không cấp phiên cho đến khi đủ hai yếu tố.
- Lượt chờ mã không được xóa các lần sai trước; mã sai vẫn bị giới hạn. Kiểm giao diện với dữ liệu thử cách ly.

## Kiểm chứng

- `AuthPrivacyTest`, `MfaTotpTest`, `OtpAtomicRedisTest`: 20 test đạt với Redis demo riêng; gồm bảo toàn số lần sai và lượt đang xử lý khi chờ mã.
- `MfaHttpMysqlTest`: 3 test đạt với MySQL/Redis demo riêng; kiểm mã `MFA_REQUIRED`, không cấp token khi thiếu MFA, sai mật khẩu không trả mã này, mã khôi phục và bảo vệ phiên.
- Frontend: lint, TypeScript, `next build --webpack` và `test:login-mfa` đạt; kiểm hai nhánh đăng nhập, sai mật khẩu/mã, quay lại và ảnh hộp thoại trên dữ liệu giả lập. Không dùng tài khoản hoặc DB production; chưa đối chiếu Figma.
- Đã đọc `AGENTS.md`, `CLAUDE.md`, `frontend/AGENTS.md`, hướng dẫn đổi gói, tài liệu Next.js client component, `auth-security.md`, ADR index và kế hoạch MFA trước đó. Tài liệu trước chỉ mô tả nhập mã MFA cùng lần đăng nhập; nay API và UI hỗ trợ thêm bước hộp thoại như mô tả mới.

## Triển khai production 29/11/2026

- Đã triển khai backend và frontend trên máy phục vụ tunnel `vehicsim.com`; frontend build với `NEXT_PUBLIC_API_URL=https://api.vehicsim.com`. Bản build đầu nhầm trỏ `localhost:8001`, gây `Failed to fetch`; đã thay bằng bản build đúng và kiểm CORS của origin `https://vehicsim.com` thành công, không đổi danh sách CORS.
- Kiểm trình duyệt qua domain công khai bằng tài khoản thử tạm thời: đăng nhập không MFA thành công; bật MFA cho tài khoản thử, xác nhận hộp thoại xuất hiện, mã sai bị từ chối và mã hợp lệ đăng nhập thành công. Tài khoản thử và dữ liệu MFA của nó đã xóa; không sửa tài khoản thử có sẵn của người dùng.
- Giữ bản build trước để khôi phục. Script vận hành nằm ngoài repo trong `D:\doan\vehicsim-mfa-release-20261129`; cách khởi động và giới hạn môi trường được ghi trong `OPERATIONS.md` tại đó. Không áp dụng migration. Chưa kiểm tra quy trình khởi động lại toàn máy hoặc các instance khác.
