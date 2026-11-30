# Thống nhất thao tác và điều hướng

## Mục tiêu và phạm vi

- Thể hiện các thao tác bằng nút dễ nhận biết; đường dẫn trong nội dung có dấu điều hướng.
- Nút chính Phân tích và Xem phát lại ở màn Phân tích có nền xanh đậm; thao tác phụ có viền.
- Giữ nguyên phân quyền, hành vi, API và dữ liệu; không thay schema.

## Tài liệu đã đối chiếu

Đã đọc AGENTS.md, CLAUDE.md, frontend/AGENTS.md, hướng dẫn đổi tên gói Java,
analysis-metrics-contract.md, ADR-055, chỉ mục ADR, kế hoạch hành trình EXPERIENCER,
tech-debt tracker và tài liệu điều hướng Next.js 16 trong node_modules. ADR-055
ghi phiên bản XOSC lịch sử; phạm vi thay đổi này không đổi mô phỏng hoặc chỉ số.

## Thực hiện và kiểm tra

- [x] Rà soát các màn Phân tích, kịch bản, workspace và thành phần dùng chung.
- [x] Cập nhật kiểu hành động, điều hướng và fixture kiểm tra tương ứng.
- [x] Chạy lint, TypeScript, build cách ly và kiểm thử giao diện bằng dữ liệu giả.
- [x] Kiểm tra ảnh chụp; chưa có quyền truy cập Figma để đối chiếu.
- [x] Triển khai frontend sau khi người dùng xác nhận thay tiến trình cổng 3000.

## Bằng chứng và giới hạn

- `npm run lint`, `npx tsc --noEmit --incremental false`, build Next.js webpack
  trong bản sao cách ly và `RepoDocsTest`: đạt.
- Fixture trình duyệt: scenario-labels, analysis-v3-ui, analysis-db-input-ui,
  login-mfa đạt trên bản cách ly và qua `https://vehicsim.com`; có ảnh desktop
  và mobile, gồm kiểm tra chiều rộng 320 px. API trong các phép thử là fixture.
- Trang đăng nhập công khai trả HTTP 200; API công khai trả HTTP 401 như dự kiến
  với yêu cầu chưa đăng nhập. Chưa kiểm thử bằng tài khoản và dữ liệu thật.
- `scenario-family-delete-ui` thất bại ở điều kiện ADMIN/project archived;
  kiểm thử gốc cũng thất bại tương tự trên frontend production trước khi sửa.
  Chưa kiểm chứng backend đối với quyền này.
- Bộ admin dừng ở fixture chưa xử lý API `/vehicsim/my-workspaces`; kiểm thử
  admin-dashboard cũng thất bại tương tự trên frontend production trước khi sửa.
- Hai tệp frontend AEB và tệp backend tối ưu thay đổi đồng thời từ công việc khác;
  bản dựng cách ly dùng bản HEAD cho hai tệp frontend đó và giữ nguyên repo.
- Không có API, schema hay dữ liệu nào được thay đổi trong phạm vi công việc này.
