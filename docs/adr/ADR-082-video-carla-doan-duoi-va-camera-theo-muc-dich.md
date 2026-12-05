# ADR-082 — Video CARLA: ghép sau khóa, đoạn đuôi sau va chạm, camera theo mục đích lượt chạy

**Trạng thái:** Proposed 05/12/2026 — người dùng chốt ba lựa chọn (đoạn đuôi 2 s, tắt camera cho lượt tối ưu và hồi quy, bật vật lý người đi bộ);
chờ kiểm CARLA thật theo [exec plan chạy song song CARLA](../exec-plans/active/2026-12-05-chay-song-song-carla.md) (giai đoạn 1 và 1b).

## Bối cảnh

- Một lượt CARLA ~39 s cho 3,65 s mô phỏng; ghép video (4–9 s) và upload chạy trong lúc giữ khóa CARLA. Mọi lượt (baseline, trial MOBO, regression) đều
  render camera 1280×720 mỗi tick và lưu PNG.
- Video dừng đúng lúc lõi chốt va chạm (controller đặt `vs_done`, ScenarioRunner dừng 2 tick sau). Người dùng muốn thấy cả cảnh sau cú đâm.
- `frames.csv`, `ground_truth.csv`, `collisions.json` là đầu vào của phân tích lỗi và `TelemetryMetricsService`; `summary.json` dùng cả 2 khung sau khi chốt
  (xung lực va chạm).

## Quyết định

1. **Ghép video sau khi trả khóa CARLA.** Backend gọi worker `--defer-video`; `CarlaVideoService` gọi `make_video.py --background` trên pool riêng một luồng.
   Camera đặt `sensor_tick` theo khoảng lưu ảnh; callback chỉ đưa ảnh vào hàng đợi, một luồng riêng nén PNG; gỡ camera ngay khi lượt xong rồi chờ luồng ghi.
2. **Đoạn đuôi 2 s sau va chạm, chỉ để xem lại.** Khi lõi chốt `COLLISION` và lượt có ghi camera, controller ghi `evaluation_end.json` (khung chốt), giữ
   nguyên 2 tick như trước, rồi thôi giữ tốc độ, bật `set_simulate_physics(True)` cho người đi bộ — CARLA tự tính chuyển động, **không thêm lực** — và dừng
   kịch bản sau 2 s mô phỏng. Recorder cắt CSV đo ở khung chốt + 2 (giống hệt trước); khung sau đó ghi `frames_tail.csv`, chỉ `make_video.py` đọc.
   `result.json` được ghi khi lõi chốt, trước đoạn đuôi.
3. **Camera theo mục đích lượt chạy.** `OPTIMIZATION` và `REGRESSION` không ghi camera (không render, PNG, video, đoạn đuôi); `BASELINE`, `EVALUATION`,
   `ROBUSTNESS` giữ camera.

Không đổi `.xosc`, lõi Java, luật chấm hay định danh simulator (`carla-0.9.16-xosc16`): phần chấm điểm kết thúc trước mọi thay đổi trên.

## Hệ quả

- Lượt baseline nhanh hơn (đo giai đoạn 1: 39,0 → 29,6 s); lượt có va chạm thêm 2 s mô phỏng; lượt tối ưu/hồi quy bỏ hết chi phí camera.
- Regression so lượt không camera với baseline có camera: chỉ hợp lệ khi kiểm CARLA thật cho thấy camera không đổi kết quả AEB (rủi ro tải máy, exec plan).
  Chưa kiểm thì không chuyển ADR sang Accepted.
- Video lượt tối ưu/hồi quy không còn; web báo lý do (`camera_skipped`). Cảnh văng của người đi bộ là vật lý CARLA sau khi đã chấm, không phải bằng chứng an toàn.

## Kiểm chứng

CARLA thật 05/12/2026 (chi tiết và bảng số ở exec plan, mục Kiểm chứng): (a) va chạm — CSV hết ở khung chốt + 3 như cũ, xung lực va chạm khớp, video
5,73 s (thêm 2 s); (b) không va chạm, 4 lượt liên tiếp có ghép song song — 136 khung, 407 dòng CSV, kết quả trùng code cũ; (c) không camera — trùng code cũ ở
cả hai ca, lượt 7,8 s. Ca va chạm có camera đôi khi lệch 1 tick (T_AEB 2,51, 3,76 m/s) — code cũ trên production cũng vậy (run 243), là rủi ro radar đã biết,
không do ADR này. Nhóm xác nhận rồi mới chuyển Accepted.
