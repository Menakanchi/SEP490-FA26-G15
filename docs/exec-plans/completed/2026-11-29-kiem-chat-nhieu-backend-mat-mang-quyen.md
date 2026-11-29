# Kiểm chat workspace: nhiều backend, mất mạng, đổi workspace và đổi quyền

Tiếp theo [kiểm chat với MySQL cách ly](2026-11-29-kiem-chat-mysql.md), vốn ghi rõ chưa kiểm nhiều backend, đứt mạng và quá năm tab.
Mục tiêu: tìm lỗi thực tế của luồng chat sau các thay đổi 57b88c26, 7a2f85fa, f44e0d7e, 93d3c07f, không suy ra từ tài liệu.

> **Cập nhật 29/11/2026:** TD-70, TD-71, TD-72, TD-74, TD-75 đã sửa, xem [kết quả sửa](2026-11-29-sua-chat-thu-hoi-phien-kenh-ma-mat-mang.md). Còn TD-55 và TD-73.

## Cách kiểm

- Bộ lab `scripts/chat-lab.ps1` dựng MySQL 8.4 và Redis 7.4 trong container riêng (bind `127.0.0.1`, MySQL dùng tmpfs, Redis không lưu đĩa), nạp schema hiện hành vào schema `vsos_chat_demo`, rồi bật **hai backend** (`:8201`, `:8202`) dùng chung DB demo đó. Backend không nạp `.env`, không phục hồi run, không chạm database dev. Tài khoản demo dùng đuôi `@example.invalid`.
- `frontend/tests/chat-lab/flakyproxy.mjs` là proxy TCP trên loopback giả lập mất mạng: nuốt dữ liệu mà giữ socket (nửa mở), đóng mọi socket, hoặc chuyển POST rồi cắt phản hồi.
- Kịch bản API (`scenarios.mjs`) mở kênh SSE như frontend (cùng header `Accept`), kịch bản trình duyệt (`browser.mjs`) dùng Chromium thật, mở popup chat của trang `/workspace` với frontend dev và đổi URL API sang backend demo.
- Mỗi phép kiểm in `PASS` hoặc `GAP` (hành vi đo được khác hành vi mong muốn). `GAP` là khoảng trống đã ghi ở [nợ kỹ thuật](../tech-debt-tracker.md) TD-55 và TD-70…TD-75; đặt `LAB_STRICT=1` để GAP làm lỗi thoát (dùng làm bài kiểm hồi quy sau khi sửa).
- Chạy: `.\scripts\chat-lab.ps1 up`, `seed`, `run`, rồi `down` (xoá container, backend, proxy, frontend tạm và thư mục `target\chat-lab`). Mỗi lần seed chỉ chạy `run` một lần vì một số kịch bản khoá tài khoản, đổi mật khẩu, bớt thành viên.

## Kết quả (29/11/2026, trên cây hiện hành của `trungdam`)

Kịch bản API: 8 PASS, 10 GAP. Kịch bản trình duyệt: 3 PASS, 3 GAP (lần chạy sạch cuối, sau khi sửa phép đo B2.2). Hai lần chạy cho cùng kết luận; thời gian phụ thuộc máy (B3 đo được 31 s và 61 s).

| Mã | Điều kiện | Kết quả | Nợ |
|---|---|---|---|
| S1.1, S1.3 | Kênh nhận tin gửi qua cùng backend; DB giữ đủ tin của hai backend | PASS | |
| S1.2 | Kênh ở backend B nhận tin gửi qua backend A (và ngược lại) | **GAP**: không nhận; chỉ thấy khi tải bù lúc nối lại | TD-55 |
| S3.1 | Kênh thứ 6 khi đang mở 5 kênh | PASS (429) | |
| S3.2 | Đóng cả 5 tab rồi mở lại | **GAP**: bị 429 trong 31-41 s | TD-71 |
| S3.3, B3 | Đổi workspace 10-12 lần liên tiếp rồi dừng | **GAP**: chỉ 5/12 lần nhận kênh; popup 'Mất kết nối' 31-62 s | TD-71 |
| S4.0 | REST với token đã thu hồi | PASS (401) | |
| S4.1-S4.3 | Đăng nhập nơi khác, đăng xuất, đổi mật khẩu khi kênh SSE đang mở | **GAP**: kênh không đóng và nhận tin sau thu hồi | TD-70 |
| S5.1 | Bớt thành viên, kênh cùng backend | PASS: đóng ngay, không nhận tin sau đó | |
| S5.2 | Bớt thành viên xử lý ở A, kênh ở B | **GAP**: người đã bị bớt vẫn nhận tin ở B | TD-55 |
| S6.1 | Admin khoá tài khoản, kênh cùng backend | PASS | |
| S6.2 | Admin khoá tài khoản, kênh ở backend khác | **GAP**: vẫn nhận tin | TD-55 |
| S7.1, S7.2 | Người ngoài workspace 403; workspace lưu trữ: gửi 400, đọc 200, kênh đang mở chỉ đọc | PASS | |
| S9, B1 | Mất phản hồi POST rồi gửi lại | **GAP** (S9: hai bản ghi trùng); B1 PASS: offline báo lỗi, giữ nội dung, gửi lại ra đúng 1 tin | TD-73 |
| S10 | Con trỏ `after=<id đã thấy>` với tin commit chậm nhưng id nhỏ hơn | **GAP** (ở mức DB) | TD-74 |
| B2.1 | Mất mạng ngầm: nhãn thôi 'Trực tiếp' trong 30 s | **GAP**: hơn 90 s vẫn 'Trực tiếp', tin mới không hiện | TD-72 |
| B2.2 | Socket đứt hẳn: nối lại và tải bù tin bị lỡ | PASS (xem ghi chú) | |
| B4.1 | Bị bớt khi đang mở chat: panel báo mất kết nối ≤ 10 s | PASS | |
| B4.2 | Thông báo lỗi nói rõ không còn thuộc workspace | **GAP**: "Không tìm thấy: workspace", lịch sử vẫn hiện | TD-75 |

## Ghi chú về phép đo

- **Playwright `setOffline(true)` không cắt kênh SSE đang mở** (Chromium chỉ chặn yêu cầu mới), nên B1 chỉ kiểm gửi tin khi offline. Mất mạng thật của kênh được mô phỏng bằng proxy: B2 (nửa mở rồi đóng socket) và S9 (cắt phản hồi).
- Proxy ở chế độ `drop` bỏ hẳn dữ liệu ở tầng ứng dụng, khác TCP thật (TCP sẽ truyền lại và giao muộn). Vì vậy kết luận chỉ là **không phát hiện được** mất mạng ngầm (TD-72), không phải tin bị mất vĩnh viễn trong luồng đó.
- **B2.2:** lần chạy đầu kết luận sai vì kiểm tin bị lỡ ngay lập tức, trong khi nhãn chưa từng rời 'Trực tiếp' nên tải bù chưa xong. Phép đo đã đổi thành chờ tối đa 20 s. Chạy riêng bằng script gỡ lỗi (đứt ngầm 30 s rồi đóng socket) thì tin bị lỡ hiện ngay sau khi nối lại, và đã đối chiếu yêu cầu mạng: `messages?limit=200&after=15` ngay khi nối lại.
- Khi kênh bị đóng vì không còn quyền (bị bớt), mở lại kênh bằng token còn hạn trả 404, người ngoài workspace trả 403, token bị thu hồi trả 401. Cần gửi `Accept: text/event-stream, application/json` như frontend: với `Accept` chỉ có `text/event-stream`, lỗi 404 của kênh trở thành HTTP 500 ở backend (không ảnh hưởng frontend thật).
- S10 và TD-74 chỉ được chứng minh ở mức DB bằng hai phiên MySQL; chưa tạo được chồng lấn giao dịch trong ứng dụng.
- TD-74 phần "tải bù một trang 200 tin" được suy từ `WorkspaceChatPanel.tsx` (`onReady` gọi một lần `limit=200`), chưa chạy với hơn 200 tin bị lỡ.
- Giới hạn `WATCH_MAX = 5` workspace của thông báo nền (`WorkspaceChatButton.tsx`) chưa được kiểm; người thuộc hơn 5 workspace không nhận chấm đỏ cho workspace thứ sáu trở đi.

## Chưa kiểm

Safari và Firefox, proxy thật có buffering, triển khai hơn hai instance, Redis pub/sub (chưa tồn tại), số tin lớn (trên 200 tin lỡ), thiết bị di động, đồng hồ lệch giữa instance.

## Tài liệu đã đọc

`AGENTS.md`, `CLAUDE.md`, `frontend/AGENTS.md`, [kiểm chat MySQL](2026-11-29-kiem-chat-mysql.md), `WorkspaceChatHub`, `WorkspaceService`, `AdminService`, `AuthService`, `MfaService`, `WorkspaceChatPanel`, `WorkspaceChatButton`, `api.ts`. Mô tả trong `CLAUDE.md` về CARLA `-xosc15` khác `AGENTS.md` (v16); không liên quan chat. Javadoc của `WorkspaceChatHub` nói "đóng kênh ngay khi khoá tài khoản" đúng trên một instance (S6.1), nhưng chưa nêu đăng xuất, đổi mật khẩu hay nhiều instance.

## Dọn dẹp

Lab chạy bằng container và tiến trình riêng, chỉ trên loopback; `down` xoá hết, kể cả thư mục `target\chat-lab`. Frontend dev tạm (cổng 3000) chỉ được bật khi cổng trống và được dừng ở `down`. Database dev, `.env` và dữ liệu `data/` không bị chạm.
