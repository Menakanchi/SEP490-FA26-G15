# Điều kiện xóa lượt CARLA

- Giữ nguyên quyền: chỉ baseline FAILED/STOPPED do người dùng tạo (ADMIN: mọi người), không thuộc hồi quy/tối ưu hoặc đang được tham chiếu; project/workspace phải cho ghi.
- Backend cung cấp trạng thái tham chiếu của từng lượt và số lượt có thể xóa theo họ, tính trên toàn bộ dữ liệu thuộc project, không giới hạn 30 dòng.
- Giao diện vô hiệu hành động khi không đủ điều kiện, giải thích rõ và xử lý tải/lỗi; backend vẫn kiểm tra lại khi xóa.
- Kiểm tra quyền, dữ liệu ngoài 30 lượt, tham chiếu, trạng thái lưu trữ và giao diện desktop/mobile bằng dữ liệu cách ly.

## Kiểm chứng

- Đã đọc `CLAUDE.md`, `frontend/AGENTS.md`, tài liệu CARLA/baseline và ADR liên quan; luật xóa đối chiếu trực tiếp `RunService`. Không phát hiện khác biệt về quyền xóa cần thay đổi tài liệu thiết kế.
- `RunResultDeleteTest`, `CarlaWebTest`, `VehicSimSecurityTest`, `RepoDocsTest`: 85 test đạt. `RunDeletePreviewMysqlTest`: đạt trên MySQL 8.4 riêng, dùng schema demo rỗng; đã xóa container sau khi thử.
- `npm run lint`, `npx tsc --noEmit`: đạt. `carla-family-scope-ui.mjs` và `carla-delete-permissions-ui.mjs`: đạt trên trình duyệt với API giả lập, bao gồm 320 px và 1440 px, quyền và trạng thái liên quan, lỗi tải và thử lại. Đã xem ảnh hai kích thước và xóa ảnh demo.
- Đã kiểm thử HTTP/JWT với tài khoản demo thật, MySQL và Redis riêng: xóa một lượt và theo họ, từ chối lượt của đồng nghiệp, hoàn thành, đang được tham chiếu, project ngoài workspace và workspace đã lưu trữ; xác nhận file demo của lượt bị giữ và project khác còn nguyên. MySQL/Redis dùng container tmpfs, file trong thư mục tạm; đã dọn sau kiểm thử.
- Kiểm thử cũ về xóa project cá nhân của kỹ sư được cập nhật theo ADR-076: chủ project cá nhân đã nâng role được xóa project của chính mình; người khác vẫn bị từ chối. Mô tả OpenAPI project đã được sửa theo ADR này và kiểm tra qua `/v3/api-docs`.
- Chromium trên desktop 1440 px và mobile 320 px đã bấm xóa từng lượt và theo họ qua backend thật với tài khoản, MySQL và Redis demo cách ly; kiểm tra phản hồi, trạng thái nút, ảnh chụp, dữ liệu cùng file của lượt bị giữ và project khác. Bài thử đưa mọi API trình duyệt tới backend demo, không dùng dữ liệu thực.
- Không có Figma để đối chiếu. Không thử xóa trên tài khoản hoặc dữ liệu thật; backend vẫn là nơi kiểm tra quyền và điều kiện xóa cuối cùng.
