# ADR-085 — Video CARLA: ghép sau khóa, đoạn đuôi sau va chạm, camera theo mục đích lượt chạy

**Trạng thái:** Proposed 05/12/2026 — người dùng chốt ba lựa chọn (đoạn đuôi 2 s, tắt camera cho lượt tối ưu và hồi quy, bật vật lý người đi bộ;
12/12/2026 bật lại camera cho hồi quy, xem mục 3); chờ kiểm CARLA thật theo [exec plan chạy song song CARLA](../exec-plans/active/2026-12-05-chay-song-song-carla.md) (giai đoạn 1 và 1b).

## Bối cảnh

- Một lượt CARLA ~39 s cho 3,65 s mô phỏng; ghép video (4–9 s) và upload chạy trong lúc giữ khóa CARLA. Mọi lượt (baseline, trial MOBO, regression) đều
  render camera 1280×720 mỗi tick và lưu PNG.
- Video dừng đúng lúc lõi chốt va chạm (controller đặt `vs_done`; `frames.csv` hết ở khung chốt + 3, `ground_truth.csv` ở khung chốt + 1 vì 2 tick cuối là lúc
  ScenarioRunner dọn kịch bản). Người dùng muốn thấy cả cảnh sau cú đâm.
- `frames.csv`, `ground_truth.csv`, `collisions.json` là đầu vào của phân tích lỗi và `TelemetryMetricsService`; `summary.json` dùng cả các khung sau khi chốt
  (xung lực va chạm). Ở ca xe-xe, cảm biến va chạm của CARLA báo sau lõi 1–2 tick nên run cũ có lúc mất sự kiện tiếp xúc (run 21: FA báo
  `COLLISION_EVIDENCE_DISAGREEMENT`).

## Quyết định

1. **Ghép video sau khi trả khóa CARLA.** Backend gọi worker `--defer-video`; `CarlaVideoService` gọi `make_video.py --background` trên pool riêng một luồng.
   Camera đặt `sensor_tick` theo khoảng lưu ảnh; callback chỉ đưa ảnh vào hàng đợi, một luồng riêng nén PNG; gỡ camera ngay khi lượt xong rồi chờ luồng ghi.
2. **Đoạn đuôi 2 s sau va chạm, chỉ để xem lại.** Khi lõi chốt `COLLISION` và lượt có ghi camera, controller giữ nguyên 3 tick như trước, rồi thôi giữ tốc
   độ, bật `set_simulate_physics(True)` cho người đi bộ — CARLA tự tính chuyển động, **không thêm lực** — và dừng kịch bản sau 2 s mô phỏng. Khung sau mốc
   cắt (mục 4) ghi `frames_tail.csv`, chỉ `make_video.py` đọc. `result.json` được ghi khi lõi chốt, trước đoạn đuôi.
3. **Camera theo mục đích lượt chạy.** `OPTIMIZATION` và `REGRESSION` không ghi camera (không render, PNG, video, đoạn đuôi); `BASELINE`, `EVALUATION`,
   `ROBUSTNESS` giữ camera.

   > **Cập nhật 12/12/2026 — regression ghi camera trở lại.** Chỉ `OPTIMIZATION` (trial MOBO) bỏ camera. Reviewer cần xem video cảnh candidate phanh trước
   > khi Accept / Reject, và một lần kiểm thử hồi quy có ít lượt hơn nhiều so với một đợt tối ưu, nên cái giá chậm hơn khoảng 30% mỗi lượt và thêm ổ đĩa
   > (PNG + video) chấp nhận được. Regression và baseline nay cùng có camera, nên bỏ được rủi ro "so lượt không camera với baseline có camera" ở mục Hệ quả.
   > Không đổi kết quả AEB (mục 4), không đổi định danh simulator, không cần chạy lại baseline. Lượt regression chạy trước thay đổi này vẫn không có video;
   > web chỉ còn báo `camera_skipped` cho lượt tối ưu.
4. **(Cập nhật 05/12/2026 tối) Mọi lượt va chạm cho cùng đầu ra, có camera hay không.** Khi lõi chốt `COLLISION`, controller luôn ghi `evaluation_end.json`
   (khung chốt) và giữ kịch bản tới khung chốt + 3 (lượt không camera dừng ngay sau đó, ~0,04 s mô phỏng). Recorder cắt `frames.csv`, `ground_truth.csv`,
   `collisions.json` ở khung chốt + 3 — cùng mốc `frames.csv` cũ; `ground_truth.csv` nay đủ tới mốc đó và sự kiện tiếp xúc báo trễ vẫn có. Lượt kết thúc
   khác (xe dừng, mục tiêu rời đi) giữ nguyên như trước.
5. **(Cập nhật 05/12/2026 tối) Số tham khảo F12/F13/F14 chỉ dùng ground truth trước tiếp xúc** (`run-dataset-derived/2`, khối `derived.pre_contact_window`):
   giảm tốc đỉnh, giảm tốc trung bình và khoảng hở hình học không còn gồm cú đâm, nên không phụ thuộc số khung ghi được sau tiếp xúc. Run đã lưu giữ số `/1`.

Không đổi `.xosc`, lõi Java, luật chấm hay định danh simulator (`carla-0.9.16-xosc16`): phần chấm điểm kết thúc trước mọi thay đổi trên.

## Hệ quả

- Lượt baseline nhanh hơn (đo giai đoạn 1: 39,0 → 29,6 s); lượt có va chạm thêm 2 s mô phỏng; lượt tối ưu/hồi quy bỏ hết chi phí camera.
- Regression so lượt không camera với baseline có camera: chỉ hợp lệ khi kiểm CARLA thật cho thấy camera không đổi kết quả AEB (rủi ro tải máy, exec plan).
  Chưa kiểm thì không chuyển ADR sang Accepted. (Từ 12/12/2026 regression ghi camera như baseline, xem cập nhật ở mục 3.)
- Video lượt tối ưu không còn; web báo lý do (`camera_skipped`). Lượt regression có video từ 12/12/2026. Cảnh văng của người đi bộ là vật lý CARLA sau khi đã chấm, không phải bằng chứng an toàn.
- So với run trước 05/12/2026, lượt va chạm có thêm 2 khung ground truth sau tiếp xúc và đủ sự kiện tiếp xúc; `frames.csv` và số đo của lõi không đổi.
  Số `d_*` của run cũ (`/1`) và run mới (`/2`) khác nhau ở ca va chạm: so cùng phiên bản (`derived.version`).

## Kiểm chứng

CARLA thật 05/12/2026 (chi tiết và bảng số ở exec plan, mục Kiểm chứng): (a) va chạm — CSV hết ở khung chốt + 3 như cũ, xung lực va chạm khớp, video
5,73 s (thêm 2 s); (b) không va chạm, 4 lượt liên tiếp có ghép song song — 136 khung, 407 dòng CSV, kết quả trùng code cũ; (c) không camera — trùng code cũ ở
cả hai ca, lượt 7,8 s. Ca va chạm có camera đôi khi lệch 1 tick (T_AEB 2,51, 3,76 m/s) — code cũ trên production cũng vậy (run 243), là rủi ro radar đã biết,
không do ADR này. Mục 4–5 (05/12/2026 22:39–22:46, 32 lượt CARLA thật, khối dataset dựng bằng `RunDatasetWriter` rồi FA V3 offline): có camera và không camera
cùng số dòng CSV/ground truth, cùng sự kiện tiếp xúc, FA đủ bằng chứng tiếp xúc ở mọi lượt va chạm; F12 ca CCRb AEB bật 6,46–6,49 m/s² ở cả hai kiểu (bản `/1`
trên run 277: 63,82). Vận tốc va chạm ca CCRb 277 dao động 7,58–7,72 m/s ở cả hai kiểu (T_AEB trùng) — dao động sẵn có của CARLA, ghi ở exec plan.
Nhóm xác nhận rồi mới chuyển Accepted.
