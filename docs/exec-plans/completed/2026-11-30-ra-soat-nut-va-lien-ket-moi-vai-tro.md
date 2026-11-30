# Rà soát nút và liên kết theo màn và vai trò

## Mục tiêu

- Rà 50 route cùng các thành phần dùng chung của ADMIN, MANAGER, ENGINEER,
  REVIEWER và EXPERIENCER; phân biệt nút thao tác với liên kết điều hướng.
- Hành động hiện hình nút; liên kết chữ có gạch chân hoặc mũi tên, kể cả menu;
  giữ phân quyền, hành vi, dữ liệu và API. Không sửa các tệp AEB/FamilyForm
  đang có thay đổi ngoài phạm vi.
- Kiểm thử desktop/mobile bằng fixture cho từng role, chạy các cổng liên quan,
  triển khai frontend cách ly và kiểm lại domain production.

## Tài liệu

Đã đọc AGENTS.md, CLAUDE.md, frontend/AGENTS.md, tài liệu Next.js 16 về Link,
ADR index, tech-debt tracker và kế hoạch thống nhất thao tác trước đó; các tài
liệu chuyên biệt sẽ được ghi kèm bằng chứng sau khi đối chiếu.

## Kết quả 30/11/2026

- Rà nguồn 50 route và các thành phần chung theo nhóm kỹ thuật,
  quản trị/workspace, xác thực/project. Thêm viền hoặc nền cho các thao tác;
  liên kết điều hướng có gạch chân hoặc mũi tên; thay hàng bảng có click bằng
  liên kết tên thực sự, giữ điều hướng bàn phím. Các file AEB/FamilyForm có
  thay đổi riêng không được đưa vào bản phát hành.
- Đọc thêm tài liệu bảo mật xác thực và kế hoạch thống nhất thao tác trước đó;
  tài liệu không thay thế kiểm tra vai trò và màn hình thực tế. Không có Figma
  để đối chiếu.
- `npm run lint`, `npx tsc --noEmit --incremental false` và bản build Next.js
  webpack cách ly đạt. Fixture trình duyệt kiểm tra thanh điều hướng của năm
  vai trò ở desktop, menu thu gọn và 320 px; nhóm quản trị/workspace, kỹ thuật,
  xác thực, project, đăng nhập MFA và nhãn kịch bản đạt. Hồi quy quản trị đạt
  7/7, scenario-grid đạt 2/2, phân tích đạt 82/82 unit và các suite overview,
  playback, results, v3, database input khi chạy riêng.
- `analysis-workflow-ui` được sửa fixture `/auth/logout` trả 204 như controller.
  Các bước nghiệp vụ chạy đến cuối, nhưng test vẫn FAIL vì cảnh báo WebGL
  `X4122` trong Three.js; tái hiện với cả Edge, Chromium và bản production
  trước khi triển khai. Không tắt kiểm tra cảnh báo; chưa xử lý nguyên nhân GPU.
  Bảy browser test phân tích cũ không chạy vì UI đã bỏ các điều khiển tương ứng.
- Frontend production đổi sang bản build cách ly, `/login` và `/health` trả 200;
  backend không khởi động lại. Fixture trên domain công khai kiểm tra menu,
  workspace, nhãn kịch bản, MFA; fixture kỹ thuật và project chạy trên port
  production 3000. Đây là dữ liệu giả, không chứng minh toàn bộ API thật.
- Kiểm tra backend production bằng năm vai trò QA thật ở năm trang đại diện:
  ADMIN users, MANAGER workspace, ENGINEER scenarios, REVIEWER analysis và
  EXPERIENCER scenarios. Không có lỗi trang hoặc sai lệch theo phép kiểm CSS
  trên các điều khiển hiện hữu. Tạo workspace #6, project #55/#56 và họ #92/#93
  chỉ cho QA; project cá nhân và workspace đã lưu trữ, năm tài khoản QA đã
  khóa và các phiên đều trả 401. Không xóa dữ liệu QA đã tạo.
- Giới hạn: kiểm thử tài khoản thật chỉ là năm trang mẫu, không chứng minh mọi
  trạng thái, mọi kích thước hoặc quyền trên toàn bộ màn; chưa chạy CARLA và
  chưa đối chiếu thiết kế Figma. Không khẳng định toàn bộ website không còn lỗi.
