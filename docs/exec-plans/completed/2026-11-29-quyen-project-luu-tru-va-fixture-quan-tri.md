# Quyền project lưu trữ và fixture quản trị

## Mục tiêu

- Đối chiếu quyền đọc/ghi project và workspace đã lưu trữ ở frontend và backend,
  đặc biệt thao tác xóa họ kịch bản của ADMIN; giữ nguyên dữ liệu hiện có.
- Sửa fixture quản trị để kiểm tra đúng các API được UI gọi, không che lỗi thật.
- Kiểm thử cách ly, triển khai phần cần thiết lên production, sau đó commit và
  đẩy các thay đổi thuộc phạm vi lên nhánh `fix/carla-MFA`.

## Tài liệu và phạm vi

Đã đọc AGENTS.md, CLAUDE.md, frontend/AGENTS.md, hướng dẫn đổi tên gói,
ADR-064, ADR-072, chỉ mục ADR, các kế hoạch project cá nhân/hành trình và
tech-debt tracker. Cần phân biệt project cá nhân lưu trữ không mở được với
project/workspace nhóm được xem lịch sử; đối chiếu hành vi thực tế trong code.
Không thay schema, dữ liệu, khóa hoặc thay đổi AEB đang làm dở của người khác.

## Công việc và kiểm chứng

- [x] Xác định điều kiện quyền ở API, dữ liệu context và UI; sửa điểm thiếu.
- [x] Chạy test backend và fixture trình duyệt với dữ liệu cách ly.
- [x] Dựng bản phát hành tách biệt, giữ các thay đổi ngoài phạm vi.
- [x] Kiểm tra production không xóa hay sửa dữ liệu thật; ghi lại giới hạn.

## Kết quả 30/11/2026

- Gộp fast-forward remote `dcd20e9f` vào `4dc5cea5`, giải quyết xung đột
  header bằng cách giữ cả nhãn truy cập và bố cục màn hẹp. Tham chiếu Git
  theo dõi remote bị hỏng được lưu bản sao trước khi lấy lại từ remote.
- Context UI chỉ cho role ghi khi `project_writable` là true; trường thiếu,
  lỗi context hoặc project lưu trữ đều không mở thao tác ghi. Backend đã
  kiểm trạng thái ở `ProjectAccess`; ADMIN hiện chọn project nhóm ACTIVE mặc
  định thay vì dùng header. Xóa họ kiểm lại project/workspace dưới khóa trong
  cùng transaction để chặn thay đổi trạng thái chen giữa kiểm tra và xóa.
- MySQL 8.4 riêng trên loopback: test kiểm project/workspace lưu trữ giữ dữ liệu,
  xóa project ACTIVE và khóa workspace tới commit; container thử đã dừng.
- Build cách ly: Java 1721 test, 0 lỗi, 79 bỏ qua; frontend lint, TypeScript,
  build, 82 test phân tích và 2 test lưới đạt; worker Ruff và 99 pytest đạt,
  2 pytest bỏ qua. Bộ quản trị 7/7 và các fixture kịch bản, MFA, Phân tích đạt.
- Production: frontend và backend `/health` / `/login` trả HTTP 200; DELETE
  chưa đăng nhập trả 401. UI xóa/readonly, quản trị và MFA được kiểm bằng HTTP
  fixture; chưa thử xóa hoặc kiểm quyền với tài khoản và dữ liệu thật.
- Tiến trình backend cũ thiếu biến khóa MFA; bản mới nạp lại khóa được bảo vệ
  đã có, kiểm độ dài và đối chiếu bản bảo vệ thành công, không xoay khóa.
- Không có Figma để đối chiếu; không chạy lại CARLA thật trong thay đổi này.
  Các thay đổi AEB/FamilyForm/Optimization chưa liên quan được giữ ngoài bản phát hành.
