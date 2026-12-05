# Phần 2 "Chạy baseline": việc của thành viên 2 theo kế hoạch 20/10 (22/10/2026)

> **Đổi tên định danh (19/11/2026, khi gộp `main`):** trong tài liệu này `.xosc` v6 / `-xosc6` = bản **radar** (AEB của ca người đi bộ nhận perception từ radar). `main` đã dùng v6–v8 cho ADR-052…054 (kẹp μ·g, tốc độ vùng thấp, bảng bàn đạp), nên bản radar thành **v9 / `-xosc9`** (xây trên v8) và ADR chốt chỉ số 13/11 thành [ADR-055](../../adr/ADR-055-chot-chi-so-va-che-do-aeb-tat-13-11.md). Số liệu và đường dẫn `data/*-v6-*` bên dưới là bằng chứng đo ở nhánh trước khi gộp, giữ nguyên.

**Trạng thái:** đang làm. Phạm vi: [kế hoạch 20/10](../../vehicsim/ke-hoach-sua-theo-pdf-va-quyet-dinh-2026-10-20.md) §6 "Thành viên 2" và
[phân chia 5 thành viên](../../vehicsim/phan-chia-cong-viec-5-thanh-vien.md) §4. Quyết định perception: [ADR-043](../../adr/ADR-043-perception-tu-radar-chay-bong-truoc.md) (Proposed).
Tất cả số đo trên CARLA 0.9.16 thật (Town04, file `data/hz100-20261020/scenario.xosc`: 40 km/h, kích hoạt 25 m, người đi bộ 3 m/s, seed 48846, AEB mặc định);
dữ liệu ở `data/` (ngoài git).

## Việc và trạng thái

| Việc | Trạng thái | Bằng chứng |
|---|---|---|
| 1. Perception từ radar | Giai đoạn 1 (chạy bóng) xong 22/10. **Giai đoạn 2 xong 13/11:** tìm ra nguyên nhân track giả c6, bộ bám nhiều mục tiêu, AEB thật của ca người đi bộ dùng radar ở `.xosc` v6 / `-xosc6`; 6 ca CARLA thật. Tiêu chí "phát hiện ≤ 0,3 s" chưa đạt (0,39–0,74 s), chờ nhóm chốt lại | mục 1, 1b, 1c |
| 2. Hiệu chuẩn phanh | Có công cụ + số đo e-tron; **chưa ghi DB** (chờ quyết định) | mục 2 |
| 3. Chạy lặp, dung sai | **Chốt 13/11** trên `-xosc6`: sự kiện trùng tuyệt đối; khoảng cách/quãng dừng ±0,2 m; vận tốc va chạm ±0,05 m/s; RMS jerk ±max(0,4; 3%). Chưa nối vào `RegressionSummarizer` | mục 3, 3b |
| 4. Đọc lại physics | Xong: `physics_applied` (21/10) + `physics_check` so yêu cầu ↔ thực áp (22/10) | mục 4 |
| 5. AEB tắt | **Xong 13/11** (ADR-052): `aeb_mode = OFF` ở lõi, bundle, `.xosc`, DB (migration 015), web (`with_aeb_off`, ô chọn ở `/scenarios`); run OFF bị loại khỏi baseline regression/tối ưu/phân tích; kiểm CARLA thật | mục 5, 3b |
| 6. Thí nghiệm 4 xe (PDF §10.1) | Xong: `worker/vehicle_study.py`, 14 test; chạy CARLA thật 22/10 trên 4 xe + e-tron, cả ba phép đổi physics đúng chiều | mục 6 |
| 7. Ground truth vector (kế hoạch 20/10 §5.2) | Xong 13/11: `sensors/ground_truth.csv` + vận tốc va chạm tương đối trước tiếp xúc trong `collisions.json` | mục 7 |
| TD-34 tắt backend giữa run | Xong: ghi cờ dừng trước, chờ `STOP_GRACE_S` rồi mới giết; xoá TD-34 | `CarlaWebTest.shuttingDownMidRunAsksTheWorkerToCleanUpBeforeKillingIt` |
| Report 7 (use case, sơ đồ, test case) | Bản nháp xong; các ô "điền khi nghiệm thu" cần chạy tay | [report7-man-chay-baseline.md](../../vehicsim/report7-man-chay-baseline.md) |

## 1. Perception từ radar — chạy bóng (ADR-043 giai đoạn 1)

Thay đổi: `com.vsos.core.aeb.RadarTracker` (bộ bám, chỉ JDK); `AebStack.stepMeasured` (perception đo được, dùng chung code quyết định/điều khiển — tách hàm
không đổi phép tính nào của đường ground truth, `KinematicParityTest` xanh); `CarlaSession` chạy một `AebStack` bóng nạp từ radar và ghi
`case.carla.perception_shadow`; cầu nối nhận `radar` mỗi `step`, `open` trả thuộc tính radar (một nguồn); adapter gắn radar 90°/80 m/40 000 điểm/s ở mũi xe
và chỉ chuyển điểm thô. Test: `RadarTrackerTest` (5), `BridgeProtocolTest.onV5RadarShadowIsMeasuredButNeverChangesTheRealRun` (kết quả thật trùng từng trường
khi có/không radar), `test_radar_points_of_the_latest_measurement_are_forwarded_raw`.

| Chỉ số (CARLA thật) | Ground truth | Radar bóng α=0,5 / β=0,2 (mặc định) | Radar bóng α=0,2 / β=α²/(2−α) |
|---|---|---|---|
| Phát hiện lần đầu | 0,00 s | 1,65 s | 1,65 s |
| FCW | 1,95 s | 2,25 s | 1,80 s |
| Quyết định AEB | 2,25 s | **2,25 s** | 2,60 s |
| Sai số dọc / ngang TB | — | 0,167 / 0,065 m | 0,179 / 0,055 m |
| Sai số vận tốc ngang TB / max | — | 1,58 / 9,19 m/s | **0,36** / 1,42 m/s |
| Track bám nhầm | — | 0 | 0 |

- AEB thật không đổi (1,95/2,25/2,50/3,80 s; quãng dừng 10,203 m); thời gian run 46 s (trước 45 s).
- Radar Doppler không thấy người **đứng yên** ở lề (phần dư ≈ 0): phát hiện khi người bắt đầu đi (1,65 s). Mô hình tổng hợp "thấy" từ 0 s.
- Hệ số nhanh cho quyết định đúng giờ nhờ vận tốc nhiễu đoán dư; hệ số chậm cho vận tốc tốt nhưng vị trí trễ, quyết định muộn 0,35 s.

### 1b. Vận tốc từ hồi quy cửa sổ, 5 ca (22/10)

Sửa bộ bám: giữ α=0,5/β=0,2 cho vị trí và dự đoán cổng; vận tốc ngang đầu ra = độ dốc bình phương tối thiểu của tâm điểm đo trong 0,2 s gần nhất (≥ 5 mẫu,
thiếu thì dùng bộ lọc). Khi đã có track, tâm đo lấy **mọi** điểm trong cổng: lọc theo phần dư Doppler làm tâm nhảy giữa hai phản xạ khi người tới gần tim
làn (phần dư từng điểm lần lượt rơi dưới 0,25 m/s) — test tổng hợp cho vận tốc 3,70 thay vì 3,00 trước khi sửa. `RadarTrackerTest` siết sai số vận tốc còn 0,1 m/s.

IR ở `data/radar-cases-20261022/*.json`, xuất bằng `BridgeMain export`, cùng seed 48846, e-tron, AEB mặc định. Người đi bộ bắt đầu đi ở 1,54 s mọi ca
(ground truth "thấy" từ 0 s vì mô hình tổng hợp). Thời điểm (s) ground truth → radar bóng; sai số vận tốc ngang TB / max (m/s) trước → sau sửa:

| Ca | Kết thúc (AEB thật) | Phát hiện radar | FCW | Quyết định | v ngang trước | v ngang sau | Sai số ngang TB | Track giả |
|---|---|---|---|---|---|---|---|---|
| c1 40 km/h, 25 m | dừng, cách 2,63 m | 1,65 | 1,95 → 1,65 | 2,25 → **2,25** (trước sửa 2,40) | 1,53 / 8,54 | **0,29** / 1,09 | 0,069 m | 0 |
| c2 60 km/h, 15 m | va chạm 2,61 s, GT không quyết định | 1,80 | — → 2,35 | — → 2,35 | 0,99 / 3,21 | **0,31** / 0,73 | 0,047 m | 0 |
| c3 50 km/h, 25 m, dừng ở lề | va chạm (TD-47) | 1,85 | 2,10 → 1,85 | 2,10 → 1,85 | 1,14 / 5,77 | **0,27** / 1,55 | 0,036 m | 0 |
| c4 30 km/h, 35 m, 2 m/s | dừng, cách 5,69 m | 1,20 | 3,25 → 3,15 | 4,25 → **4,25** | 1,44 / 7,67 | **0,26** / 3,02 | 0,047 m | 0 |
| c5 50 km/h, 20 m, mưa đêm | va chạm 2,95 s | 1,80 | 2,20 → 2,05 | 2,20 → 2,05 | 1,11 / 5,42 | **0,34** / 2,20 | 0,035 m | 0 |

- Radar phát hiện 0,11–0,31 s sau khi người bắt đầu đi (c4 sớm hơn mốc `gt_start` vì mốc này cần v > 0,05 m/s). Không ca nào có track bám nhầm.
- Quyết định bóng trùng ground truth ở c1, c4; sớm hơn 0,15–0,25 s ở c3, c5 (lúc ground truth đang bị perception tổng hợp làm trễ ở trời mưa/đêm: c5
  phát hiện GT ở 1,10 s). **c2**: AEB ground truth không ra quyết định trước va chạm, bản bóng quyết định ở 2,35 s (va chạm 2,61 s). Đây là hành vi của
  luật quyết định AEB (phần 3/4 phân tích), ghi lại ở đây, không sửa ở phần 2.
- AEB thật giữa hai lượt: cùng thời điểm sự kiện; c1 khoảng cách nhỏ nhất 2,586 → 2,629 m, quãng dừng 11,469 → 11,405 m — trong dao động chạy lặp (mục 3).
- **Ca an toàn c6 (20 km/h, kích hoạt 50 m, 3 m/s) — track giả:** AEB thật và bản bóng đều không phanh (5/5 lần), nhưng radar mở track từ 0,58 s, trước khi người
  đi bộ chuyển động, và bám sai mục tiêu ~730/789 khung. `perception_shadow.first_off_target` (thêm để chẩn đoán): xe 5,66 m/s ổn định, track ở 27,95 m phía
  trước, lệch phải 5,64 m (lề đường), người đi bộ còn ở 55 m. Vì bộ bám chỉ bám một mục tiêu, track giả có thể che người đi bộ.
- **Thử và gỡ (22/10):** bỏ track có vận tốc mặt đất < 0,5 m/s và cấm mở lại 2 s. Trên CARLA: c6 vẫn 662 khung sai (bỏ 8 lần, mở lại ở vật khác — có thể
  dãy cột/rào), c4 xấu đi (bỏ nhầm người đi bộ, quyết định 4,25 → 4,35 s, 285 khung sai). Đã gỡ, giữ bộ bám hồi quy ở trên. Bước tiếp: ghi điểm radar thô
  quanh track giả để biết vì sao vật lề đường có phần dư Doppler > 0,25 m/s, và cân nhắc bám nhiều mục tiêu.
- **Chưa sang giai đoạn 2:** track giả trên ca an toàn là điều kiện chặn theo ADR-043. Sai số ngang (≤ 0,07 m) và vận tốc đã đạt mức đề xuất; tiêu chí "phát hiện ≤ 0,3 s sau ground truth" cần viết lại theo
  thời điểm người bắt đầu đi (radar Doppler không thấy người đứng yên — đặc tính cảm biến, không phải lỗi bám); ca an toàn ở mục 3. Đổi đầu vào sẽ làm
  quyết định khác ở 3/5 ca, nên cần nhóm chốt tiêu chí trước khi lên `-xosc4`.

## 2. Hiệu chuẩn phanh — `worker/measure_brake.py`

Đặt xe trên Town04 road 40, giữ tốc độ, phanh 100%, đo giảm tốc (hồi quy tốc độ–thời gian) trên dải 0,95·v0 → 6 m/s; bỏ dải ngắn hơn 0,5 s. Ép khối lượng
như lúc chạy thật. Test: `test_measure_brake.py`. `audi.etron`, 2100 kg (`data/brake-etron-20261022/brake_measurement.json`, đo hai lần ra cùng số):

| Tốc độ | 30 km/h | 40 km/h | 50 km/h | 60 km/h |
|---|---|---|---|---|
| Giảm tốc (m/s²) | 5,562 (dải 0,26 s — loại) | 4,723 | 4,649 | 4,637 |
| Quãng dừng (m) | 4,19 | 10,24 | 17,79 | 27,10 |

Đề xuất `carla_full_brake_decel_mps2 = 4,67` (chênh 0,086 giữa 40–60 km/h). Mặc định hiện tại 4,6 lệch 1,5%.
**Cần quyết định:** ghi 4,67 vào DB làm đổi bàn đạp ⇒ kết quả CARLA của xe đó đổi; baseline/candidate phải cùng giá trị. Đề xuất: ghi, và chạy lại baseline
CARLA của xe (không ghép run trước/sau khi đổi), hoặc giữ 4,6 vì lệch nhỏ hơn dung sai chạy lặp.
**Khuyến nghị của thành viên 2 (22/10):** chưa ghi DB. Lệch 1,5% bàn đạp nhỏ hơn dao động đã đo của chỉ số; ghi 4,67 cùng lúc với lần đổi lớn tiếp theo bắt
buộc chạy lại baseline CARLA (giai đoạn 2 radar `-xosc4`), để chỉ một lần mất khả năng so với run cũ. Ghi DB là thao tác của người quản lý dữ liệu xe, không
tự làm trên DB dev.

## 3. Chạy lặp — `worker/repeat_xosc.py`

Chạy N lần (mỗi lần một `run_xosc.py`), ghi `repeat_summary.json` (TB, độ lệch chuẩn mẫu, khoảng; thiếu số không thành 0; run lỗi đếm riêng). Test: `test_repeat_xosc.py`.
n=5 (`data/repeat-radar-20261022`, 121 s): FCW/quyết định/phanh 1,95/2,25/2,50 s cả 5 lần; quãng dừng 10,226 ± 0,052 m (khoảng 0,116); khoảng cách nhỏ nhất
3,558 ± 0,044 m; RMS jerk 38,385 ± 0,010; radar bóng: phát hiện 1,65 s và quyết định 2,25 s cả 5 lần. Khớp dung sai đo 20/10 (n=9).
Thêm 22/10, mỗi ca n=5 (`data/repeat-safe-20261022`, `data/repeat-collision-20261022`):

| Ca | Sự kiện (FCW/quyết định/phanh) | Kết thúc | Quãng dừng (m) | Vận tốc va chạm (m/s) | RMS jerk | Khoảng cách nhỏ nhất (m) |
|---|---|---|---|---|---|---|
| c6 an toàn 20 km/h, 50 m | không có, cả 5 lần | `TARGET_CLEARED` ×5 | — | — | — | 14,135 ± 0 |
| c5 va chạm 50 km/h, 20 m, mưa đêm | 2,20/2,20/2,45 cả 5 lần | `COLLISION` ×5 | 17,568 ± 0,045 (khoảng 0,085) | 12,270 ± 0,021 (0,041) | 17,61 ± 0,34 (0,70) | 0 |

Ca an toàn tất định tuyệt đối (không phanh oan ở AEB thật). Ca va chạm: sự kiện trùng tuyệt đối; số liên tục dao động nhỏ; **RMS jerk dao động 4%** (pha phanh
ngắn, kết thúc bằng va chạm) — lớn hơn nhiều so với ca dừng an toàn (±0,010 trên 38,4).

**Đề xuất của thành viên 2** (chờ thành viên 3 — chỉ số, 5 — regression chốt): (1) sự kiện rời rạc (phát hiện/FCW/quyết định/phanh, lý do kết thúc, có/không
va chạm) phải trùng tuyệt đối; (2) quãng dừng, khoảng cách nhỏ nhất, vận tốc va chạm: chênh ≤ 0,15 m / 0,15 m / 0,1 m/s coi là cùng kết quả (≈ 3 sd lớn nhất
đã đo); (3) RMS jerk: so tương đối ±5% ở ca va chạm, ±0,1 ở ca dừng; (4) ngoài dung sai mới tính là cải thiện/xấu đi. Số chỉ áp cho CARLA `-xosc3`, e-tron.

## 4. Đọc lại và so physics — `case.carla.physics_check`

`CarlaSession.physicsCheck` so thông số yêu cầu (DB → `.xosc`) với số CARLA đọc lại sau khi ép: trường ép được (khối lượng, hệ số cản, trọng tâm) phải khớp
trong 0,1% (`forced_ok`); kích thước mesh (dài, rộng, cao, cơ sở) chỉ báo lệch, ngưỡng 0,05 m (`dimensions_ok`), vì blueprint cố định mesh. Thiếu một trong hai
số thì ghi dòng nhưng không tính là lệch. Không chặn run, không sửa số. Test: `CarlaSessionLogicTest.physicsCheckFlags…`. Trên CARLA thật (5 ca IR không gắn
xe DB): `forced_ok = true`, mesh e-tron dài/rộng hơn kích thước mặc định của IR 0,106/0,103 m ⇒ `dimensions_ok = false`. Phạm vi đã kiểm: chỉ
`vehicle.audi.etron`; xe khác cần chạy `measure_brake.py` và xem `physics_check` trước khi dùng.

## 5. AEB tắt — chờ định nghĩa

Lý do chưa code (22/10): cắt bàn đạp thôi chưa đủ. `Simulator.buildOutcome` tính quãng dừng, thời điểm phanh, RMS jerk pha phanh và điều kiện kết thúc
`EGO_STOPPED` từ `brakeOnsetT`/quyết định của stack; ở chế độ tắt các số đó sẽ mang nghĩa sai nếu không định nghĩa lại. Phương án đề xuất: tham số `.xosc` `vs_aeb_mode = ON|OFF`; ở `OFF`, `CarlaSession` vẫn chạy perception/quyết định để ghi "AEB lẽ ra làm gì" nhưng không áp
bàn đạp; `result.json` ghi `aeb_mode`; regression/tối ưu từ chối run `OFF` làm baseline; đổi identity profile. Cần thành viên 3, 5 chốt: baseline đo "AEB hiện tại",
"AEB tắt" hay cả hai; có cần cột DB (quy trình schema đầy đủ) hay chỉ trong `.xosc`/`result.json`.

## 6. Thí nghiệm 4 xe (PDF §10.1) — đã chạy trên CARLA thật 22/10

PDF phương pháp §10.1 (bước 2–6) cần số đo thật trên 4 loại xe trước khi nói xe nào dùng được. Mới đo `audi.etron`; DB seed đúng một xe.
`worker/vehicle_study.py` làm bước đó bằng một lệnh, dựng trên `measure_brake.measure_once` (đã kiểm trên CARLA thật ở mục 2):

```
worker\.venv-carla\Scripts\python.exe worker\vehicle_study.py --out data\vehicle-study [--speed 50] [--repeats 3]
```

Mỗi xe (`tesla.model3`, `nissan.patrol_2021`, `mercedes.sprinter`, `carlamotors.european_hgv`): đọc physics thực dùng (số bánh, khối lượng); phanh hết lực, không
AEB, `--repeats` lần ở physics mặc định; rồi ba nhóm đổi physics, mỗi nhóm `--repeats` lần: ma sát lốp ×0,5, khối lượng ×1,3, mô-men phanh ×0,5 (ép theo từng
bánh để giữ chênh lệch trước/sau). Quãng dừng dự kiến **tăng** ở cả ba. Phán quyết từng nhóm: `OK` (tăng vượt dao động chạy lặp), `NO_EFFECT` (không
phân biệt được với dao động), `WRONG_DIRECTION`. Ghi `vehicle_study.json` và `vehicle_study.md` (bảng đúng cột của PDF + bảng kiểm chiều).

Điều công cụ **không** làm: ghi DB hay đổi `carla_vehicle_models`; bước 5 của PDF (radar so với ground truth — đã có ở chế độ chạy bóng, mục 1); bước 7
(`FollowLeadingVehicle` với AEB tắt/mặc định — loại kịch bản chưa có, TD-42; AEB tắt — mục 5). Ngưỡng lặp lại được 3% và các tỷ lệ đổi physics là đề xuất, nhóm chốt sau.
Dự báo trước khi chạy: TD-17 ghi đổi ma sát lốp/mô-men phanh không có tác dụng ở 0.9.16 (e-tron), nên có thể hai nhóm đó ra `NO_EFFECT` (kết quả thật ở dưới: dự báo sai). Một xe lỗi (blueprint không có, CARLA từ chối) được ghi lại, không chặn các xe còn lại; mã thoát 3 nếu có xe không đo được.

Kiểm thử: `worker/tests/test_vehicle_study.py` (14 test) dùng xe giả và module `carla` giả, kèm thử đột biến (đảo chiều, bỏ lọc dải ngắn, số thiếu thành 0, bỏ phát hiện
không lặp lại, ép sai bánh) để chắc test bắt được lỗi.

### Kết quả trên CARLA thật (22/10)

CARLA 0.9.16 Windows, Town04 road 40 / lane -4, đồng bộ 0,01 s; phanh 100% từ 50 km/h, không AEB; 3 lần mỗi nhóm (mặc định của công cụ). Lệnh trên cho 4 xe
(`data\vehicle-study`), thêm `--blueprints vehicle.audi.etron` cho xe hiện có trong DB (`data\vehicle-study-etron`). Mã thoát 0, mọi lần đo đều dừng hẳn.
Physics trong `physics_applied` đọc lại đúng giá trị đã ép (khối lượng ×1,3; ma sát lốp 3,5 → 1,75; mô-men phanh mỗi bánh ×0,5).

| Xe | Số bánh | Khối lượng (kg) | Giảm tốc đạt được (m/s²) | Quãng dừng (m) | Lặp lại được? | Kết luận |
|---|---|---|---|---|---|---|
| Sedan (`tesla.model3`) | 4 | 1845 | 3,56 | 23,66 | Có (dải 0,00) | Đo được; ba phép đổi physics đúng chiều |
| SUV (`nissan.patrol_2021`) | 4 | 2355 | 6,01 | 13,97 | Có (dải 0,00) | Đo được; ba phép đổi physics đúng chiều |
| Van (`mercedes.sprinter`) | 4 | 3000 | 5,69 | 14,55 | Có (dải 0,00) | Đo được; ba phép đổi physics đúng chiều |
| Truck (`carlamotors.european_hgv`) | 6 | 7000 | 1,77 | 44,83 | Có (dải 0,00) | Đo được; ba phép đổi physics đúng chiều |
| e-tron (`audi.etron`, xe trong DB) | 4 | 2370 | 4,08 | 20,05 | Có (dải 0,00) | Đo được; ba phép đổi physics đúng chiều |

Quãng dừng (m) khi đổi physics:

| Xe | Gốc | Ma sát lốp ×0,5 | Khối lượng ×1,3 | Mô-men phanh ×0,5 |
|---|---|---|---|---|
| Sedan | 23,66 | 25,78 | 31,50 | 61,95 |
| SUV | 13,97 | 17,05 | 17,99 | 33,12 |
| Van | 14,55 | 17,33 | 18,68 | 34,70 |
| Truck | 44,83 | 46,31 | 62,65 | 114,42 |
| e-tron | 20,05 | 22,20 | 26,57 | 48,58 |

Nhận xét:
- **Dự báo ở trên sai:** đổi ma sát lốp và mô-men phanh **có** tác dụng trên cả 5 xe, kể cả e-tron. Kết luận "không có tác dụng" của TD-17 (đo 01/10) không còn đúng
  với cách ép theo từng bánh hiện tại; đã ghi vào TD-17. Chưa kiểm lại vì sao lần đo 01/10 cho kết quả khác.
- Ba lần đo mỗi nhóm trùng nhau tuyệt đối (dải 0,00): ở chế độ đồng bộ, phép phanh không có nguồn ngẫu nhiên. Tiêu chí "lặp lại được" vì vậy chưa nói gì về dao động
  khi chạy qua ScenarioRunner (mục 3 đo dao động đó).
- Giảm tốc khác nhau nhiều giữa các xe (1,77–6,01 m/s²) và đều thấp hơn mức xe thật phanh hết lực (~8–9 m/s²): số CARLA vẫn chỉ để quan sát/đối chiếu (TD-17).
  e-tron 4,08 m/s² ở khối lượng mặc định 2370 kg, khớp chiều với 4,67 m/s² đo ở mục 2 khi ép 2100 kg.
- Truck có dải đo giảm tốc dài nhất (3,7 s), SUV/Van ngắn nhất (~1,0 s, vẫn trên ngưỡng 0,5 s).

## 7. Ground truth vector cho ego và mục tiêu (13/11/2026)

Kế hoạch 20/10 §5.2 yêu cầu ghi vector vị trí, vận tốc, gia tốc của ego **và** target kèm hệ tọa độ, đơn vị, frame/timestamp và chất lượng dữ liệu.
Trước đó `result.json` chỉ có vết một chiều (`ego_x`, `ego_v`, `ego_a`, `ped_x`, `ped_y`, `ped_vy`) và `frames.csv` chỉ có tốc độ ego.

Thay đổi: `sensor_recorder.py` ghi thêm `sensors/ground_truth.csv`, mỗi tick một dòng cho ego và mỗi người đi bộ/xe khác, lấy từ `ActorSnapshot` của
`wait_for_tick()` (không thêm `tick()`, không thêm RPC mỗi khung; danh sách mục tiêu lấy lại mỗi 0,5 s). Cột: `frame, sim_time_s, actor_id, role, type_id`,
`x/y/z_m, yaw_deg, vx/vy/vz_ms, ax/ay/az_ms2, speed_ms, a_along_v_ms2` (`dot(a, v)/|v|`, để trống khi |v| < 0,1 m/s). `collisions.json` thêm `other_actor_id`
và `gt_frame_before, ego_speed_before_ms, other_speed_before_ms, relative_speed_before_ms`: frame cuối **trước** frame va chạm, độ lớn hiệu hai vector vận tốc;
thiếu dữ liệu thì không ghi (không thành 0). `summary.json` thêm `ground_truth`: số frame, frame hụt, bước thời gian thực, actor, hệ tọa độ/đơn vị và số dòng có
gia tốc phi vật lý. API `GET /runs/{id}/carla-files/ground_truth.csv` và nút **Tải ground truth** ở bảng CARLA. Không đổi `result.json`, lõi AEB hay luật chấm,
nên không đổi identity (`-xosc5`). Test: `test_sensor_recorder.py` (5 test mới), `CarlaWebTest.artifactNamesCannotEscapeTheRunDirectory`.

CARLA 0.9.16 thật, Town04, `.xosc` v5 xuất lại từ `data/radar-cases-20261022/c1`, `c2` (`data/gt-check-20261113/`):

| Ca | Kết thúc | Frame GT | Bước (s) | Hụt | Gia tốc phi vật lý | Va chạm: `impact_speed_mps` (ego) | Tương đối trước tiếp xúc |
|---|---|---|---|---|---|---|---|
| c2 60 km/h, 15 m (2 lần) | `COLLISION` | 262 | 0,01 / 0,01 | 0 | 1 dòng ở 0,00 s | 16,625 | 16,958 (ego 16,671, người 3,0) — trùng cả 2 lần |
| c1 40 km/h, 25 m | `EGO_STOPPED`, quãng dừng 11,594 m | 397 | 0,01 / 0,01 | 0 | 1 dòng ở 0,00 s | — | — |

- Dòng phi vật lý duy nhất là frame đầu: ego −1664 m/s² do ScenarioRunner dịch xe lúc khởi tạo. CSV giữ số thô; dùng gia tốc GT phải bỏ khung này.
- `impulse_ns` của va chạm với người đi bộ là 0,0 ở cả hai lần (CARLA không báo xung lực cho walker); không dùng cột này làm độ nặng va chạm.
- Objective "vận tốc va chạm" hiện vẫn là tốc độ ego (CP_CROSSING). Số tương đối mới chỉ là dữ liệu; chọn dùng số nào là việc của thành viên 3 (§5.3).

## 1c. Giai đoạn 2 perception radar (13/11/2026)

Chi tiết và bảng đầy đủ ở [ADR-043](../../adr/ADR-043-perception-tu-radar-chay-bong-truoc.md) mục "Giai đoạn 2". Tóm tắt:

- **Nguyên nhân track giả c6:** không phải vật lề đường lạ mà là cách bù tốc độ. Tốc độ ego CARLA răng cưa từng tick, lệch pha lần đo radar ⇒ phần dư Doppler
  của **mọi** điểm lệch chung ±0,35 m/s (89% điểm vượt ngưỡng ở c6). Bù bằng tốc độ radar ước lượng từ cảnh tĩnh của cùng lần đo: còn 0,3%.
- **Bộ bám mới:** nhiều mục tiêu, giữ track tĩnh để "hút" điểm, chỉ báo track chuyển động so với mặt đất (ngang từ vị trí, dọc từ Doppler; ≥ 4σ, ≥ 15 mẫu,
  đạt liên tục 0,1 s). Hàng rào tổng hợp khắc nghiệt: 0/100 seed báo nhầm (3σ/10 mẫu: 6/20).
- **Chẩn đoán:** `VSOS_RADAR_DUMP=1` ghi `radar_dump.jsonl` (điểm thô + ground truth mỗi tick) để phát lại bộ bám ngoài CARLA; dữ liệu 6 ca ở
  `data/radar-mtt-20261113/dump-*`.
- **v6 trên CARLA thật** (`data/radar-v6-20261113/`): 6/6 ca chạy xong, 0 khung bám nhầm. Quyết định AEB trùng ground truth ở c1, c3, c4; sớm hơn ở c5
  (va chạm 11,58 thay vì 12,25 m/s — radar CARLA không chịu mưa); c2 có quyết định (2,35 s) mà ground truth không có, vẫn va chạm; c6 không phanh.
- **Còn mở:** tiêu chí phát hiện ≤ 0,3 s không đạt — chờ thành viên 3, 5 chốt tiêu chí theo quyết định AEB; dung sai chạy lặp mục 3 đo ở `-xosc3`, cần đo lại ở
  `-xosc6`; baseline CARLA cần chạy lại bằng `-xosc6`. v6 cũng gói luôn thay đổi thời tiết/`decel_available` 11/11 (exec plan 11/11, điểm D1) vào
  identity mới.

## 3b. Dung sai chạy lặp trên `-xosc6` — chốt 13/11/2026

> **Cập nhật 05/12/2026 (ca xe phía trước, `-xosc16`):** dung sai dưới đây đo trên người đi bộ. Ca CCRb `.xosc` run 277 (e-tron 50 km/h sau xe 35 km/h
> cách 10 m, mưa), 12 lượt CARLA thật: sự kiện rời rạc trùng (T_AEB 1,24 ×12) nhưng vận tốc va chạm 7,58–7,72 m/s (khoảng 0,14, vượt ±0,05 ở 2/12 lượt),
> quãng dừng 16,76–16,99 m, RMS jerk 14,1–14,5; ca 281, 278, 290 trùng trong 0,01. Lệch bắt đầu từ tốc độ giữ đều ở tick đầu, không do camera, không do
> radar (ca xe dùng ground truth). Chưa đặt dung sai riêng cho CCRb — xem TD-71 (và TD-70, xe lơ lửng trong pha giữ tốc độ).

CARLA 0.9.16 thật, e-tron, seed 48846, `.xosc` v6 (radar, vận tốc va chạm tương đối, RMS jerk lọc Euro NCAP từ T_AEB — ADR-043, ADR-052), mỗi ca 5 lần
(`worker/repeat_xosc.py`, `data/v6-final-20261113/repeat-*`):

| Chỉ số | c1 40 km/h, 25 m (dừng) | c5 50 km/h, 20 m, mưa đêm (va chạm) | c6 an toàn |
|---|---|---|---|
| FCW / quyết định / phanh / T_AEB / kết thúc | 2,05 / 2,25 / 2,50 / 2,52 / `EGO_STOPPED` ×5 | 2,05 / 2,05 / 2,30 / 2,38 / `COLLISION` ×5 | không phanh, `TARGET_CLEARED` ×5 |
| Khoảng cách nhỏ nhất (m) | 2,609 ± 0,040 (khoảng 0,091) | 0 | 14,135 ± 0 |
| Quãng dừng (m) | 11,432 ± 0,055 (0,124) | 23,190 ± 0,032 (0,077) | — |
| Vận tốc va chạm tương đối (m/s) | — | 11,971 ± 0,011 (0,026); ego 11,571 | — |
| RMS jerk lọc Euro NCAP (m/s³) | 20,791 ± 0,038 (0,2%) | 10,579 ± 0,112 (1,1%) | — |
| RMS jerk chưa lọc (m/s³) | 41,383 ± 0,927 (2,2%) | 20,180 ± 0,722 (3,6%, khoảng 8%) | — |

Bộ lọc Euro NCAP giảm dao động RMS jerk 3–10 lần so với số chưa lọc. **Dung sai chốt** (≈ 3 sd lớn nhất đã đo, làm tròn lên; chỉ áp cho CARLA
`-xosc6`, e-tron): sự kiện rời rạc (phát hiện/FCW/quyết định/phanh/T_AEB, lý do kết thúc, có/không va chạm) **trùng tuyệt đối**; khoảng cách nhỏ nhất và
quãng dừng **±0,2 m**; vận tốc va chạm **±0,05 m/s**; RMS jerk **±max(0,4 m/s³; 3%)**. Ngoài dung sai mới tính là cải thiện/xấu đi. Chưa nối vào
so sánh của `RegressionSummarizer` (thành viên 5); xe khác cần đo lại trước khi dùng.

**AEB tắt trên CARLA thật** (`out-c1-…-AEBOFF`): xe giữ tốc độ ~11,18 m/s tới hết run, không phanh (`brake_onset_t` trống), khoảng cách nhỏ nhất 0,80 m,
`TARGET_CLEARED` — ở ca c1 người đi bộ qua khỏi làn trước khi xe tới, nên AEB (quyết định 2,25 s, dừng cách 2,6 m) phanh ở ca mà không có AEB cũng
không va chạm. Ca c2 (60 km/h, 15 m): AEB quyết định 2,35 s nhưng va chạm 2,61 s trước khi gia tốc xuống −1 m/s², nên không có T_AEB và RMS jerk trống
(không áp dụng), vận tốc va chạm tương đối 16,915 m/s (ego 16,627).
