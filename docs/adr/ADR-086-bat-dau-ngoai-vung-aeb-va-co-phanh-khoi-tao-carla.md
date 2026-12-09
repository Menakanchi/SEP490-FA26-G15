# ADR-086 — Biến thể xe phía trước không bắt đầu trong vùng kích hoạt AEB; gắn cờ objective khi CARLA phanh trong pha khởi tạo

**Trạng thái:** Proposed 05/12/2026 — người dùng chọn "chặn + gắn cờ", không đổi hành vi CARLA.
**Liên quan:** [ADR-065](ADR-065-khoi-dataset-trong-result-json.md) (khối dataset), [ADR-050](ADR-050-mo-category-xe-phia-truoc-bo-dong-hoc.md) (CCR),
[ADR-053](ADR-053-xosc7-dieu-khien-toc-do-vung-thap.md) / [ADR-060](ADR-060-nguong-dat-toc-do-theo-ban-dap.md) (dừng gấp, đặt tốc độ),
[ADR-085](ADR-085-video-carla-doan-duoi-va-camera-theo-muc-dich.md); nợ gốc ở TD-70 ([tech-debt-tracker](../exec-plans/tech-debt-tracker.md)).

## Bối cảnh

- Run 285 / 289 (CCRb, e-tron 60 km/h sau xe 35 km/h cách 10 m, mưa; TTC lúc bắt đầu 1,44 s < ngưỡng 1,5 s): AEB quyết định ở 0,05 s, phanh 0,30 s.
  Adapter giữ tốc độ ego bằng `enable_constant_velocity` từ lúc xuất hiện nên xe lơ lửng trên mặt đường (`vz` hằng −0,962 m/s theo dốc, `az` = 0).
  Thả giữ tốc độ để phanh thì xe rơi tự do 5 tick (`az` = −9,797), bánh bị phanh lúc lơ lửng; chạm đất thì dừng gấp kiểu TD-17 ở tốc độ cao:
  −28…−29 m/s² từ 16,5 xuống 8 m/s (phanh 100 % của xe chỉ 9,13 m/s²), rồi tốc độ răng cưa ±0,5 m/s dưới chế độ đặt tốc độ (ADR-060).
  Quãng dừng 9,77 m và RMS jerk 26,6 m/s³ không phải vật lý xe, nhưng lõi, FA, tối ưu và hồi quy coi là run thường.
- Đến 05/12/2026, trong 27 run CARLA có phanh chỉ hai run này phanh trước 1,2 s; 25 run còn lại không rơi tự do lúc phanh.

## Quyết định

1. **Module 1 chặn biến thể bắt đầu trong vùng kích hoạt AEB.** `FamilyService.LeadFamilySpec.validate` từ chối tổ hợp có xe trước trong làn
   (`lateral_overlap_pct` > 0) mà TTC lúc bắt đầu = khoảng cách / (v ego − v xe trước) dưới `MIN_START_TTC_S` = ngưỡng TTC mặc định 1,5 s +
   `START_SETTLE_S` 0,5 s (cùng cửa sổ khởi tạo của dữ liệu cảm biến, CLAUDE.md mục 7.5). Xe trước ở làn bên (ca đo phanh oan) không xét. Chỉ áp khi
   tạo họ hoặc phiên bản mới; họ đã có giữ nguyên.
2. **Khối dataset gắn cờ run phanh trong pha khởi tạo.** `RunDatasetWriter`: run CARLA có `brake_onset_t` < 0,5 s thì objective đang `OK` chuyển
   `INVALID` kèm lý do (giữ số để xem), `status.objectives = INVALID`, thêm `objectives.carla_start` (cửa sổ, mốc phanh, số tick xe rơi tự do quan sát
   trong ground truth). FA đọc thành `JSON_OBJECTIVE_PRODUCER_QUALITY_REJECTED` (INVALID). Không đổi lõi, `.xosc` hay định danh run.
3. **Chưa sửa adapter** (cho xe tiếp đất trước khi giữ tốc độ): đó là đổi hành vi CARLA, cần `-xosc17` và chạy lại baseline — để ở TD-70.

## Hệ quả

- Không tạo được họ mới bắt đầu quá gần, kể cả trên bộ động học (AEB kích hoạt ngay đầu lượt thì không thử được khâu phát hiện/quyết định). Ví dụ
  CCRs 40 km/h cách 20 m (TTC 1,8 s) cũng bị từ chối — tăng khoảng cách. Họ 10 hiện có biến thể 115–118 (TTC 1,44 s) vẫn chạy được.
- Phiên bản AEB đang thử có ngưỡng TTC lớn hơn 1,5 s vẫn có thể phanh trong 0,5 s đầu: mục 2 là lưới chặn thứ hai.
- Cột số trong `simulation_runs` (tối ưu, hồi quy đọc) vẫn là số của lõi; cờ chỉ nằm ở khối dataset và FA. Run đã lưu (285, 289) giữ khối dataset cũ.
- Mốc 0,5 s chưa đo trực tiếp (không có run nào phanh trong 0,3–1,2 s); đo khi sửa TD-70.
- **Cập nhật 05/12/2026 (ADR-088, `-xosc17`):** gốc lỗi (xe lơ lửng) đã sửa — run 285 phanh ở 0,3 s không còn rơi tự do, ra va chạm như bộ động học.
  Từ v17 cờ ở mục 2 chỉ đặt khi ground truth thấy xe còn rơi tự do lúc phanh; luật chặn ở mục 1 giữ nguyên (AEB phanh ngay đầu lượt thì không thử được
  khâu phát hiện / quyết định).

## Kiểm chứng

- Test: `FamilySpecValidationTest#leadVehicleSpecRejectsAStartInsideTheAebZoneButNotForAnAdjacentLaneTarget`,
  `RunDatasetWriterTest#brakingThatStartsBeforeTheCarlaCarHasSettledMarksEveryObjectiveInvalidButKeepsTheValues`; `mvnw test` 1889 test, 0 lỗi.
- Dữ liệu CARLA thật 05/12/2026 (lượt chạy tay cùng `.xosc` run 285 / 277, khối dataset dựng bằng `RunDatasetWriter`, rồi FA V3 offline): 285 có / không
  camera → quãng dừng và RMS jerk `INVALID`, 5 tick rơi tự do, FA `JSON_OBJECTIVE_PRODUCER_QUALITY_REJECTED`; 277 (phanh 1,2 s) giữ `OK`, FA không lỗi.
