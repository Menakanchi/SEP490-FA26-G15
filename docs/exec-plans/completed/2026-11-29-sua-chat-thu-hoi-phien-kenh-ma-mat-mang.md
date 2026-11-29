# Sửa chat: thu hồi phiên, kênh ma, mất mạng ngầm, thứ tự id, hạn mức tin (29/11/2026)

Kết quả sửa các khoảng trống TD-70, TD-71, TD-72, TD-74, TD-75 tìm thấy ở
[kiểm chat nhiều backend, mất mạng và đổi quyền](2026-11-29-kiem-chat-nhieu-backend-mat-mang-quyen.md), cộng một lỗi phát hiện thêm khi chạy lại bộ lab: chat dùng chung hạn mức ghi 30 lần / 15 phút.

## Thay đổi

| Việc | Cách sửa | Chính |
|---|---|---|
| TD-70 kênh SSE sống sau khi token bị thu hồi (đăng nhập nơi khác, đăng xuất, đổi/đặt lại mật khẩu, đổi MFA) | `AuthService`/`MfaService` phát `SessionRevokedEvent`; `WorkspaceChatHub.onSessionRevoked` (AFTER_COMMIT) đóng mọi kênh của tài khoản | `SessionRevokedEvent`, `WorkspaceChatHub`, `AuthService`, `MfaService` |
| TD-71 kênh ma chiếm hạn mức 5 kênh/người | Nhịp tim 10 s (trước 25 s); khi chạm giới hạn, dò các kênh của người đó (hai lần ghi comment `: probe`) và dọn kênh chết rồi mới từ chối | `WorkspaceChatHub` |
| TD-72 mất mạng ngầm không bị phát hiện | `apiEventStream` có đồng hồ canh im lặng (`CHAT_STREAM_IDLE_MS` = 35 s, lớn hơn nhịp tim 10 s); hết hạn thì ném `ApiError` trạng thái 0 để vòng nối lại chạy | `api.ts`, `vehicsim.ts` |
| TD-74 tin lọt khi thăm dò bằng con trỏ `after` | `sendMessage` khoá hàng workspace `FOR UPDATE` (`lockActiveWorkspaceForMessage`) nên id tự tăng commit đúng thứ tự; workspace lưu trữ vẫn bị từ chối; tải bù theo trang 200 tin tới khi hết | `WorkspaceRepository`, `WorkspaceService`, `WorkspaceChatPanel` |
| TD-75 bị bớt khỏi workspace vẫn thấy lịch sử | Panel báo "Bạn không còn thuộc workspace này", gỡ lịch sử và ô nhập, nút "Chọn workspace khác" nạp lại danh sách | `WorkspaceChatPanel`, `WorkspaceChatButton` |
| Mới: chat chặn giữa cuộc trò chuyện | Bucket riêng `vs_workspace_chat`, 120 tin / cửa sổ (`VehicSimAccess.limitChatMessages`); hạn mức tạo họ/candidate giữ nguyên | `VehicSimAccess`, `EngineerWorkspaceController` |

## Kiểm chứng

Bộ lab cách ly (`scripts/chat-lab.ps1`, hai backend dùng chung MySQL/Redis demo, proxy cắt mạng, trình duyệt thật):

| Phép thử | Trước | Sau |
|---|---|---|
| S3.2 mở lại sau khi đóng 5 tab | 41,3 s | 0,5 s |
| S3.3 đổi workspace 12 lần | 5/12 | 12/12 |
| B3 đổi workspace 10 lần trong popup | 31–62 s | 0,5 s |
| S4.1 / S4.2 / S4.3 thu hồi phiên cùng backend | GAP | PASS |
| B2.1 mất mạng ngầm | không bao giờ | 35,4 s |
| B4.1–B4.3 bị bớt khỏi workspace | không báo | PASS |
| S10 60 tin đồng thời hai backend, thăm dò bằng `after` | có thể sót | PASS (0 sót) |

Test đơn vị mới: `AuthSessionRevocationTest`, `ChatMessageLimitTest`, ba ca trong `WorkspaceChatHubTest`, một ca trong `WorkspaceServiceTest`, bốn ca trong `chat-stream.test.mjs`.
Cổng: `mvnw -B test` 1713 test, 0 lỗi; `tsc`, `eslint` và `node --test tests/chat-stream.test.mjs` đạt.

## Còn lại

- **TD-55** (hub nằm trong bộ nhớ từng tiến trình): S1.2, S4.1b, S5.2, S6.2 vẫn GAP khi chạy hai backend; cần Redis pub/sub.
- ~~TD-73~~ đã sửa cùng ngày, xem mục dưới.

## TD-73: mã chống gửi trùng

- Cột `workspace_messages.client_message_id` (VARCHAR 64, NULL) và khoá duy nhất `(workspace_id, sender_id, client_message_id)`: [migration 029](../../../database/mysql/migrations/029_2026-11-29_ma-chong-gui-trung-tin-chat.sql), cũng nằm trong `01_schema.sql`. Số bảng không đổi; tin cũ giữ `NULL`.
- Request `POST .../messages` nhận thêm `client_message_id` tuỳ chọn (8–64 ký tự chữ, số, gạch). `WorkspaceService.sendMessage` kiểm dưới khoá workspace độc quyền: cùng mã và cùng nội dung thì trả đúng tin đã lưu (không ghi, không đẩy realtime lại); cùng mã khác nội dung thì 400. Client không gửi mã vẫn hoạt động như cũ.
- Panel chat sinh một mã cho mỗi lần soạn, giữ mã khi gửi lỗi (nên bấm Gửi lại dùng đúng mã cũ) và đổi mã khi nội dung hoặc workspace đổi.
- Kiểm: `WorkspaceServiceTest` (2 ca mới), `WorkspaceChatHttpMysqlTest` (opt-in), lab S9 (mất phản hồi qua proxy rồi gửi lại: 1 tin) và S9b (cùng mã khác nội dung: 400); migration chạy thử trên bảng cũ trong lab.

## Ghi chú đo

- Playwright `setOffline` không đóng SSE đã thiết lập; B2 dùng proxy `drop`.
- SSE trả 500 khi 404 chỉ xảy ra nếu thiếu `Accept: application/json`; client thật gửi cả hai.
- Lab gửi tin của Manager nhiều lần trong 15 phút; trước khi có bucket chat riêng, S10 làm hết hạn mức 30 và gây 429 ở B2.2/B4.