# ADR-084 — `.xosc` v17 / `-xosc17`: adapter giữ tốc độ xe theo phương ngang, xe tiếp đất thay vì lơ lửng

**Trạng thái:** Proposed 05/12/2026 — người dùng yêu cầu "sửa tất cả" sau ADR-083; đã kiểm CARLA thật và deploy, chờ nhóm xác nhận.
**Liên quan:** sửa gốc TD-70; bổ sung [ADR-083](ADR-083-bat-dau-ngoai-vung-aeb-va-co-phanh-khoi-tao-carla.md); giữ nguyên
[ADR-053](ADR-053-xosc7-dieu-khien-toc-do-vung-thap.md) / [ADR-060](ADR-060-nguong-dat-toc-do-theo-ban-dap.md) (đặt tốc độ vùng thấp), [ADR-066](ADR-066-xac-nhan-va-cham-nguoi-di-bo-carla.md).

## Bối cảnh

ScenarioRunner đặt mọi xe cao hơn điểm spawn 0,2 m. Adapter giữ tốc độ ego / xe phía trước bằng `enable_constant_velocity(v, 0, 0)` theo trục xe ngay
tick đầu, nên xe đi thẳng theo độ nghiêng lúc spawn và không bao giờ hạ xuống (`az` = 0, `vz` hằng). Khi AEB phanh sớm, xe rơi tự do rồi dừng gấp giả
(run 285: 5 tick rơi, 29 m/s², kết luận `EGO_STOPPED` thay vì va chạm). Lõi đo vận tốc ego trên mặt phẳng ngang nên tốc độ lõi thấy là v·cos(dốc)
(16,62 thay vì 16,67 m/s); ca xe phía trước lệch bộ động học 0,2–0,4 m/s.

## Quyết định

1. Từ v17 `XoscExport` ghi thuộc tính controller `speed_hold = horizontal` cho xe ego (`VehicSimAEB`) và xe phía trước (`VehicSimLead`). Worker
   (`vehicsim_aeb_control.py`, `vehicsim_lead_control.py`) mỗi tick đặt lại vận tốc ngang theo hướng xe đúng tốc độ cần giữ và giữ nguyên vận tốc đứng
   (`carla_physics.hold_horizontal_speed`), thay cho `enable_constant_velocity`. Áp cho pha chạy đều, profile xe phía trước và đặt tốc độ vùng thấp.
   File ≤ v16 không có thuộc tính nên chạy tay vẫn đúng hành vi cũ.
2. Định danh `vehicsim.xosc/v17`, `carla-0.9.16-xosc17`. Backend không chạy lại run `-xosc16`, không ghép với v17; v16 còn đọc được ngoài web.
   Lõi chấm, luật, bộ động học (`vehicsim-kinematic-1.4`) không đổi; các gate "từ v16" (ADR-066) gồm v17.
3. Cờ phanh sớm của ADR-083 từ v17 chỉ đặt khi ground truth cho thấy xe còn rơi tự do lúc phanh; luật chặn họ bắt đầu trong vùng AEB giữ nguyên.

## Hệ quả

- **Phải chạy lại baseline CARLA** bằng `-xosc17`; run cũ giữ số, không ghép.
- Xe rơi 0,2 m trong ~0,1–0,16 s đầu rồi tiếp đất (dữ liệu cảm biến 0,5 s đầu vốn đã bị che).
- Ca người đi bộ: T_AEB vẫn có lúc lệch 2–6 tick (radar lấy lần đo mới nhất, rủi ro đã biết; TD-71), không do ADR này sửa.

## Kiểm chứng (CARLA 0.9.16 thật, 05/12/2026 23:21–23:26, cùng bundle run mẫu, có / không camera)

| Ca | Bộ động học | v16 | v17 |
|---|---|---|---|
| 285 CCRb 60/35 km/h 10 m (phanh 0,3 s) | COLLISION 4,89 m/s, quãng dừng 23,73 m | EGO_STOPPED, 29 m/s² giả, rơi 5 tick lúc phanh | COLLISION 4,78–5,18 m/s, 23,89–24,23 m, không rơi lúc phanh ×4 |
| 277 CCRb 50/35 km/h | 7,447 m/s, 16,88 m | 7,58–7,72 m/s, 16,76–16,99 m ×12 | 7,428 ×5, 7,558 ×1; 16,88 m ×5 |
| 281 / 278 / 290 | 5,57 / 10,57 / 9,34 m/s | 5,955 / 10,42 / 8,98 | 5,71–5,72 / 10,485 / 9,363 |
| 243 người đi bộ (va chạm) | — | 3,56 m/s, 9,35 m | 3,72–3,73 m/s, 9,41–9,44 m |
| 249 người đi bộ (dừng) | 9,33 m | 9,347 m, T_AEB 2,52 | 9,38–9,53 m; T_AEB 2,51 ×6, 2,55 / 2,57 ×2 |

Test: `XoscExportTest#v17ControllersAskTheAdapterToHoldOnlyTheHorizontalSpeed`, `XoscReadParityTest`, `CarlaSessionLogicTest`,
`RunDatasetWriterTest#fromV17AnEarlyBrakeIsOnlyFlaggedWhenTheGroundTruthShowsTheCarStillFalling`,
`test_aeb_control_adapter.py::test_v17_holds_horizontal_speed_every_tick_and_lets_gravity_act`, `test_lead_control.py`.
