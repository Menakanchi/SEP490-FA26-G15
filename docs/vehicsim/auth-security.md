# Xác thực và triển khai MFA

MFA TOTP là tùy chọn theo tài khoản. Người dùng mở Hồ sơ, nhập mật khẩu hiện tại, thêm khóa vào ứng dụng xác thực, rồi nhập mã 6 số. Lưu 10 mã khôi phục ngay khi bật; mỗi mã chỉ dùng một lần. Có thể tạo lại mã bằng mật khẩu và mã TOTP hoặc mã khôi phục còn hiệu lực; việc này vô hiệu các mã cũ. Nếu không còn ứng dụng xác thực và không còn mã khôi phục, hệ thống chưa có quy trình khôi phục tự động: cần quy trình xác minh danh tính do quản trị vận hành, không được tự ý xóa dữ liệu MFA qua quên mật khẩu.

Khi đăng nhập, tài khoản chưa bật MFA nhận phiên sau khi mật khẩu hợp lệ. Với tài khoản đã bật, sau khi kiểm tra mật khẩu, API trả HTTP 401 với `code: MFA_REQUIRED` nếu thiếu hoặc sai mã; giao diện mở hộp thoại nhập TOTP hoặc mã khôi phục và gửi lại thông tin đăng nhập cùng mã. Chưa cấp phiên trước khi cả hai yếu tố hợp lệ. Yêu cầu thiếu mã sau khi đúng mật khẩu giải phóng lượt đang xử lý mà không xóa các lần sai trước; mã sai vẫn tính là lần đăng nhập thất bại. Mỗi yêu cầu vẫn chịu hạn mức theo IP.

Khóa TOTP mã hóa AES-256-GCM với `MFA_ENCRYPTION_KEY`: một khóa Base64 từ 32 byte ngẫu nhiên, lưu trong hệ quản lý bí mật và sao lưu riêng, giống nhau trên các instance. Không ghi khóa thật vào repo, log hoặc `.env.example`. Để trống hay sai độ dài thì không thể bắt đầu MFA; tài khoản đã bật vẫn bắt buộc MFA. Mất/đổi khóa làm TOTP không giải mã được; mã khôi phục còn dùng được. Chưa có cơ chế tự xoay khóa, không đổi khóa khi chưa có kế hoạch chuyển đổi.

TOTP dùng bước 30 giây, cho phép lệch một bước và từ chối bước đã dùng. Mật khẩu đúng và MFA hợp lệ mới cấp JWT; mã khôi phục lưu SHA-256 vì được sinh ngẫu nhiên 128 bit. Bật/tắt MFA tăng `auth_version`, thu hồi các phiên trước và cấp phiên mới. Bộ đếm Redis đặt chỗ nguyên tử cho các yêu cầu đăng nhập đang chạy; yêu cầu thành công xóa các lần sai đã ghi nhưng không xóa lượt đang xử lý.

Mỗi tài khoản có tối đa một JWT mới được cấp sau lần đăng nhập thành công mới nhất. Đăng nhập đúng mật khẩu và MFA tăng `auth_version` trong giao dịch đang giữ khóa hàng người dùng, vô hiệu các JWT trước đó; đăng nhập sai không đẩy phiên hiện tại ra. Hai đăng nhập đồng thời đều có thể nhận phản hồi thành công, nhưng chỉ token của giao dịch commit sau cùng còn hiệu lực. Đổi mật khẩu hoặc bật/tắt MFA cũng thay token và vô hiệu token cũ. Các request đã qua xác thực có thể hoàn thành; các bản sao của cùng một JWT không phân biệt được thiết bị.

Nếu kết nối mất lúc commit, phản hồi lỗi không cho biết chắc MySQL đã commit hay chưa: phiên trước có thể vẫn hợp lệ hoặc đã bị thay thế. Đăng nhập lại sau khi kết nối phục hồi để lấy token hiện hành; không tự suy ra kết quả từ lỗi mạng. Nếu dùng mã khôi phục MFA, mã đó có thể đã được tiêu thụ khi commit thành công dù không nhận được phản hồi; thử TOTP hợp lệ hoặc một mã khôi phục khác. Audit `auth.login` chỉ ghi `success` khi backend nhận được xác nhận commit; `unconfirmed` nghĩa là kết quả giao dịch chưa được backend xác nhận, không chứng minh rollback.

Khi Redis không truy cập được, giới hạn đăng nhập không được bỏ qua: yêu cầu đăng nhập trả lỗi máy chủ. Trong thử nghiệm mất kết nối trước khi đăng nhập, phiên trước và mã khôi phục không thay đổi, và `/auth/me` vẫn dùng được nếu MySQL còn hoạt động. Kết nối lại Redis rồi thử đăng nhập lại; các thao tác khác phụ thuộc Redis có thể không hoạt động trong thời gian gián đoạn.

JWT đã cấp trước khi nâng cấp vẫn được chấp nhận cho tới khi hết hạn, bị thu hồi hoặc tài khoản đăng nhập thành công lần tiếp theo. Vì không có sổ phiên cũ, trong thời gian chuyển tiếp một tài khoản có thể còn nhiều JWT hợp lệ. Để bảo đảm trần một phiên cho tất cả tài khoản trước khi mở hệ thống, chặn truy cập khi nâng cấp và đợi hết hạn tối đa của toàn bộ JWT cũ, hoặc chủ động thu hồi chúng bằng quy trình vận hành được phê duyệt. Không có dữ liệu nào bị tự động thay đổi khi nâng cấp. Tất cả instance phải chạy phiên bản mới: instance cũ vẫn có thể cấp JWT không tăng phiên bản.

Đăng xuất lưu SHA-256 của token trong MySQL; phiên khác không bị ảnh hưởng. Token cũ không có `jti` vẫn bị thu hồi bằng hash nguyên token. Token mới có ID ngẫu nhiên. Bảng thu hồi được kiểm mỗi request; DB lỗi thì từ chối xác thực (503), giao diện giữ phiên để thử lại. Các hash hết hạn được dọn khi đăng xuất, giữ thêm 24 giờ dự phòng; đồng bộ đồng hồ các backend. Request đã qua xác thực trước lúc đăng xuất có thể hoàn thành.

## Nâng cấp an toàn

1. Sao lưu và xác định migration đã áp dụng. Nếu thiếu thì áp dụng 026 trước, sau đó 027 và 028 theo thứ tự; không xóa volume hoặc dữ liệu. 027–028 là bổ sung và có thể chạy lại. Bản schema mới đã có các bảng này.
2. Cấu hình và sao lưu `MFA_ENCRYPTION_KEY`, `JWT_SECRET` riêng, đồng nhất trên các instance; đồng bộ thời gian. Chưa cấu hình khóa thì không bật MFA.
3. Chặn truy cập trong thời gian chuyển đổi, cập nhật **tất cả** backend và frontend, sau đó kiểm đăng nhập, đăng xuất và trạng thái MFA trước khi mở lại. Backend cũ không đọc bảng thu hồi hoặc MFA, nên chạy song song phiên bản cũ có thể bỏ qua cả hai bảo vệ.
4. Không rollback về backend cũ trong khi còn tài khoản bật MFA hoặc JWT đã thu hồi còn hạn: code cũ không thực thi các quy tắc này. Để rollback phải chặn đăng nhập, lên kế hoạch xử lý phiên và MFA với người vận hành, giữ nguyên bảng/khóa và dữ liệu, rồi xác nhận bảo vệ tương đương trước khi mở lại.

Backend đang chạy trên máy người dùng không được tự động đổi cấu hình, nâng DB hay khởi động lại bởi thay đổi mã nguồn. Cần sao lưu và thực hiện quy trình triển khai riêng.

Tài liệu tham chiếu: [RFC 6238](https://www.rfc-editor.org/info/rfc6238/), [NIST SP 800-63B](https://pages.nist.gov/800-63-4/sp800-63b.html), [OWASP MFA Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Multifactor_Authentication_Cheat_Sheet.html).

## Ảnh đại diện (30/11/2026)

- Ảnh mới lưu trong MySQL (`user_avatars`, migration 031) cùng transaction với `users.avatar_url`, có dạng `/api/v1/avatars/<id>?v=<mã băm>`. Ảnh cũ ở `<dataRoot>/avatars/<userId>` vẫn đọc được nếu chưa có ảnh trong bảng; file cũ được giữ lại và không còn hiển thị sau khi người dùng xóa hoặc thay ảnh.
- `PUT`/`DELETE /api/v1/auth/me/avatar` cần đăng nhập; chỉ nhận PNG, JPEG, WebP tối đa 300 KB, kiểu ảnh suy từ chữ ký file chứ không tin Content-Type.
- `GET /api/v1/avatars/{userId}` cần đăng nhập; chỉ chính chủ, ADMIN và người chung workspace (thành viên hoặc Manager) xem được, người khác nhận 404 như khi chưa có ảnh. Có ETag. Thẻ `img` không gửi được Bearer nên frontend tải ảnh bằng `fetch` kèm token rồi dùng blob URL (`UserAvatar`); chưa có ảnh hoặc không đủ quyền thì hiện chữ cái đầu.
- Ảnh cũ chỉ nằm trong trình duyệt của từng người không tự chuyển lên máy chủ; cần chọn lại ảnh một lần.
- Trước khi nâng backend, sao lưu DB và file ảnh cũ, áp dụng migration 031. Cập nhật đồng thời các backend: bản cũ không đọc ảnh trong MySQL và không được chạy song song với bản mới. Nếu rollback về bản cũ, ảnh đã tải bằng bản mới sẽ không hiển thị; giữ bảng và file cũ để có thể nâng lại, không tự xóa dữ liệu.
