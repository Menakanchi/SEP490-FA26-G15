# 04 — Ma trận dữ liệu cho FA và đối chiếu CARLA

Audit tĩnh working tree ngày 29/11/2026. `OBSERVED` ở đây chỉ là giá trị do
nguồn mô phỏng/recorder khai báo, không phải đo xe thật. Trạng thái trong bảng
đánh giá **khả năng và giới hạn nguồn**, không khẳng định mọi run đều có trường.
Đường dẫn lấy từ `docs/failure-analysis-v3/README.md`, `JsonInputAdapter`,
`AebTimelineBuilder`, `ImpactAnalyzer` và producer `RunDatasetWriter`.
Không đọc DB nhóm, không chạy CARLA trong đợt audit này.

| Dữ liệu cần | Nguồn / đơn vị | Khả dụng và giới hạn | Đánh giá / ưu tiên |
|---|---|---|---|
| Project, run, variant, seed, repetition, attempt, mode, simulator | `/dataset/identity`, `/source`, DB `simulation_runs` | Adapter chọn source thuộc project/run/attempt hiện hành và kiểm identity; identity trong file là khai báo producer, không tự là phê duyệt. | PARTIALLY_CORRECT / HIGH: cần chứng minh từng môi trường có source và đúng version. |
| 4 tham số baseline | `/outcome/params`, `/dataset/config/aeb/params`; TTC/delay s, max decel m/s², buildup m/s³ | Giá trị cấu hình; có kiểm đối chiếu bản sao; không phải độ trễ hoặc gia tốc đo được. | VERIFIED_CORRECT / HIGH đối với phân biệt config/đo; bản thiếu hoặc lệch không suy ra. |
| AEB ON/OFF | `/dataset/identity/aeb_mode`, bản sao outcome nếu có | ON và OFF tách biệt; OFF có thể vẫn có shadow trace, không gọi là lệnh phanh thật. | PARTIALLY_CORRECT / HIGH; mode sai hoặc thiếu chặn nhận định phụ thuộc mode. |
| Tốc độ xe và vị trí | `outcome.frames[].ego_x/ego_v/ego_a` (core) và `/dataset/time_series/ground_truth` + `frames` (recorder), m, m/s, m/s² | Hai stream có khung và clock riêng; `ego_x` là tọa độ chiếu của core, GT dùng world CARLA; phải kiểm transform, frame và dấu trước khi so sánh. | PARTIALLY_CORRECT / HIGH. |
| Người đi bộ, vận tốc, hướng | Core `ped_x/ped_y/ped_vy`; recorder GT `actor_id`, `role`, `x_m/y_m`, `vx_ms/vy_ms`, `yaw_deg` | Có thể có trajectory; kiểm actor binding và đầy đủ đối tượng. Điểm actor không tự xác nhận hình học thân, điểm va chạm hoặc uncertainty. | PARTIALLY_CORRECT / HIGH. |
| Khoảng cách đến xung đột / gap | `/outcome/crossing_x`, frames, GT, kích thước trong config | `min_distance_m` là scalar gần nhất, không mặc định bằng gap trước xung đột ở một frame quyết định; hình học crossing/phần thân và chuyển đổi có thể thiếu. | PARTIALLY_CORRECT / HIGH; không lấy khoảng cách Euclid làm gap xung đột. |
| Nhận thức mục tiêu và phát hiện | `/outcome/frames[].detected/confidence/perceived_y`, `/outcome/metrics/first_detection_t`; recorder `radar_*`, `obstacle_*` | First detection là mốc producer của luồng radar, chưa chứng minh actor nào, mục tiêu đã quan sát đủ lâu hay là cơ hội phanh đầu tiên. | PARTIALLY_CORRECT / HIGH. |
| Cơ hội phát hiện nguy hiểm / đánh giá | `/outcome/frames[].ttc/ttc_gt`, `/outcome/metrics/aeb_decision_ttc_s` | TTC của một frame là phép dự tính dưới giả định, không mặc định bằng timestamp va chạm và không tự chứng minh nguy cơ theo toàn bộ hình học crossing. | PARTIALLY_CORRECT / HIGH. |
| Mốc quyết định / phát lệnh | `first_detection_t`, `aeb_decision_t`, `brake_onset_t` (giây, clock core) | `AebTimelineBuilder:17-50` tách decision, command; `brake_onset_t` không tự là mốc bàn đạp hay giảm tốc vật lý. | PARTIALLY_CORRECT / HIGH. |
| Điều khiển được áp | recorder `frames.rows` cột `brake`, `throttle`, `steer` | Giá trị readback tại tick không tự chứng minh writer là AEB; ngưỡng mô tả brake>0,05 không là chính sách xác nhận onset vật lý. | PARTIALLY_CORRECT / HIGH; writer/command causality MISSING. |
| Bắt đầu giảm tốc thật | GT `a_along_v_ms2`, `speed_ms`, recorder IMU; mask initialization/post_contact | Có trace/mask, nhưng `AebTimelineBuilder` đặt `physical_onset` UNKNOWN khi thiếu policy và baseline; không thay bằng command onset. | DATA_UNAVAILABLE / HIGH cho mốc đã xác nhận khi thiếu policy/clock. |
| Va chạm | `/outcome/metrics/collision`, `/dataset/collisions/events[]` (frame, time, actor, relative_speed_before_ms) | Cờ core và sensor contact là hai claim; `ImpactAnalyzer` kiểm frame/actor/trước tiếp xúc. `impulse_ns=0` không chứng minh không có va chạm. | PARTIALLY_CORRECT / HIGH. |
| Tốc độ va chạm | `/outcome/metrics/impact_speed_mps`, `/ego_impact_speed_mps`, event `relative_speed_before_ms` | Định nghĩa canonical phụ thuộc simulator version: profile cũ ego speed, profile mới relative; event là tick GT trước contact, khác core collision tick. | PARTIALLY_CORRECT / HIGH; không cộng/trừ hai số như cùng phép đo. |
| Đã dừng hẳn và khoảng cách dừng | Core/GT speed theo thời gian; `stopping_distance_m` | `Simulator.brakePhaseMetrics` cộng phần mô hình `v_last²/(2·decelAvailable)` sau trace; nếu còn chạy khi kết thúc, objective không phải chỉ quãng đã quan sát đến dừng. | PARTIALLY_CORRECT / HIGH; tách trace và model, không đổi scalar MOBO. |
| RMS jerk | `/outcome/metrics/rms_jerk_mps3`; raw `rms_jerk_raw_mps3` và descriptor `/outcome/case/carla/jerk_filtered` | Giá trị canonical có profile lọc và cửa sổ theo phiên bản; GT/IMU có sampling, masks khác; không dùng thay nhau. | PARTIALLY_CORRECT / HIGH; không mặc định mọi sample cùng clock/filter. |
| Timestep, clock, đồng bộ | `/dataset/time_series/clock`, `frame`, `sim_time_s`, `outcome.frames[].t` | Frame id có thể liên kết frames/GT của recorder. Core chỉ t=0, không có world frame; bằng t=0 không chứng minh offset hay đồng bộ. | DATA_UNAVAILABLE / HIGH cho so sánh cross-clock được chứng nhận. |
| Calibration, uncertainty, transform, physical requirement | `/dataset/provenance`, `/dataset/config`, reviewed context khi có | Hash/file declarations không phải calibration hay uncertainty được phê duyệt; không tìm thấy chứng nhận áp dụng cho mọi run từ result đơn lẻ. | DATA_UNAVAILABLE / HIGH; không bịa sai số cố định. |
| Nguyên nhân được xác nhận | evidence report, reviewed context và policy | Thông tin bổ trợ chưa tự chứng minh requirement, actor binding, full encounter, clock, control writer hoặc nguyên nhân. | PARTIALLY_CORRECT / HIGH; giữ nghi ngờ/UNKNOWN khi thiếu. |
| Sealed partition, approved search domain | `analysis_results` snapshot/context và `fa_json_handoffs`; 4 AEB parameter catalog | Tồn tại implementation runtime có gate; dữ liệu phụ thuộc review cụ thể và baseline/currentness, không thể suy từ sample JSON. | PARTIALLY_CORRECT / HIGH; chưa kiểm authority thực tế trong DB nhóm. |

## Quan sát một sample có sẵn — không đại diện toàn bộ dữ liệu

Đọc duy nhất `docs/failure-analysis-v3/handover/examples/inputs/result_run2499_full_dataset_v2.json`;
265.802 bytes, SHA-256 `33c935d8a8075edce3400879ebfd6f543b64fe1b380879eef3719c9899945244`.
File **tự khai** simulator `carla-0.9.16-xosc15`, project 4, run 2499,
variant 1033, attempt 1, AEB ON. Đây là sample lịch sử trên disk; hash xác định
bytes đã đọc, không chứng minh phiên chạy CARLA mới, DB hiện tại, integrity các
artifact bên ngoài hay calibration.

- 393 core frames; 395 recorder rows và 786 GT actor rows. Core phát hiện/ra
  quyết định ở 2,35 s và command onset 2,60 s; sensor ghi contact ở 3,92 s.
  Recorder `frames`/GT có world frame chung, còn core↔recorder chỉ binding
  `DECLARED`, không nâng thành đồng bộ độc lập.
- Canonical relative impact 6,067 m/s và GT ngay trước contact 6,084 m/s;
  các trị số thuộc tick/source khác nhau, nên không trình bày như sai số mô hình.
  Event ghi impulse 0 N·s; điều này không phủ nhận tiếp xúc.
- Hai trị số đọc trực tiếp từ JSON: `/outcome/metrics/ego_final_speed_mps=5,867`
  m/s và `/outcome/metrics/stopping_distance_m=17,518` m. Vì xe chưa dừng khi
  run kết thúc, không thể gọi số thứ hai là quãng CARLA đo đến khi dừng hẳn.
  Source producer hiện tại có cộng đuôi ước tính; chưa xác minh binary đã sinh
  sample xosc15 tương đương source hiện tại hay phân rã chính xác 17,518 m.
  Report có thể chưa phân rã được từng thành phần. Phải phân biệt trong UI và
  không thay đổi ý nghĩa objective.
- Quality mask đánh dấu đoạn khởi tạo, sau contact và một GT acceleration bất
  hợp lý; việc bảng hiện diện không đồng nghĩa mọi mẫu dùng được.

## Ưu tiên thu thập / validation

1. HIGH: kết nối world frame/transform có authority cho core↔recorder và các
   tín hiệu AEB→writer→physical response; lưu kèm version/uncertainty.
2. HIGH: định nghĩa geometry và collision/conflict point cho CP_CROSSING, bind
   actor có hiệu lực; cung cấp calibration domain, giới hạn bất định theo vehicle,
   weather, timestep, version. Không suy domain từ seed hoặc hash.
3. HIGH: xác định stop condition và phân rã trace/model có provenance để so
   sánh; kiểm objective aggregation theo ADR-040/055 trước mọi chỉnh sửa.
4. MEDIUM: đánh giá đầy đủ real runs mới cả ON/OFF và quality masks để đo tỷ lệ
   missing thực tế; không mặc định sample lịch sử đại diện production.
