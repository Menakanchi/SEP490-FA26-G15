# Kiểm thử ADMIN và project lưu trữ trên production

## Phạm vi

Người dùng ủy quyền tạo tài khoản ADMIN và project thử nghiệm riêng. Production
dùng đăng ký OTP và chưa có phiên ADMIN thử nghiệm; chuẩn bị hai tài khoản QA
riêng bằng bootstrap có kiểm soát, không đụng tài khoản hay workspace khác.
Mật khẩu ngẫu nhiên chỉ nằm trong bộ nhớ; khóa tài khoản QA sau thử nghiệm và
giữ project, họ và bằng chứng nguyên vẹn. Không in token hoặc mật khẩu.

Project cá nhân và họ do EXPERIENCER QA tạo qua API, lưu trữ qua API. ADMIN
bỏ qua header chọn project và dùng project nhóm ACTIVE mặc định: kết quả 404
khi xóa họ QA chứng minh cách ly phạm vi, không chứng minh nhánh khóa 409. Chủ
project gửi cùng DELETE để kiểm tra chặn project lưu trữ. So nội dung chính xác
trước/sau trên dữ liệu QA và kiểm tra sức khỏe dịch vụ.

## Tài liệu

Đã đọc AGENTS.md, CLAUDE.md, auth-security.md, ADR-064/075, ProjectController,
ProjectScope, ProjectAccess, FamilyService, schema và CreateAdmin.java. Script
CreateAdmin.java dùng đăng ký một bước, không phù hợp khi production dùng OTP.

## Kiểm tra

- [x] Kiểm thử quy trình trên dịch vụ và DB cách ly trước: ADMIN 404 do khác
  phạm vi, chủ project 409 PROJECT_ARCHIVED, bản chụp dữ liệu trùng khớp và
  hai tài khoản đã khóa, phiên bị từ chối.
- [x] Tạo dữ liệu QA trên production, chụp bằng chứng trước/sau.
- [x] Khóa tài khoản QA, xác nhận dữ liệu và trạng thái dịch vụ.

## Kết quả

- Production đang dùng đăng ký OTP, nên bootstrap có kiểm soát thêm đúng hai
  user QA mới bằng SQL; mật khẩu ngẫu nhiên không được lưu hoặc in. Sau đó API
  thật tạo project cá nhân `53`, họ `90` với hai biến thể, và lưu trữ project.
- ADMIN QA `79` được xác nhận đăng nhập và có role ADMIN. Context resolve sang
  project ACTIVE khác, dù gửi header project `53`; DELETE họ `90` trả 404.
  Đây là từ chối theo phạm vi, không phải bằng chứng nhánh trạng thái 409.
- Chủ EXPERIENCER QA `80` thử DELETE với project lưu trữ: 409
  `PROJECT_ARCHIVED`. Ba bản chụp project, họ, ba phiên bản và AEB version cùng
  số lượng dữ liệu phụ thuộc có SHA-256 giống nhau trước/sau hai lần thử.
- Project vẫn ARCHIVED, có một họ, một bản gốc, hai biến thể và một AEB version;
  không tạo run, phân tích hoặc tối ưu. Hai tài khoản QA đã khóa, hai token bị
  từ chối; không dùng hoặc thay workspace của người khác.
- `/health` và `/login` công khai trả HTTP 200. Bằng chứng, chỉ gồm dữ liệu QA
  và không chứa mật khẩu/token, lưu tại `D:\doan\vehicsim-prod-archive-qa-20261130\production`.
- Dịch vụ và container dùng diễn tập cách ly đã dừng. Không đổi khóa MFA,
  cấu hình, schema hay dữ liệu của các project khác.
