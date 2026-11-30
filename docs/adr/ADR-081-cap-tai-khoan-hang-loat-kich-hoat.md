# ADR-081 — Cấp tài khoản hàng loạt và kích hoạt

**Trạng thái:** Accepted theo yêu cầu Phase 02 ngày 01/12/2026; triển khai và kiểm thử theo báo cáo Phase 02. Không thay ADR-078 về membership workspace. Đổi số từ ADR-080 khi gộp main 01/12/2026 (main đã có ADR-080 ẩn model xe).

Manager gửi ticket cấp tài khoản hệ thống độc lập workspace/project. Admin duyệt; các tài khoản và reservation được cập nhật nguyên lô trong transaction. Email `@vehicsim.com` là tên đăng nhập, không phải mailbox được cấp. Tài khoản mới chỉ có quyền hạn chế tới khi xác minh personal email và đổi mật khẩu. Tài khoản cũ giữ cơ chế nhận OTP theo login email nếu không có personal email.

Sau commit, hàng đợi dựa trên item sử dụng claim có hạn và token chống ghi kết quả cũ. Mật khẩu tạm được sinh lại và hash trước mỗi lần gửi cho tài khoản chưa kích hoạt, không lưu plaintext; tài khoản đã kích hoạt không bị đổi mật khẩu khi gửi lại. SMTP success chỉ chứng minh server SMTP tiếp nhận. Khi timeout hoặc tiến trình dừng sau gửi, email có thể đến trùng hoặc đến muộn; không cam kết exactly-once. Admin có thể retry thất bại. Bản email gần nhất mới có mật khẩu hợp lệ.

Migration 036 (số cũ 034 trước khi gộp main) chỉ thêm lease và số lần thử; không thay migration lịch sử. MySQL, SMTP và Redis thật cần được kiểm chứng cô lập trước khi release. Bản demo có thể bật mật khẩu cấu hình `123456789` ngoài production cho lần thử đầu; retry hoặc phục hồi sau lỗi luôn dùng mật khẩu random mới. Production dùng random riêng từng tài khoản.
