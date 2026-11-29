# Audit công thức FA V3

Phase 01, 29/11/2026 — chỉ đọc code và tính số độc lập, không sửa thuật toán. Nguồn REF-01…09 và mức truy cập tại [02](02-scientific-reference-catalog.md). Trạng thái đúng phép toán không đồng nghĩa đã xác thực vật lý CARLA, bằng chứng run thật hoặc đủ thẩm quyền kết luận lỗi. Ví dụ là số minh họa, **không phải dữ liệu CARLA**. `result:/…` là JSON pointer vào result.json; `bundle:/…`/`ground_truth`/`collisions` là artifact riêng trong mô hình `Run`, không mặc định chứa trong result.json hay có sẵn từ database. `SOURCE_UNVERIFIED` nêu rõ khi chưa tìm được paper có đúng phương trình; ví dụ chỉ kiểm đại số chứ không thay validation. Ưu tiên là mức rủi ro nếu đem kết quả vào chẩn đoán.

## Ký hiệu chung

`v` tốc độ đầu m/s; `a` độ lớn giảm tốc dương m/s²; `j` tốc độ tăng giảm tốc m/s³; `τ` trễ từ mốc được chọn s; `d` khoảng cách dọc tới biên trước m; `μ` không thứ nguyên; `g=9,81 m/s²`. `T=a/j`, `v₁=v−a²/(2j)`. Giá trị âm gia tốc theo trục khác với độ lớn giảm tốc dương. REF-01 §3.3.2 (6) và §3.3.3 (9) nêu TTC dọc và mô hình tổng khoảng cách. Nội dung REF-02 (3) chỉ thấy qua index, trang gốc chưa truy cập được: **SOURCE_UNVERIFIED**, các nhắc đến REF-02 bên dưới chỉ là gợi ý cần kiểm lại. **P02 dưới đây là phép tích phân riêng từ giả thiết `dv/dt=−min(jt,a)`**, không phải trích nguyên REF-01 (9) hay REF-02 (3); không suy các bài chứng nhận mô hình áp dụng cho xe/mặt đường của project.

## G01–G04: đơn vị, TTC và hình học

### G01 — Chuyển đổi / projection

- `v_m/s = v_km/h / 3,6`; projection tổng quát theo trục xe từ `(x,y)` và yaw ở `GeometryEngine.project` (dòng 25–29), `longitudinalTtc` dòng 31–33. Ví dụ 50 km/h = 13,8889 m/s. `DiagnosticReport.geometry` dòng 110–141 dùng `result:/outcome/frames/*/{t,ego_x,ped_x,ped_y}`, `bundle:/vehicle/{length_m,width_m}` hoặc `result:/outcome/case/carla/physics_applied/{length_m,width_m}`, fixed delta; hardcode bán kính người 0,3 m và heading bằng 0 (`DiagnosticSupport:11–14`). Front anchor trừ nửa chiều dài; không phải bbox transform đo được. Khoảng cách dọc `ped_x−0,3−ego_x` trong `DiagnosticReport:158–168`, không phải khoảng cách Euclid.
- **PARTIALLY_CORRECT / HIGH:** phép biến đổi đơn vị đúng; áp dụng hình học chỉ trong profile, giả định hệ tọa độ và anchor cố định, thiếu tâm bbox/pitch/roll/mesh, uncertainty và calibration. Không kết luận khoảng cách an toàn/tiếp xúc vật lý từ projection; cần chứng minh frame và chiều trước trên dữ liệu thật. Nguồn công thức tọa độ: phép hình học chuẩn áp dụng riêng project; **SOURCE_UNVERIFIED** về nguồn publication đặc thù của adapter.

### G02 — TTC dọc

- `TTC = gap / closing` nếu cả hai hữu hạn, `gap>0`, `closing>0`, ngược lại null; gap m, closing m/s, TTC s. `GeometryEngine.longitudinalTtc:31–33`; REF-01 §3.3.2 (6), sign convention đổi thành tốc độ tiếp cận dương. Ví dụ gap=10 m, closing=5 m/s → 2 s đến mặt phẳng dọc, **không chứng minh va chạm** nếu người ở lệch ngang. `PhysicsFormulaTest:42` có ca này; caller cần xác định gap, trục, frame; code này không tự lấy dữ liệu result.json (các frame nêu G01). So sánh với thời điểm va chạm phải cùng clock và mô hình 2D/giả định chuyển động.
- **VERIFIED_CORRECT / HIGH** cho phép chia và điều kiện dọc; **NOT_APPLICABLE** để khẳng định collision 2D hoặc `frame_time+TTC` là event tương lai. Với v thay đổi, rời làn, crossing/horizon không rõ hoặc closing ≤0 không dùng như collision truth.

### G03 — giao hình chữ nhật và đĩa

- `signed = hypot(max(|x|−L/2,0), max(|y|−W/2,0))−r`, đơn vị m; âm/không dương là giao **mô hình**. `GeometryEngine:35–82`, state `t, boxCenter,targetCenter,yaw`, `Body length,width,radius,clockId,frameId,maximumGap`; adapter `DiagnosticReport:112–121`. Nội suy tuyến tính từng đoạn với yaw cố định, giải bất đẳng thức bậc hai và hợp khoảng; đoạn time không hợp lệ, gap lớn hoặc yaw đổi làm `complete=false`. Ví dụ `L=4,W=2,r=.3`, tâm đĩa `(2.2,0)` → signed −0,1 m. Đây không phải sự kiện sensor; radius .3 và hình hộp là giả định project. Không dùng khi thiếu frame/clock hoặc cần quay thực/tâm bbox đã hiệu chuẩn.
- **PARTIALLY_CORRECT / HIGH:** phép hình học có kiểm thử trong `PhysicsFormulaTest`; độ đúng trên CARLA và uncertainty chưa được chứng thực; lỗi số làm tròn là tolerance solver, không phải uncertainty. **SOURCE_UNVERIFIED** cho nguồn khoa học chuyên biệt của giải thuật. Giữ nhãn geometric intersection và không gán collision.

### G04 — khoảng tách thời gian (PET) theo occupancy mô hình

- Với hai khoảng không chồng lấp `[a₀,a₁]`, `[b₀,b₁]`: `PET=max(a₀,b₀)−min(a₁,b₁)` s. `GeometryEngine.pet:101–109`; chỉ tính khi có area ID, clock, khoảng không bị cắt và không overlap. `DiagnosticReport:123–140` lấy longitudinal/lateral slab của cùng core projection. Ví dụ `[0,1]` và `[1.4,2]` → 0,4 s. Không có PET khi overlap hoặc bị cắt; không gán PET này cho khoảng chiếm dụng độc lập trong thế giới thật khi projection chưa được hiệu chuẩn.
- **PARTIALLY_CORRECT / HIGH:** công thức khoảng hở đúng cho interval được cho; diện tích là broad-phase do project quy ước, không phải chứng nhận near miss. **SOURCE_UNVERIFIED** cho nguồn paper về PET và mapping occupancy cụ thể. Cần validation cùng clock/area.

## P01–P05: mô hình phanh

### P01 — cận giảm tốc có điều kiện

- `a=min(a_config, a_vehicle, a_adapter, μ·9,81)` m/s², nếu thiếu/bất hợp lệ bất kỳ giá trị nào trả `cap=null`, vẫn xuất cận trên đã biết; `StoppingModel.availableDeceleration:15–24`. Nguồn: `result:/outcome/params/max_deceleration`, `bundle:/vehicle/max_brake_decel_mps2`, `result:/outcome/case/carla/full_brake_decel`, `result:/outcome/case/road_friction`; adapter `DiagnosticReport:149–153`. Ví dụ `min(8,9.5,9.13,.65×9.81)=6.3765`. Mặt đường phẳng, bỏ qua grade, tải động, ABS, lực cản; các cận phải cùng nghĩa và có chứng cứ, μ là giả định model chứ không tự đồng nghĩa với μ đo. REF-02 (3) có thành phần `fg` trong mô hình khoảng cách; phép lấy min bốn cận là **project-specific**, không tuyên bố paper xác thực.
- **PARTIALLY_CORRECT / HIGH:** phép min đúng dưới giả định, `MAX_DECELERATION` là cấu hình/giới hạn demand, không phải lực phanh đã đạt. Nếu thiếu sidecar bundle, cận hoặc calibration thì DATA_UNAVAILABLE; không mặc định bù số thiếu. `PhysicsFormulaTest:30–31` kiểm ví dụ và missing, chưa xác thực hệ số/road.

### P02 — trễ + buildup + phanh hằng số

- `StoppingModel.stop/at:25–44`, `DiagnosticReport:149–176`: sau trễ `τ`, giảm tốc tăng tuyến tính `jt` đến `a`, rồi giữ `a`, không đổi hướng và không lùi. Tích phân vận tốc trong pha ramp cho `s_ramp = vT−jT³/6`, `v₁=v−jT²/2`; nếu `v> a²/(2j)`: `s = vτ + s_ramp + v₁²/(2a)`; `t_stop=τ+T+v₁/a`. Nếu dừng trong ramp, `tᵣ=sqrt(2v/j)`, `s=vτ+(2/3)vtᵣ`, `t_stop=τ+tᵣ`. `v=0` → zero. Đầu vào `result:/outcome/frames/*/ego_v` tại decision cùng P01 và `result:/outcome/params/{brake_buildup_rate,brake_activation_delay}`. Code dùng `τ=activation+0,10 s` khi profile khớp; 0,10 là `AebStack.ACTUATOR_RESPONSE_TIME_S`, không phải đo physical lag (`DiagnosticSupport:11–12`). Không cộng thêm delay nào khác khi đã tính trong τ; cần xác nhận mốc quyết định và source đối với từng phiên bản. `a,j` là demand model, không đo lực đạt.
- Ví dụ độc lập: `v=50/3,6`, `a=8`, `j=20`, `τ=.25`: trễ 3,472222 m; ramp 5,342222 m; phanh hằng 9,438549 m; tổng **18,252994 m**, `t=2,186111 s`. Dừng ngay trong ramp: v=1, a=8, j=20, τ=.25 → 0,460819 m. `PhysicsFormulaTest:13–29` có hai nhánh, biên, invalid và tích phân độc lập; chưa chạy test mới trong tài liệu này.
- **VERIFIED_CORRECT / HIGH** cho đại số của mô hình khai báo; **PARTIALLY_CORRECT / HIGH** khi diễn giải là khoảng dừng CARLA: chưa có bằng chứng xe đạt envelope, động cơ phanh, road, mesh, calibration/clock. REF-01 (9) và REF-02 (3) có cấu trúc tương tự nhưng là công thức gần đúng khác, không chứng thực công thức P02 hay điều kiện thực. Giữ mô hình có nhãn dự đoán điều kiện; không biến thành kết luận chắc tránh va chạm. Không dùng nếu cap/j/τ invalid, dữ liệu/phiên bản không khớp, mốc sau collision hoặc acceleration đầu không bằng 0.

### P03 — dừng lý tưởng / gia tốc tối thiểu / nghiệm ngược

- `StoppingModel.ideal:46–49`: `s_ideal=v²/(2a)` m (không trễ, không ramp), ví dụ v=10,a=8 → 6,25 m. `requiredIdeal:50–54` tính `a_req=v²/[2(d−vτ)]` khi `d>vτ`; v=10,d=10,τ=.25 → 6,6667 m/s²; d≤vτ → null không phải vô hạn hữu dụng. `requiredEnvelope:56–65` dùng bisection trên cap cho P02 để tìm cap trong miền đã khai báo, có tình trạng infeasible/đã dừng/cận đủ. Output của runtime `DiagnosticReport:180–183` dùng envelope, không khẳng định `requiredIdeal` luôn được gọi.
- **VERIFIED_CORRECT / HIGH** đối với tích phân/hàm ngược trong miền khai báo; `a_req` lý tưởng không gồm ramp, không phải yêu cầu thực cho target đang chuyển động, không được diễn đạt như ngưỡng được duyệt. REF-01 (9), REF-02 (3) hỗ trợ số hạng hằng gia tốc, nhưng nghiệm ngược/bisection là suy luận project; tests `PhysicsFormulaTest:33` kiểm infeasible.

### P04 — margin và cửa sổ quyết định

- `margin=d−s_stop−m` m, `m` là safety margin không âm (không tự tạo); ví dụ d=20,s=18.253,m=0 → 1.747 m. `StoppingModel.margin:67–71`; `DiagnosticReport:175–193` chỉ xuất `unbuffered_stopping_margin`; approved `stopping_margin` UNKNOWN. `StoppingModel.windows:73–99` giao các khoảng f(t)≥0 với path vận tốc/khoảng cách nội suy, yêu cầu path không phanh và cắt nếu khoảng thời gian thiếu, censor ở biên; x,y,v lấy `result:/outcome/frames` trước decision.
- **PARTIALLY_CORRECT / HIGH:** tại `DiagnosticReport:184–190`, các frame trước decision được chuyển vào `windows(..., true)` mà không thấy kiểm chứng chúng tạo thành unbraked path. Khi dùng decision giả định từ shadow hoặc có tác động phanh/giảm tốc trước đó, tiền điều kiện này có thể không đúng. Output tự gọi `unbuffered_predecision_screen_windows` và `STOP_BOUNDARY_SCREEN_NOT_2D_DEADLINE`, nên đây là rủi ro diễn giải, chưa chứng minh kết luận sai trong run thực. Xác nhận trạng thái điều khiển/quỹ đạo trước khi coi là counterfactual; không suy ra thời điểm cuối tránh người crossing. REF-01 (9) hỗ trợ so sánh khoảng dừng với khoảng sẵn có; các cửa sổ nội suy là cách project điều chỉnh, **SOURCE_UNVERIFIED** cho thuật toán cụ thể.

### P05 — sàng lọc tránh va chạm 2D

- `AvoidabilityAnalyzer.screen/cell:19–72`: người đi bộ có `x(t)=x₀+vₓt`, `y(t)=y₀+vᵧt` theo khoảng đầu vào; ego chạy P02 thẳng; hộp thời gian subdivide cho tới `minimumTimeCell`/`maximumDepth`, xác định có thể tách/đè hoặc unresolved. `DiagnosticReport:194–205` dùng `result:/outcome/frames/*/{ped_x,ped_y,ped_vy}`, bundle kích thước, một demand action; vx người được giả định 0. Ví dụ target y=4 m, W=2,r=.3 thì khoảng cách ngang luôn >1.3 m nếu vy=0 → sàng lọc không giao trong giả định. Không đại diện được pedestrian thay tốc độ, steering, action khác hoặc uncertainty chưa xác thực.
- **PARTIALLY_CORRECT / HIGH:** `screen` luôn để avoidability UNKNOWN, thêm `NUMERICAL_ENCLOSURE_ERROR_UNCERTIFIED`, không cấp certificate; đúng cách không chứng nhận physical avoidability. Phép enclosure và tham số `.001`, depth 15 là phương pháp/sai số thuật toán project, **SOURCE_UNVERIFIED**; không nhầm với uncertainty vật lý. Chưa có predicted collision time đáng tin để so với CARLA, **MISSING/HIGH**; REF-01 (7)/(8) chỉ là TTC tương đối dọc, không xác nhận nghiệm 2D có điều khiển.

## T01/T02: số đo telemetry

### T01 — quãng di chuyển trên cửa sổ ghi

- `s=Σ hypot(Δx,Δy)` (hoặc 3D theo option), m. `PhysicalBrakingAnalyzer.travel:13–25,76–103`; input là các hàng `ground_truth` role ego `{sim_time_s,x_m,y_m,z_m}` và `result:/outcome/case/carla/fixed_delta_seconds`. Chỉ đoạn hợp lệ liền kề không vượt maximumGap; total null nếu gap, partial có nhãn riêng. Ví dụ `(0,0)→(3,4)` là 5 m. Code loại `t>=contact.time` nếu có mốc contact; không âm thầm nối gap, không chắc chắn stop/onset. Phương pháp hình học rời rạc project, **SOURCE_UNVERIFIED** về sai số/nguồn chuyên biệt.
- **PARTIALLY_CORRECT / HIGH:** đây là quãng episode trước tiếp xúc hoặc bị cắt, không phải stopping distance đo từ physical onset đến lúc dừng. Thiếu `ground_truth` hoặc thời gian đồng bộ → DATA_UNAVAILABLE, không thay số bằng giá trị giả.

### T02 — RMS jerk, peak deceleration và tracking

- Chẩn đoán jerk `jᵢ=(aᵢ−aᵢ₋₁)/Δtᵢ`; `RMS=sqrt[Σjᵢ²Δtᵢ/ΣΔtᵢ]` m/s³ ở đoạn hợp lệ. `PhysicalBrakingAnalyzer.jerk:26–35` đọc `ground_truth:/a_along_v_ms2, sim_time_s` qua adapter; timestamp thực, không nối missing. Ví dụ a=0→1 trong .1 s rồi không đổi trong .2 s → sqrt(100×.1/.3)=5,773503 m/s³. Output còn `coveredSeconds`, `unresolvedIntervals`; nếu có gap vẫn có thể có giá trị partial, không diễn giải là cả episode. REF-06 nêu RMS jerk ở abstract nhưng chưa đọc công thức/cửa sổ (**SOURCE_UNVERIFIED**); công thức rời rạc là project adaptation.
- Peak window `max_t (v(t)−v(t+W))/W`, m/s² với v=hypot(vx,vy), W=.1 s, interpolation piecewise và chỉ window đủ dữ liệu (`PhysicalBrakingAnalyzer:49–72,87–94`). Ví dụ 10→9 trong .1 s = 10 m/s²; ảnh hưởng tốc độ sampling/noise, đây không là gia tốc tức thời hay lực phanh đã xác nhận.
- Tracking `sqrt[Σ Δt(e₀²+e₀e₁+e₁²)/3 / ΣΔt]` m/s², `e=reference−measured`, phù hợp nội suy tuyến tính (`:37–47`); e từ 0→2 trong 1 s → 1,154701. Runtime `:106` giữ UNKNOWN vì thiếu aligned feasible-demand trace, không có `result.json` field tương ứng được xác lập. Các phép toán trên **VERIFIED_CORRECT** trong giả thiết; khả năng so với phản ứng thực **PARTIALLY_CORRECT / HIGH**. `PhysicsFormulaTest:55–57` kiểm ví dụ; source thực có nhiễu và calibration/chưa xác định physical onset.

## I01 và ba objectives canonical

### I01 — vận tốc tương đối trước va chạm

- `|v_ego−v_target|=sqrt((Δvx)²+(Δvy)²+(Δvz)²)` m/s, `ImpactAnalyzer.relativeVelocity:12–16`. Ví dụ ego `(10,0,0)` và target `(0,2,0)` → 10,198039 m/s. `extract:17–95` cần `collisions` event `other_actor_id`, frame/time, `gt_frame_before`; bind target trong `ground_truth` theo actor, dùng snapshot trước mới nhất sát event và fixed dt; nếu thiếu thì không dựng vector từ sau va chạm. Scalar `relative_speed_before_ms` và vector tái tạo là hai provenance riêng. Không đồng nhất ego speed với relative speed; dòng simulator cũ có định nghĩa khác (`Simulator:108–117`, `CarlaSession:809`).
- **VERIFIED_CORRECT / HIGH** vector Euclid trong cùng frame; **PARTIALLY_CORRECT / HIGH** như impact thực: chỉ là pre-contact snapshot hữu hạn dt, không nội suy chính xác, đối tượng/clock phải khớp và sensor event có authority. Nguồn phép vector cơ sở, **SOURCE_UNVERIFIED** cho liên hệ và sai số event trong CARLA. Khi không có event hợp lệ → DATA_UNAVAILABLE, không tự lấy post-contact.

- **I01 ON/OFF:** `ImpactAnalyzer.compare:114–132` dùng `Δv = relative_speed_OFF−relative_speed_ON` nếu cả hai có contact scalar và khớp seed, case, simulator, vehicle/variant, params, applied physics và core SHA. Ví dụ OFF=10, ON=7 m/s → giảm quan sát 3 m/s. Đây là hiệu số quan sát của hai lần chạy, không chứng minh quan hệ nhân quả khi timing, disturbances và command writers chưa được kiểm soát; nếu một lượt tránh được va chạm, code không tự đặt speed contact lượt đó thành 0. **PARTIALLY_CORRECT / HIGH** cho suy luận nguyên nhân; subtraction đúng đại số, SOURCE_UNVERIFIED cho chứng nhận matching trong CARLA.

### Q02 — khoảng bất định của hiệu

- `EvidenceGates.differenceBounds:48–52`: `[a_low−b_high, a_high−b_low]`, cùng đơn vị với đại lượng gốc; ví dụ `[9,11]−[4,6]=[3,7]`. Input là khoảng đã được caller cung cấp, không suy từ giá trị đơn result.json; code kiểm hữu hạn và thứ tự. **VERIFIED_CORRECT / MEDIUM** với interval arithmetic, **SOURCE_UNVERIFIED** cho mô hình xác suất và độ bao phủ: đây không phải confidence interval và không tự chứng thực khoảng calibration. Runtime `DiagnosticReport:141,179` vẫn báo uncertainty/validation thiếu.

### Ba objective producer / dataset aggregation

- Canonical `result:/outcome/metrics/{rms_jerk_mps3,impact_speed_mps,stopping_distance_m}` đối chiếu `result:/evaluation/aeb_result/*`, `CanonicalObjectiveReader:9–24`; không thay bằng T01/T02. `ObjectiveExplainer:24–38,86–137`, `MetricProvenanceResolver:138–150` phân biệt nguồn, filter, cửa sổ và phiên bản. CARLA v9+ theo source `CarlaSession:809–835`: relative impact, jerk từ chuỗi ego_a lọc, T_AEB đến hết run; simulator động học hiện hành jerk raw/cửa sổ khác. REF-08 trang 8 định nghĩa T_AEB; **chưa kiểm filter/cửa sổ dự án tương đương toàn bộ protocol**, không tuyên bố certified.
- `Simulator:275–276` nêu stopping distance từ onset đến cuối trace, cộng `v²/(2·decel)` nếu xe còn chạy; phần sau là ngoại suy, không phải toàn bộ đo đến dừng. `ObjectiveExplainer` công bố tách thành phần nhưng không được đồng nhất với P02 (mốc decision, trễ, ramp khác). **PARTIALLY_CORRECT / HIGH** khi UI nói 'đo tới dừng'; cần hiển thị phần quan sát/ngoại suy và mốc. Impact scalar/null và phiên bản source phải giữ nguyên; thiếu đồng bộ không khẳng định bằng vector I01.
- Aggregation `AnalysisMetrics:29–55`: với các run hợp lệ, trung bình `Σx/n`; jerk/stopping không áp dụng nếu không phanh, missing dẫn đến INCOMPLETE; không va chạm thì impact=0 cho mục tiêu tập dữ liệu. Ví dụ impact các run `[2, không va chạm, 4]` → 2 m/s theo quy tắc objective của dự án; số 0 ở đây không phải vận tốc một va chạm. Đây là **quy tắc ADR-040/055, không phải paper**, **VERIFIED_CORRECT** cho phép tính khi thỏa contract; không trộn OFF hoặc missing thành giả thuyết an toàn. REF-07 abstract còn cho thấy thoải mái phụ thuộc dạng xung và hướng, không nên nói RMS jerk duy nhất chứng minh sự thoải mái.

## Những giới hạn cần xử lý ở phase sau

1. **HIGH / DATA_UNAVAILABLE:** đầy đủ provenance, tiếp xúc, `ground_truth`, bbox transform, clock alignment, điều kiện đường, calibrated response và uncertainty cần được kiểm với run CARLA đã persist; source field tồn tại không chứng minh có đủ giá trị.
2. **HIGH / MISSING:** predicted contact time, tốc độ va chạm dự đoán 2D đã xác thực, sai số có miền calibration, physical onset/command applied và paired counterfactual đầy đủ. Không thay bằng TTC 1D hay collision hậu nghiệm.
3. **HIGH / PARTIALLY_CORRECT:** P04 unbraked-path flag cần kiểm tiền điều kiện; P02 screen/cap cần ghi giả định; objective stopping ngoại suy phải ghi rõ. Không thay công thức/policy trong audit này.
4. **MEDIUM / SOURCE_UNVERIFIED:** REF-02 bản trực tiếp bị CAPTCHA; REF-03–07/09 toàn văn hoặc công thức chưa xác minh. Các thuật toán hình học, RMS/cửa sổ rời rạc và P05 project-specific cần nguồn phù hợp và thẩm định độc lập trước kết luận khoa học mạnh.
