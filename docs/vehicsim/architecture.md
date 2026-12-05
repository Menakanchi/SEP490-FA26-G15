# Kiến trúc — VehicSim MVP

Tài liệu kiến trúc của **VehicSim**: vòng khép kín AEB, ban đầu người đi bộ băng ngang;
code hiện tại hỗ trợ CP_CROSSING và CCRS/CCRM/CCRB (ADR-050).
Scenario Forge đã gỡ ngày 04/10/2026 (ADR-032); bộ xuất OpenSCENARIO hiện ở
`src/main/java/com/vsos/core/xosc/XoscExport.java` (ADR-042).

> Hướng dẫn Admin/Analysis đã gộp trong [tài liệu tổng hợp](../failure-analysis-v3/README.md),
> gồm bản đồ code, hợp đồng dữ liệu, cách kiểm thử và giới hạn hiện hành.
> Các bảng tên Python/Forge bên dưới là lịch sử; không phải API đang tồn tại.
> Admin chỉ có ba trang quản trị, không có Overview riêng. Reviewer theo membership workspace;
> Engineer và Reviewer theo membership workspace (ADR-064); ADMIN dùng project nhóm mặc định (TD-30). MANAGER quản lý project workspace được giao (ADR-079), xem danh mục phương tiện chung, không truy cập kỹ thuật khác (ADR-072).

> **Cập nhật 26/11/2026 sau merge:** đã có `OptimizationService` / `core/mobo/MoboEngine`, trial/Pareto và API hủy run/họ/regression/campaign. Campaign nhận snapshot FA v2 và handoff V3 đủ điều kiện; V3 thiếu context hợp lệ chỉ dùng chẩn đoán. Sensitivity/Robustness còn mở. Profile CARLA hiện tại là `carla-0.9.16-xosc16` (ADR-066), động học `1.4`; các định danh v15 ở phần lịch sử bên dưới không dùng cho run mới. Worker trả lỗi khi CARLA không sẵn sàng. Xem [báo cáo kiểm chứng](../LOGIC_AUDIT_REPORT.md).

> Nguồn sự thật: schema DB là [`database/mysql/01_schema.sql`](../../database/mysql/01_schema.sql)
> (code Java đọc/ghi bằng SQL thuần, không có bản mirror); lý do quyết định là ADR-023 →
> ADR-040 trong [`docs/adr/`](../adr/README.md). Tài liệu này vênh với hai nguồn đó
> thì tài liệu này sai.

> **Sau [ADR-039](../adr/ADR-039-backend-java-mo-phong-o-worker-python.md) (14/10/2026) backend là Spring Boot (Java 21)**:
> REST, nghiệp vụ và lưu trữ ở `src/main/java/com/vsos/backend/`. Sau [ADR-042](../adr/ADR-042-loi-aeb-mo-phong-cham-diem-chuyen-sang-java.md) (21/10/2026)
> AEB, bộ động học, luật chấm, bộ lọc, hợp đồng bundle và bộ xuất `.xosc` cũng ở Java (`src/main/java/com/vsos/core/`); `worker/` chỉ còn adapter CARLA.
> Phần dưới còn dùng tên module Python cũ (`describe.py`, `runs.py`…); đối chiếu sang code hiện tại:
>
> | Tên cũ | Hiện nay |
> |---|---|
> | `vehicsim_routes.py` | `ScenarioController`, `SimulationController`, `AnalysisController`, `AebController`, `OptimizationController`, `SystemController` (+ `ApiExceptionHandler`) |
> | `describe.py`, `llm.py` | `DescribeService`, `LlmService` |
> | `family.py` | `FamilyService`, `ScenarioRules` (luật theo category) |
> | `aeb.py`, `bootstrap.py` | `AebService`, `BootstrapService` |
> | `runs.py` + Celery | `RunService` + thread pool `simulationExecutor` (`VehicSimConfig`) |
> | `regression.py` | `RegressionService` |
> | `views.py`, `common.py`, `tables.py` | `SystemViewService`, `ScenarioViewService`, `AebViewService`, `AnalysisViewService`, `SimulationViewService`; `Vs` + `Queries`, SQL thuần qua `Db` (JdbcTemplate) |
> | `aeb_stack.py`, `simulator.py`, `bundle.py`, `evaluation.py`, `openscenario_export.py` | `core/AebStack`, `Simulator`, `Bundle`, `Evaluation` (+ `Filters`), `XoscExport` — port 1:1, khớp fixture ở `src/test/resources/parity` |

## Vòng MVP 6 bước

| Bước | Người dùng làm | URL (code: `frontend/src/app/<URL>/page.tsx`) | API (`/api/v1/vehicsim`) | Code chính |
|---|---|---|---|---|
| 1. Mô tả kịch bản | Câu tiếng Việt → xem/sửa Scenario IR | `/scenarios/new` | `POST /scenarios/describe` | `describe.py` |
| 2. Sinh biến thể | Lưới tham số → họ kịch bản | `/scenarios/new`, `/scenarios` | `POST /families` | `family.py` |
| 3. Chạy baseline | Xem xe/AEB/bộ mô phỏng → chạy biến thể → theo dõi/hủy → Phân tích (mang `scenario_id`) | `/scenarios`, `/analysis/carla` | `GET /context`, `POST /families/{id}/run`, `POST /runs/{id}/cancel`, `POST /families/{id}/cancel` | `RunService`, thread pool Java |
| 4. Phân tích lỗi | Danh sách → detail/evidence → playback; JSON động học hoặc `.xosc` CARLA | `/analysis/failures/**` | `GET /failures`, `/analysis/runs`, `/analysis/runs/{id}`, `/runs/{id}/playback`, `/runs/{id}/bundle`, `/runs/{id}/xosc` | `AnalysisService`, `AnalysisViewService`, `Evaluation` |
| 5. Cấu hình mới & chạy lại | Tạo candidate AEB → regression cùng seed | `/aeb`, `/validation/regression/new` | `POST /aeb/versions`, `GET /regression/preview`, `POST /regression` | `aeb.py`, `regression.py` |
| 6. So sánh & quyết định | Kết quả regression → khuyến nghị → **Reviewer** Accept/Reject/Request more tests | `/validation/**` | `GET /regression/{id}`, `/recommendations/{id}`, `POST /recommendations/{id}/decision` | `regression.py`, `views.py` |

Hai API phụ cho CARLA chạy ngoài backend, dùng ở trang `/analysis/carla` ("Dữ liệu CARLA",
`frontend/src/app/analysis/carla/page.tsx`; trang tự điền mã run từ `source.run_id` của `result.json`):

- `POST /runs/{id}/carla-result` — nộp `result.json` của một run **CARLA** đang `PENDING`/`FAILED`
  (`RunService.submitCarlaResult`). Từ chối run động học (luật cứng 9), run đã `COMPLETED`/`RUNNING` (409), run của
  regression test đã chốt (409) và `result.json` không qua `checkResult`; bỏ đường dẫn artifact client gửi.
  Body tối đa 1 MiB; yêu cầu vượt giới hạn nhận HTTP 413, kể cả khi không có `Content-Length`.
  Cả kết quả upload và kết quả worker phải có seed cùng `source.run_id/scenario_id/scenario_version_id/aeb_version_id/carla_vehicle_model_id`
  khớp run; thiếu hoặc sai trả 400 khi upload. Lưu trong transaction rồi mới phát `RunFinished`, để regression đọc
  kết quả đã commit bằng transaction mới. Test: `CarlaResultSubmissionTest`.
- `POST /telemetry/evaluate` — `frames.csv` + `collisions.json` của `worker/sensor_recorder.py` → số đo sensor và 3 mục
  tiêu MOBO theo định nghĩa ADR-040, bỏ 0,5 s đầu và khung từ lúc va chạm (`TelemetryMetricsService`, chỉ tính, không
  ghi DB). Bỏ frame thiếu/sai thời gian hoặc tốc độ ego (kể cả NaN/Infinity/số âm), giữ tốc độ 0 đo được;
  thiếu cột bắt buộc hoặc không còn frame hợp lệ trả 400, không sinh số 0 giả.
  JSON trả khoá snake_case (`rms_jerk_mps3`, `impact_speed_mps`, `stopping_distance_m`…). Test:
  `TelemetryMetricsServiceTest`.

Từ ADR-041, trang này có luồng chạy trực tiếp bằng OpenSCENARIO: `GET /runs/{id}/xosc`, `POST /scenarios/xosc`
để xuất XML; `POST /runs/{id}/carla` tạo run mới giữ seed/biến thể/xe/AEB, `GET /carla/status` và `/carla/runs`
theo dõi kết nối/hàng đợi, `/runs/{id}/carla-data` + `/carla-files/{name}` đọc sensor/ảnh đã ghi, có kiểm project và
whitelist tên file. Các route ghi vẫn qua role và hạn mức. [Cách chạy Windows](carla-local.md).

Màn 5 thêm ba route đọc (`RegressionReportService`, mọi role đã đăng nhập): `GET /regression/{id}/export.json` và `/export.csv` — gói kết quả
của test đã chạy xong (manifest, tham số, tiêu chí, từng cặp run kèm seed, quyết định; không có email, CSV chống công thức) — và `GET /decisions`
(lịch sử quyết định của Reviewer + chuỗi baseline). Chi tiết regression/khuyến nghị có thêm `candidate_source` (thủ công hay từ chiến dịch tối ưu,
chỉ đọc `optimization_trials`) và `simulator_caveat` (test chạy trên CARLA: phanh chưa hiệu chuẩn, TD-17).

Đợt 2 (21/10/2026): `POST /regression` nhận `variant_ids` tùy chọn (tập biến thể chọn tay, ghi `scenario_set.mode = "custom"`); không gửi thì
giữ cách chọn theo `include_old_critical` / `include_all_variants`. `GET /regression/preview` nhận thêm `variant_ids` và `include_variants`
(trả danh sách biến thể, ca lỗi cũ, ca trước đây an toàn, bộ mô phỏng sẽ dùng). Mỗi cặp trong chi tiết regression và gói xuất có ba mục tiêu
ADR-040 của hai run, đọc thẳng từ cột worker đã ghi — chỉ để Engineer / Reviewer xem, không vào tiêu chí; chưa có trung bình theo tập
(chờ bộ chỉ số chung). Manifest gói JSON có thêm `dt_s`, `max_duration_s`, xe, `bundle_schema`, `code_version` (null) và đường tải `.xosc` từng run.
Run baseline STOPPED không còn được ghép làm baseline (trước chỉ loại FAILED).

Tái cấu trúc 21/10/2026 (không đổi API / JSON / DB — 28 phản hồi API so trước/sau giống hệt): code của màn 5 xếp theo tầng như phần
đăng nhập, không còn nằm trong gói `vehicsim/`. `controller/RegressionController` (route `/regression/**`, `/recommendations/**`,
`/decisions`, cùng tiền tố `/api/v1/vehicsim`); `service/RegressionService` (tạo test, xem trước, ghép cặp, chốt kết quả),
`ReviewDecisionService` (Reviewer quyết định), `RegressionReportService` (gói xuất, lịch sử, nguồn candidate), `RegressionViewService`
(payload các màn, chuyển ra từ `ViewsService`), `RegressionSummarizer` / `RegressionCriteria` / `RegressionCodes` (hàm thuần);
`repository/RegressionRepository` (mọi câu SQL của màn 5, SQL thuần qua `Db`, không JPA); `dto/RegressionRequests`, `RegressionResponses`
(record, JSON snake_case qua `@JsonNaming`), `RegressionRecords` (dòng DB nội bộ); `exception/RegressionExceptions` (lớp con của
`Vs.InvalidRequestException`, vẫn trả 400). Luật role / hạn mức của mọi controller VehicSim nằm ở `vehicsim/VehicSimAccess`.
Các phần khác có thể chuyển dần theo cùng mẫu.

Trang `/` (Tổng quan) tính trạng thái 6 bước từ dữ liệu thật và chỉ bước tiếp theo;
mỗi màn có thanh tiến trình (`components/FlowBar.tsx`, danh sách bước ở
`components/vehicsimFlow.ts`).

## Sơ đồ

```
Next.js (/, /scenarios, /aeb, /analysis/*, /validation/*)  ──JWT──▶  Spring Boot /api/v1/vehicsim/*  (controller/<chức năng>: chỉ đổi lỗi → HTTP)
                              │
                              ▼
                  *Service (Java)  ──JdbcTemplate──▶  MySQL (schema nhánh 30 bảng đề xuất; DB dev chưa áp 012)
                              │ dispatch(run_ids) sau commit
                              ▼
              thread pool `simulationExecutor` (CARLA: 1 luồng) → executeRun(run_id) → bundleForRun() (= JSON "Tải JSON chạy CARLA")
                                           ▼  CARLA: tiến trình con có timeout, scenario.xosc → result.json (kèm kết quả chấm); động học: gọi thẳng lõi Java
        simulator_version = vehicsim-kinematic-1.0      simulator_version = carla-<x.y.z>
            trong tiến trình Java (core.Simulator)          VEHICSIM_CARLA_COMMAND <scenario.xosc> --out runs/<id> --fast
                                     │                       (worker/run_xosc.py, cần server CARLA)
                                     └──────────┬───────────────────────┘
                                                ▼  cả hai dùng chung com.vsos.core.aeb.AebStack + Evaluation (CARLA qua cầu nối stdio)
                        Java ghi result.json → simulation_runs + collision_events/failures/root_causes(/artifacts)
                        → sự kiện RunFinished → RegressionService.tryFinalize()
                        CARLA có camera: trả khóa CARLA rồi CarlaVideoService (pool `videoExecutor`, 1 luồng) ghép video.mp4
                        bằng worker/make_video.py → simulation_artifacts VIDEO_MP4 (từ 05/12/2026; worker chạy --defer-video)
```

`VEHICSIM_RUN_MODE=inline` chạy `executeRun` ngay trong request (dùng cho test); mặc định `async` (thread pool).
CARLA luôn 1 luồng (một server CARLA chỉ chạy một lượt một lúc); khóa trong backend cũng bảo vệ nút chạy lại CARLA
khi cấu hình mặc định là động học. Profile `carla-xosc` sinh `scenario.xosc` trước khi gọi `run_xosc.py`; chỉ giữ
bundle JSON làm metadata nội bộ. Identity `carla-0.9.16-xosc15` (bước 0,01 s, người "dừng ở lề" đứng lại, mô-men phanh đã hiệu chuẩn — ADR-051, lệnh phanh kẹp ở μ·g — ADR-052, dưới 6 m/s adapter đặt tốc độ — ADR-053, bảng bàn đạp e-tron và người đi bộ khởi hành sớm — ADR-054, AEB của ca người đi bộ nhận perception từ radar — ADR-043/ADR-055, bù pha tăng lực phanh — ADR-056, hành lang AEB theo bề rộng xe — ADR-057, phanh đúng mốc / bàn đạp feed-forward — ADR-058, bảng bàn đạp 3 xe — ADR-059, bù pha tăng lực Patrol / Sprinter — ADR-061, bỏ khởi hành sớm của người đi bộ vì bộ động học 1.4 cho người tăng tốc dần — ADR-062, bù pha tăng lực riêng Patrol / Sprinter — ADR-063) tách bản `-xosc14` (người khởi hành sớm), `-xosc13` (Patrol / Sprinter chưa bù), `-xosc12` (3 xe bàn đạp tuyến tính), `-xosc11` (phanh trễ một bước), `-xosc10` (hành lang 1,93 m), `-xosc9` (chưa bù pha tăng lực), `-xosc8` (AEB dùng ground truth), `-xosc7` (bàn đạp tuyến tính), `-xosc6` (còn cú dừng gấp), `-xosc5` (chưa kẹp μ·g), `-xosc4` (phanh CARLA chưa hiệu chuẩn), `-xosc3` (dừng ở lề đi vào làn), bản 20 Hz `-xosc2`, bản sửa quỹ đạo ngang khỏi `-xosc1` và runner trực tiếp cũ.
Run `-xosc1`…`-xosc13` chưa chạy bị từ chối thay vì âm thầm chạy bằng profile mới. Mỗi người có hạn mức ghi và số run đang chờ + chạy
(`VEHICSIM_WRITES_PER_WINDOW`, `VEHICSIM_MAX_ACTIVE_RUNS_PER_USER`) vì app mở đăng ký công khai.

## Bản đồ module (`src/services/vehicsim/`)

| File | Trách nhiệm |
|---|---|
| `tables.py` | (cũ) bảng SQLAlchemy Core mirror `01_schema.sql`; nay Java dùng SQL thuần qua `Db` / `Queries` |
| `bootstrap.py` | Workspace/project mặc định (chọn sẵn xe `vehicle.audi.etron`), 4 tham số AEB chỉnh được (`AEB_PARAMETER_SEED`, ADR-040), baseline v1.0 (TTC 1,5 s) |
| `describe.py` | Câu mô tả → LLM → IR đã kiểm; sửa ≤ 3 lần; lùi về luật khi LLM lỗi |
| `family.py` | `FamilySpec` (lưới, giới hạn, ≤ 300 biến thể), tạo họ + bản gốc + biến thể trong một transaction |
| `aeb_stack.py` | **Hệ AEB cần kiểm thử**, dùng chung cho mọi bộ mô phỏng: `AebParams` (4 tham số chỉnh được; 6 tham số cũ là hằng số của lõi — ADR-040), `AebStack.step` mỗi tick = perception (độ tin cậy theo thời tiết/giờ/khoảng cách + nhiễu theo seed) → decision (TTC + hành lang) → control (trễ, actuator, tăng lực phanh). Chỉ thư viện chuẩn |
| `simulator.py` | "Thế giới" động học tất định: xe, người đi bộ, va chạm, μ·g; `make_frame` / `MotionStats` / `build_outcome` dùng chung với CARLA. `DT = 0.05 s`, tối đa 12 s |
| `bundle.py` | Hợp đồng JSON: `vehicsim.variant/v1` (biến thể + AEB + xe + seed) và `vehicsim.result/v1`; `read_spec` nhận cả Scenario IR trần |
| `evaluation.py` | Kết quả `COLLISION` / `NEAR_MISS` / `SAFE`, verdict, false/missed activation, chuỗi nguyên nhân PERCEPTION → DECISION → CONTROL → VEHICLE_DYNAMICS theo ngân sách thời gian (`parameter_code` chỉ là 1 trong 4 tham số chỉnh được, hoặc `null` khi nguyên nhân là hằng số cố định) |
| `runs.py` | Tạo run (seed = `48000 + id biến thể`, bộ mô phỏng theo cấu hình hoặc chép từ run baseline), dispatch inline/Celery, `execute_run` idempotent, `spec_for_run`/`bundle_for_run`, gọi CLI CARLA bằng tiến trình con |
| `regression.py` | Tạo test (chốt xe + bộ mô phỏng), ghép cặp, chốt verdict + `regression_test_items` + khuyến nghị, `summary` tính lại từ run, `decide`, `preview` |
| `aeb.py` | Tạo candidate: tham số trong khoảng, phải khác version cha |
| `views.py` | Payload đọc cho từng màn (failures, run detail, playback, regression, recommendation) |
| `common.py` | `NotFoundError`, `InvalidRequestError`, nhãn hiển thị, `baseline_version`, `active_vehicle` |

Hàng đợi chạy nền là thread pool của Spring (thay Celery, ADR-039); trần thời gian một run theo `SIMULATION_TIMEOUT_S`.

Các lớp `AebStack`, `Simulator`, `Bundle`, `Evaluation` trong `com.vsos.core` là **lõi mô phỏng**: chỉ dùng JDK, không
phụ thuộc Spring/DB (`CoreIsolationTest`). Worker Python không import lõi mà gọi qua cầu nối `vsos-bridge/1`.

## Bộ mô phỏng: động học và CARLA

Hai bộ mô phỏng thay thế nhau sau một hợp đồng (ADR-027). Cả hai nhận **cùng file
JSON**, dùng **cùng `AebStack`**, ghi **cùng `result.json`**, được chấm bằng **cùng
`Evaluation`** (Java):

| | Động học (`core.Simulator`, trong tiến trình Java) | CARLA (`worker/run_xosc.py` + cầu nối) |
|---|---|---|
| Chạy ở đâu | Máy nào cũng được, < 1 s/run | Máy có server CARLA (venv worker, `carla` khớp phiên bản server) |
| Vật lý | Điểm khối, giảm tốc tức thì theo lệnh, μ·g | Xe/lốp/va chạm của CARLA; người đi bộ tăng tốc dần |
| Perception | Mô hình tổng hợp trên ground truth | Người đi bộ: radar 90° + `RadarTracker` từ v9 (ADR-043); xe phía trước: như bên trái. Chưa đọc camera/LiDAR |
| Cảnh | Không có hình | Town04 road 40/lane -4 từ `.xosc`, camera bám xe (`--camera`) |
| Dùng khi | Dev, test tự động, batch nhanh, dự phòng khi demo | Xem tận mắt, quay video, đối chiếu |

Chạy tay bundle JSON bằng bộ động học; CARLA nhận `.xosc` từ đúng run.
Không chuyển JSON thành đầu vào CARLA bằng cách đổi đuôi file:

```bash
java -cp target/classes com.vsos.core.bridge.BridgeMain kinematic vehicsim-run-42.json   # khớp kết quả trên web (cần mvnw compile)
worker/.venv-carla/Scripts/python worker/run_xosc.py vehicsim-run-42.xosc --camera            # CARLA, file .xosc tải từ run CARLA
java -cp target/classes com.vsos.core.bridge.BridgeMain kinematic scenario-ir.json --aeb aeb_v1.2.json --seed 7
```

Kết quả nằm ở thư mục cùng tên file JSON (`--out` để đổi). Thoát `0` = chạy xong (dù
AEB FAIL), `2` = đầu vào sai (JSON sai in đủ mọi lỗi; `run_xosc.py` từ chối `.json`), `3` = CARLA lỗi kết nối/spawn, `4` = bị yêu cầu dừng.

Chạy cả batch trên CARLA: đặt `VEHICSIM_SIMULATOR=carla-xosc` và `VEHICSIM_CARLA_COMMAND` trên
máy có server CARLA (`scripts\dev-carla.ps1 -RestartBackend` tự đặt). Chế độ `carla` (runner JSON trực tiếp) đã gỡ: backend từ chối tạo run mới
và báo lỗi run cũ chưa chạy của profile đó trước khi gọi worker. Khi backend dừng/quá giờ: backend ghi `stop.requested`, `run_xosc.py` dừng ScenarioRunner
và dọn world, quá `STOP_GRACE_S` (15 s) mới giết cả cây; bị giết cứng thì lần chạy sau tự xoá actor sót lại. Run regression luôn chép bộ mô phỏng của run baseline; đổi cấu
hình sang CARLA thì regression tự dựng baseline CARLA mới, không ghép với baseline động học.

Đo thật trên CARLA 0.9.16 (01/10/2026, exec plan
[2026-10-01](../exec-plans/completed/2026-10-01-carla-variant-runner.md)): phanh xe CARLA yếu
hơn mô hình (~4,6 m/s²), và người đi bộ tăng tốc dần nên hay va vào **hông xe** — lộ ra
điểm mù của AEB (TD-18). Không dùng số CARLA làm bằng chứng regression cho tới khi
hiệu chuẩn xong (TD-17).

## Dữ liệu

- **Họ kịch bản = `scenarios`**; mỗi biến thể là một `scenario_versions` với
  `source = GENERATED` và `parent_version_id` trỏ về **bản gốc** của họ. Bản gốc là
  `MANUAL` (nhập tay) hoặc `NATURAL_LANGUAGE` (từ bước 1, giữ
  `natural_language_input`, `llm_model`, `scenario_ir_json.described`). Biến thể ghi điểm lưới
  vào cả IR lẫn cột lọc (`ego_speed_kmh`, `weather`, `road_friction`…). Không có bảng biến thể
  riêng — quyết định của nhóm, đừng tranh luận lại.
- **Run baseline** (`purpose = BASELINE`) và **run regression** (`REGRESSION`, có
  `regression_test_id` + `baseline_run_id`); FK composite ép run regression dùng
  đúng biến thể + seed + bộ mô phỏng + xe của run baseline, và đúng candidate / xe /
  bộ mô phỏng mà regression test đã chốt.
- **AEB**: `aeb_versions` (BASELINE/CANDIDATE/ACCEPTED/REJECTED/ARCHIVED; UNIQUE ép
  mỗi project đúng một BASELINE) + `aeb_parameter_values` cho đúng 4 tham số.
- **Xe**: `carla_vehicle_models` — danh mục xe gồm blueprint, kích thước từ mesh và thông số vật lý cố định,
  không phiên bản, app không sửa (ADR-038); project chọn xe (`projects.carla_vehicle_model_id`), run giữ đúng
  xe nó đã chạy. Bộ động học đọc
  dài/rộng/phanh tối đa; runner CARLA spawn `carla_blueprint_id`, ép khối lượng + hệ số cản + trọng tâm
  (`apply_physics_control`) và ghi bảng đối chiếu xe ↔ CARLA vào `telemetry_json.case.carla.vehicle_check`
  — kích thước không ép được (mesh của blueprint quyết định).
- **Bộ mô phỏng** của run nằm ở `simulation_runs.simulator_version`
  (`vehicsim-kinematic-1.0` hoặc `carla-<x.y.z>`; `simulator_type` để lọc); file của run CARLA (result.json,
  video) ghi đường dẫn vào `simulation_artifacts`.
- **Kết quả chấm** AEB/FCW nằm ngay trong `simulation_runs` (verdict, va chạm, min TTC, phanh oan,
  FCW…), chuỗi khung ở `telemetry_json`. Regression lưu số đếm + `regression_test_items`; bảng tổng hợp
  (`regression.summary`) tính lại từ run. Quyết định của Reviewer ở `engineering_recommendations`.
- Schema trên nhánh đề xuất 30 bảng: ADR-047 thêm `recommendation_decisions` vào 29 bảng của ADR-036/038.
  ADR-047 còn Proposed; người dùng chọn giữ code để nhóm duyệt; migration 013 (đánh số sau 012 admin-integrity của nhánh team).
  Code duyệt/lịch sử trên nhánh cần bảng mới; không chạy code này với DB dev chưa nâng cấp.
  Ý nghĩa từng cột và cách nâng/rollback ở [database-schema.md](database-schema.md).

## Regression và quyết định

Tiêu chí mặc định (`DEFAULT_CRITERIA` trong `regression.py`):

| Tiêu chí | Mặc định | Tắt được |
|---|---|---|
| Không kịch bản an toàn nào thành va chạm (`no_new_collision`) | bật | không |
| Tỉ lệ va chạm không tăng | bật | có |
| Phanh oan tăng ≤ 0,5 điểm % | bật | có |
| Median min TTC thay đổi ≥ −0,1 s | bật | có |
| Cùng seed cho hai version (`identical_seeds`) | bật | không |

> Từ [ADR-044](../adr/ADR-044-nguong-phanh-oan-regression-5-diem.md) (20/10/2026) ngưỡng phanh oan mặc định của test **mới** là 5 điểm %
> (hằng `RegressionService.DEFAULT_FALSE_ACTIVATION_MAX_PTS`, cùng ràng buộc với tối ưu); 0,5 ở bảng trên là mặc định trước ADR-044.
> Test đã tạo giữ ngưỡng đã lưu trong `pass_criteria_json`.

Mọi tiêu chí đang bật phải qua thì verdict mới `PASSED`; trượt mà có ca tệ hơn baseline là `REGRESSED`,
trượt tiêu chí khác là `FAILED` (giao diện gộp hai loại thành FAILED). Chốt xong thì tạo một
`engineering_recommendations`. Chỉ **REVIEWER** được quyết định (`decide`). Theo [ADR-049](../adr/ADR-049-reviewer-chay-regression-de-kiem-tra.md), Reviewer cũng được tạo/chạy
regression trong workspace của mình; người tạo khuyến nghị không tự duyệt (kể cả Reviewer tạo test; DB còn chặn người duyệt = người tạo);
project cá nhân của EXP không có recommendation chờ duyệt: chủ project tự chọn ứng viên `PASSED` làm baseline theo cùng điều kiện dưới đây (ADR-046).
Quyết định cần lý do
và xác nhận; Accept chỉ khi test `PASSED`, baseline của test vẫn là BASELINE hiện hành
và candidate vẫn là CANDIDATE. Accept: hạ baseline cũ `ARCHIVED` **trước**, rồi nâng
candidate thành `BASELINE` trong cùng transaction.

Bài học đo được: trên họ demo 96 biến thể, chỉ tăng TTC (1,6 hoặc 1,8 s) luôn trượt
tiêu chí phanh oan; cấu hình qua được là TTC 1,6 + safety margin 0,5 m + prediction
horizon 1,5 s + brake delay 0,05 s (13 sửa được, 0 xấu đi).

## Bước 1: câu mô tả → Scenario IR

`describe.describe(text)`:

1. Chặn câu quá mơ hồ bằng `is_too_vague_to_generate` (trước khi tốn một lượt LLM).
2. Gọi `llm.call_with_escalation` với JSON Schema của `DescribedScenario`
   (provider theo `LLM_PROVIDER`: `openai` hoặc `deepseek`).
3. Kiểm IR theo giới hạn của simulator; sai thì gửi lỗi lại cho LLM, **tối đa 3 lần sửa**.
4. LLM lỗi hẳn → trích bằng regex/từ khoá (`rule_based`), không bịa số.
5. Mỗi trường có nguồn gốc: `stated` / `inferred` / `assumed` (điền mặc định) —
   giao diện hiện rõ, người dùng sửa thì thành `edited`.

Chỉ hỗ trợ motif người đi bộ băng ngang (kể cả ca dừng ở lề); mô tả khác trả 400.
Giới hạn 30 lượt / 15 phút / người (Redis) vì app public và mỗi lượt tốn tiền.

## Bộ sinh OpenSCENARIO (Java `core/xosc/`)

**Đang dùng cho VehicSim (ADR-041, ADR-042, ADR-050):** `core/xosc/XoscExport` (Java; bản Python cũ đã gỡ) sinh XML OpenSCENARIO 1.0 từ IR hoặc bundle,
không cần CARLA/LLM. CP_CROSSING có ego/người đi bộ, thời tiết, trigger khoảng cách, polyline băng đường và
ParameterDeclarations cho seed/AEB/xe/source. `run_xosc.py` gọi ScenarioRunner v0.9.16 bằng file này; adapter
`vehicsim_aeb_control.py` chỉ đọc trạng thái CARLA và gửi cho lõi Java qua cầu nối, không có bản AEB thứ hai. XML dùng
LanePosition trên road 40/lane -4 Town04 để lấy đúng cao độ; mọi vị trí trong dải IR hiện có nằm trong đoạn thẳng.
Golden mới được kiểm XSD bởi `OpenScenarioSchemaTest`; `XoscExportTest` và `XoscReadParityTest` kiểm byte (trùng bản Python cũ),
round-trip metadata, trigger khoảng cách, dải biên và bộ sinh offline. Nút xuất có trên màn mô tả, chi tiết run và phát lại.

**Converter Forge cũ chỉ để đối chiếu (ADR-032):**
`convert_spec_to_xosc(ScenarioSpec) -> str` sinh OpenSCENARIO 1.0 chạy được bằng ScenarioRunner
0.9.15; `try_convert_spec` trả `(xosc, None)` hoặc `(None, ValidationIssue)` thay vì ném lỗi. Code
thuần, tất định (cùng spec → cùng byte, kiểm bằng 6 file mẫu trong `tests/test_openscenario/goldens/`
và XSD OpenSCENARIO 1.0), không gọi LLM. Đầu vào `ScenarioSpec` theo taxonomy Forge (cut-in, sudden brake, …)
không được đưa lại vào API hiện tại. CPLA/TURNING/CUT_IN chưa triển khai (TD-42).

## Tập baseline bàn giao từ màn phân tích (22/10/2026)

- `GET /analysis/dataset?scenario_id=...` xem trước các biến thể GENERATED của một họ.
  Chọn nhóm xe/simulator có nhiều baseline run hoàn tất nhất; hòa thì sắp theo ID xe/simulator.
  Mỗi biến thể lấy run hoàn tất mới nhất của baseline hiện tại trong nhóm đó; giữ ca an toàn và NOT_RUN.
- `POST /analysis/datasets` nhận `scenario_id` và `preview_token`; quyền ghi + limitWrites,
  transaction REPEATABLE_READ và kiểm token để không lưu nhầm preview đã thay đổi.
- `GET /analysis/datasets/{id}` đọc snapshot cùng project, không chọn lại run; trả
  `baseline_current` riêng để cảnh báo baseline đã đổi. UI bàn giao `/aeb?dataset_id=...`.
- Snapshot lưu trong `analysis_results` với loại BASELINE_DATASET, method IMMUTABLE_SNAPSHOT;
  schema JSON `vehicsim.analysis-dataset/v1`, chỉ số AS_STORED. DB cũ cần migration 009.
- Chi tiết run bổ sung `motion_telemetry` từ các trường đã lưu; TTC nhận thức và GT tách riêng.
  Biểu đồ TTC chính không thay TTC nhận thức bị thiếu bằng TTC ground truth.
- Dashboard `GET /analysis/runs` đọc mọi trạng thái baseline; KPI và items dùng cùng scope.
  Chi tiết `GET /analysis/runs/{id}` giữ riêng run kỹ thuật chưa có kết quả.
- `POST /analysis/selections` lưu v2 với hai tập độc lập theo biến thể, mỗi tập giữ ca an toàn.
  `GET /analysis/datasets/{id}/handoff` chặn v1/cũ/thiếu artifact hoặc source thay đổi;
  /aeb chỉ nhận dữ liệu đã kiểm, không chạy optimizer/candidate.
- Bộ tổng hợp JDK-only `core/AnalysisMetrics` được dashboard và snapshot dùng chung.
  Chốt ngày 22/10: giữ công thức legacy, không đổi số đo lịch sử; hợp đồng
  [analysis-metrics-contract.md](analysis-metrics-contract.md) ghi rõ nguồn và giới hạn.
- Sensor CARLA tính lại vẫn là nguồn khác; hợp đồng pha phanh/bộ lọc/impact mới còn mở.
  Không dùng snapshot để khẳng định đã có MOBO hay đủ bằng chứng phê duyệt.
- Kiểm chứng: AnalysisDatasetTest, AnalysisSnapshotTest, VehicSimSecurityTest.
  UI smoke cuối dùng backend/MySQL test thật; xem [bàn giao phần 3](../exec-plans/completed/2026-10-22-hoan-thien-phan-3.md).

## Xác thực

- Đăng ký và quên mật khẩu: email → mã 6 số (TTL 600 s, tối đa 5 lần nhập sai,
  gửi lại sau 30 s, giới hạn theo IP). Mã lưu **HMAC** trong Redis, không lưu MySQL.
- Không tiết lộ email có tồn tại: đăng nhập và quên mật khẩu phản hồi và thời gian như nhau (gửi mail chạy nền). Riêng bước xin mã
  đăng ký trả 409 khi email đã có tài khoản ([ADR-070](../adr/ADR-070-dang-ky-bao-email-da-co-tai-khoan.md)), sau hạn mức theo IP.
- Hai cách đăng ký, backend chọn bằng `REGISTRATION_MODE` (`auto` | `one_step` | `otp` | `closed`; `GET /auth/register/mode` cho
  frontend biết): `otp` = `POST /auth/register/request` rồi `/verify` (chỉ chủ email mới đăng ký được, cần SMTP);
  `one_step` = `POST /auth/register` tạo tài khoản luôn, không xác minh email. `auto` chọn `otp` ở production và `one_step`
  ở dev (chưa cần SMTP). Ở chế độ `otp` route một bước trả 403; backend cảnh báo lúc khởi động nếu `otp` mà chưa có SMTP,
  hoặc `one_step` ở production. Giá trị lạ làm backend không khởi động (không âm thầm mở đăng ký). Máy kiểm:
  `RegistrationModeTest`; trang `/register` của frontend đọc chế độ rồi hiện form tương ứng.
- Giới hạn tần suất (Redis, cửa sổ `RATE_LIMIT_WINDOW_SECONDS`): đăng nhập theo IP và theo tài khoản (chỉ đếm lần sai),
  xin OTP và đăng ký theo IP, mô tả bằng LLM theo người dùng.
  IP lấy từ `remoteAddr`; đứng sau reverse proxy / Cloudflare thì đặt `FORWARD_HEADERS_STRATEGY=native` để Tomcat thay bằng IP trong
  `X-Forwarded-For` — chỉ khi kết nối đến từ proxy tin cậy (`SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES`), nên không giả IP được bằng header.
- Nhật ký thao tác (`AuditLog`, logger `audit`): `auth.login`, `auth.register`, `auth.password_reset`, `auth.password_change`,
  `regression.decide`, mỗi sự kiện một dòng `event=… outcome=… user=… ip=…`; không bao giờ có mật khẩu, mã OTP hay token.
  `data.export` ghi metadata của một số đường xuất/tải: user ID, loại, ID yêu cầu, mã HTTP và project do server xác định khi có;
  không ghi nội dung, query hay URL ký số. Đây là kết quả request, không chứng minh client đã nhận đủ byte. Tín hiệu
  `data.export_alert` tùy chọn mặc định tắt, chỉ để xem xét chứ không chặn hay kết luận rò rỉ; xem [kế hoạch DLP](../exec-plans/active/2026-11-29-bao-ve-ro-ri-du-lieu.md).
- Mật khẩu 8–72 ký tự và tối đa 72 byte (BCrypt chỉ dùng 72 byte đầu).
- CORS chỉ cho các origin trong `CORS_ORIGINS` (không `*`); Swagger UI / OpenAPI bị chặn ở production; frontend gửi header
  bảo mật (CSP `frame-ancestors 'none'`, `X-Frame-Options`, …) và tự đăng xuất khi backend trả 401 giữa phiên.
- JWT HS256 mang `pwv` (dấu vân tay của password hash): đổi mật khẩu là mọi phiên cũ
  hết hiệu lực. Production (`APP_ENV=production`) không chạy nếu thiếu `JWT_SECRET`; thiếu ở dev thì dùng khoá mặc định
  công khai và backend cảnh báo khi khởi động.
- Vai trò (ADR-035, ADR-071, ADR-072): **mỗi người đúng một role hệ thống** (`users.role_id`) — `ADMIN`, `MANAGER` (quản lý
  workspace được giao, thêm Engineer/Reviewer; xem danh mục phương tiện chung, không truy cập kỹ thuật khác), `ENGINEER` (làm toàn bộ quy trình), `REVIEWER`
  (đọc, chạy regression và duyệt recommendation theo ADR-049), `EXPERIENCER` (tự đăng ký: project cá nhân, mô phỏng, tối ưu, regression; không
  recommendation, không duyệt). Role khác EXPERIENCER do Admin cấp bằng `scripts/CreateAdmin.java --role …`
  (API quản lý user là TD-28). EXPERIENCER làm việc trong project cá nhân (mục dưới); Reviewer lọc project theo membership workspace
  ([ADR-048](../adr/ADR-048-pham-vi-workspace-reviewer.md)); ADMIN vẫn dùng project nhóm (TD-30). App **public** nên giữ tự đăng ký.

## Project cá nhân của EXPERIENCER (31/10/2026)

- Không đổi schema: project cá nhân là `projects.workspace_id IS NULL`, trạng thái `ACTIVE`/`ARCHIVED`; tên duy nhất theo người nhờ
  `uq_projects_personal_name`. Chi tiết nghiệp vụ, lộ trình và bằng chứng ở
  [exec plan](../exec-plans/active/2026-10-31-experiencer-project-ca-nhan.md).
- API `/api/v1/vehicsim/projects` (`ProjectController`): EXPERIENCER quản lý danh sách (`?status=ACTIVE|ARCHIVED&q=&page=&page_size=`, không giới hạn số project), xe chọn được, tạo
  (kèm baseline AEB v1.0), xem, sửa, lưu trữ / bỏ lưu trữ, xoá vĩnh viễn (gõ đúng tên; xoá dữ liệu con trong một transaction rồi xoá
  thư mục run). Chủ project đã được nâng role vẫn đọc được danh sách, chi tiết và hành trình của mình (chỉ xem).
- Hành trình 5 bước: `GET /projects/{id}/journey` suy trạng thái từ dữ liệu, đếm theo baseline hiện hành (vòng). Bước ② xong khi có
  ≥ 1 họ chạy đủ baseline của bộ mô phỏng đang cấu hình; họ thêm sau hiện thành "chưa chạy" chứ không kéo bước ② về. Trạng thái chỉ dùng
  để chọn bước gợi ý; giao diện không hiện dấu "đã xong". `POST /projects/{id}/regressions/{testId}/adopt`
  đổi baseline sang ứng viên đạt kiểm chứng (ADR-046) và mở vòng mới.
- Project đang mở: frontend gửi header `X-VehicSim-Project`; `security/ProjectScope` (bean theo request) chọn project cho
  `ProjectAccess.currentProject()` (Reviewer đi qua `ReviewerScope`, mục dưới). EXPERIENCER chỉ mở được project `ACTIVE` của mình, không gửi header thì mở project hoạt động cập nhật gần
  nhất; role khác bỏ qua header và giữ project nhóm `ACTIVE` đầu tiên.
- Phạm vi xem lượt chạy CARLA (`GET /carla/runs`, `/runs/{id}/carla-data`, `carla-files`, `carla-video`, `carla-video-url`) theo `security/RunViewScope`:
  EXPERIENCER chỉ thấy lượt do chính mình chạy trong project đang mở; ENGINEER/REVIEWER thấy mọi lượt của project thuộc workspace mình là thành viên
  (cả workspace xem chung, project ngoài workspace bị `ReviewerScope` chặn); ADMIN thấy mọi lượt ở mọi project, không cần project đang mở, và có thể chọn xem từng project (`GET /carla/runs?project_id=<id>`; `GET /carla/run-projects` liệt kê các project có lượt, chỉ ADMIN; role khác bỏ qua `project_id`).
  Lượt ngoài phạm vi trả 404 (không lộ lượt có tồn tại). Màn phân tích, regression và tối ưu vẫn giới hạn theo project đang mở như trước.
- Lỗi project trả `{"code": "<TÊN_LỖI>", "detail": "<câu tiếng Việt>"}` (`exception/project/ProjectError`); lỗi khác giữ `{"detail"}`.

## Trang chủ Reviewer, công việc và phạm vi dữ liệu (UC-62/UC-63)

Trang `/` dùng `ReviewerHome` cho REVIEWER; `/validation/decisions` xem từng sự kiện duyệt và chuỗi baseline.
`GET /api/v1/vehicsim/decisions` đọc `recommendation_decisions`; quyết định mới append metadata
người duyệt, thời điểm, lý do, điều kiện và xác nhận cùng transaction cập nhật trạng thái/baseline.
Snapshot cũ có `source=LEGACY_SNAPSHOT`, `confirmed=null`, không dựng lại lịch sử đã bị ghi đè (ADR-047).

`ProjectAccess` request scope đọc principal/header và resolve một lần qua `ReviewerScope.project` theo
`workspace_members`. Reviewer chọn project bằng `X-VehicSim-Project`; context trả `reviewer_projects`,
`reviewer_can_decide` và cho phép `vehicle=null`. Frontend chờ context, chốt ID trước khi mount màn con;
JSON, tải file, POST regression và POST quyết định dùng cùng ID. Đổi mật khẩu giữ project; đăng nhập khác/đăng xuất xóa lựa chọn.
Reviewer tạo regression hoặc quyết định thiếu header trả 400. Ngoài scope: list rỗng, chi tiết/tải/chạy/quyết định 404; project/workspace
lưu trữ chỉ đọc. Membership/trạng thái được kiểm lại và khóa trong transaction tạo regression hoặc quyết định.
Quyền frontend `canRunRegression` mở riêng nút/form cho Reviewer; `canWrite` vẫn chỉ dành ADMIN/ENGINEER/EXPERIENCER.
`GET /api/v1/vehicsim/reviewer/projects` chỉ cho REVIEWER, không phụ thuộc lựa chọn đang lỗi.
Lỗi context không tự đổi project; nút chọn lại chỉ hiện khi Reviewer còn project hợp lệ. Role khác giữ
context tốt gần nhất khi refresh lỗi. `Queries` không đọc HTTP/security; job nền nhận project ID tường minh.

Quyền workspace (03/11/2026): mọi route workspace cần MANAGER / ENGINEER / REVIEWER (`VehicSimAccess.requireWorkspaceRole`);
ADMIN quản trị workspace ở `/admin`, EXPERIENCER không vào. Xem workspace, thành viên, chat: Manager được gán hoặc thành viên
(`WorkspaceService.requireMemberOrManager`, ngoài phạm vi 404). Task và báo cáo của người khác chỉ người được giao / người nộp
và Manager của workspace xem: danh sách `/workspaces/{id}/tasks|reports` lọc về của mình với thành viên, `GET /tasks/{id}` và
`GET /reports/{id}` trả 404 cho người khác; `/my-tasks`, `/my-reports` chỉ trong workspace còn membership. Danh sách workspace
quản lý, thêm / bớt thành viên, giao / sửa / xoá task, duyệt báo cáo chỉ MANAGER được gán (`requireMemberManager`).
`EngineerWorkspaceController` giữ `/my-workspaces`, `/my-tasks`, `/my-reports`, chi tiết task / báo cáo và chat; cập nhật tiến độ và
nộp báo cáo chỉ còn ở `/my/...` bên dưới (route `PATCH|PUT /tasks/{id}/status`, `POST /reports` trùng đã gỡ).
Sửa workspace (06/11/2026): `PUT /workspaces/{id}` cho Manager được gán đổi tên / mô tả workspace ACTIVE (tên unique, hạn mức
`workspace_update`); đổi Manager / lưu trữ vẫn ở `/admin/workspaces`. Admin xem thành viên qua
`GET /admin/workspaces/{id}/members`, lưu trữ/mở lại qua `POST /admin/workspaces/{id}/archive|restore`;
lưu trữ bị từ chối khi còn lượt chạy, tối ưu hoặc kiểm thử chưa kết thúc. Thành viên và project được giữ nguyên.
Chat `GET /workspaces/{id}/messages` trả `limit` tin mới nhất,
`?after=<id>` chỉ trả tin sau id đó, `?before=<id>` trả `limit` tin ngay trước id đó (nút "Xem tin cũ hơn"; không gửi cả hai). Chat realtime: `GET /workspaces/{id}/messages/stream` (Server-Sent Events, cùng quyền với đọc tin)
gửi `ready` khi nối và `message` cho mỗi tin, đẩy sau khi transaction commit (`WorkspaceChatHub`). Frontend mở bằng `fetch` để
token đi qua header `Authorization` (`apiEventStream`), mỗi lần nối lại tải bù bằng `?after=`. Kênh tự đóng sau 10 phút để kiểm lại
quyền (client nối lại ngay, tin vẫn ở DB); bớt thành viên, đổi Manager, khoá / đổi role tài khoản đóng kênh ngay; tối đa 5 kênh mỗi tài khoản, heartbeat 25 giây.
`SecurityConfig` cho qua lượt `DispatcherType.ASYNC` (bộ lọc JWT không chạy lại ở lượt này). Hub nằm trong bộ nhớ một tiến trình (TD-55).
Tìm người để thêm (08/11/2026): `GET /workspaces/{id}/member-candidates?q=` chỉ trả tài khoản EXPERIENCER đang hoạt động, chưa ở
workspace, có email trùng khớp hoàn toàn với `q` (không phân biệt hoa thường). `q` trống, không giống email hoặc chỉ khớp một phần thì
trả `[]`: Manager không liệt kê hay dò được danh sách người tự đăng ký. Hạn mức riêng `workspace_member_search`.

`/my-work`: `GET /api/v1/vehicsim/my/work`, `PUT /my/tasks/{id}/progress`,
`POST /my/reports` (hai route sau cùng prefix `/api/v1/vehicsim`). Chỉ người được giao cập nhật tiến độ;
DONE do Manager xác nhận; workspace/project lưu trữ khóa cập nhật. Báo cáo chỉ nhận project ACTIVE trong
workspace ACTIVE mình còn membership, task của mình cùng project, link HTTP(S); Manager nhận thông báo.
Lưu một task giữ nháp task khác, đóng/mở form giữ nháp, `/my-work?report=new` mở sẵn form báo cáo.

Máy kiểm: `ReviewerScopeTest`, `VehicSimSecurityTest`, `SystemViewServiceTest`, `MemberWorkServiceTest`,
`MemberWorkSecurityTest`, `RegressionDecisionTest`, `RegressionRepositoryTest`, `RegressionReportServiceTest`;
test client `frontend/tests/reviewer-project.test.mjs` kiểm project qua token rotation và tải file.

## Bất biến và máy kiểm

Tên `test_*` là test Python ở `worker/tests/`; tên dạng LớpTest#phươngThức là test Java ở `src/test/java`. Hàng ghi "_chưa có test_ (TD-33)" là bất biến
còn đúng nhưng test cũ (Python, backend FastAPI) đã ngưng và chưa viết lại bằng Java.

| Bất biến | Máy kiểm |
|---|---|
| Cùng biến thể + seed ⇒ cùng kết quả; seed chỉ đổi nhiễu perception | `SimulatorBehaviorTest#sameSeedGivesIdenticalRun`, `SimulatorBehaviorTest#differentSeedChangesPerceptionNoiseOnlyThroughTheRng` |
| Người dừng ở lề ⇒ phanh oan, không phải va chạm | `SimulatorBehaviorTest#pedestrianStoppingAtTheCurbIsFalseBrakingNotCollision` |
| Va vào hông xe vẫn là va chạm, không bao giờ là phanh oan | `SimulatorBehaviorTest#pedestrianWalkingIntoTheSideIsACollisionNeverFalseBraking` |
| Lõi mô phỏng chỉ dùng JDK, không phụ thuộc Spring/DB/phần còn lại của backend | `CoreIsolationTest#coreImportsNothingFromSpringDatabaseOrTheRestOfTheBackend` |
| Backend Java, kể cả lõi, không dùng CARLA API | `ArchitectureRulesTest#javaBackendNeverTouchesCarlaApi` |
| Logic AEB, mô phỏng, chấm điểm chỉ ở `com.vsos.core`; `worker/` không có bản thứ hai và lõi Python không quay lại | `ArchitectureRulesTest#pythonWorkerHoldsNoAebLogic`, `ArchitectureRulesTest#thePythonCoreStaysDeleted`, `test_no_aeb_logic_lives_in_the_python_worker` |
| JSON tải từ web chạy lại ra đúng kết quả; CLI động học = kết quả backend (run cũ của v1.3 không còn tái lập — TD-40) | `KinematicCliTest#writesTheSameResultAsTheBackendAndSummarisesIt`, `KinematicInProcessTest#producesTheSameResultAsCallingTheCoreAndCarriesTheEngineVersion` |
| CARLA và động học dùng chung một AEB; profile 100 Hz ra cùng quyết định với bộ 20 Hz trên cùng thế giới | `CarlaSessionLogicTest#decisionsMatchThe20HzStackOnTheSameWorld`, `CarlaSessionLogicTest#defaultStackIsUnchangedForTheKinematicSimulator` |
| Run CARLA đi qua tiến trình con; crash/sai phiên bản chỉ hỏng run đó; CLI quá giờ được xin dừng trước khi bị giết | _chưa có test_ (TD-33) |
| Regression không bao giờ ghép kết quả động học với CARLA, hay khác xe (MySQL cũng ép bằng `fk_sr_baseline` / `fk_sr_regression`) | _chưa có test_ (TD-33) |
| Thông số vật lý xe lấy từ DB được áp vào xe CARLA; trường lạ hay số bánh sai bị từ chối (bảng đối chiếu `vehicle_check` của runner trực tiếp đã gỡ cùng `run_variant.py`) | `test_apply_physics_overrides_sets_scalars_com_and_wheels`, `test_apply_physics_overrides_refuses_unknown_fields_and_wheel_count_mismatch` |
| Giảm tốc phanh 100% đo được của xe (`carla_full_brake_decel_mps2`) đi từ DB qua bundle và `.xosc` tới controller; chưa đo thì 4,6 m/s² và XML giữ nguyên | `XoscExportTest#measuredFullBrakeDecelTravelsFromBundleToTheCarlaController`, `XoscExportTest#implausibleFullBrakeDecelIsRejected` |
| Cầu nối CARLA không bịa kết quả: lỗi/đứt ống là run lỗi; Java thoát khi stdin đóng; mỗi run dùng jar lõi chụp riêng nên `mvnw clean` giữa run vô hại | `BridgeProtocolTest#theProcessExitsWhenStdinClosesAndWritesNoResult`, `test_a_dead_java_process_is_an_error_not_a_default`, `test_a_run_keeps_working_after_target_classes_disappears` |
| File ≤ v8: perception radar chạy bóng (ADR-043 giai đoạn 1) không đổi run thật: có/không radar thì khung, sự kiện, chỉ số trùng từng trường; vật tĩnh/mặt đường không thành track | `BridgeProtocolTest#onV5RadarShadowIsMeasuredButNeverChangesTheRealRun`, `RadarTrackerTest#staticClutterAndRoadReturnsNeverStartATrack` |
| v9 (ADR-043 giai đoạn 2): AEB thật của ca người đi bộ trên CARLA nhận perception từ radar, ground truth chạy bóng để so; thiếu radar là lỗi, không "không thấy gì"; vật tĩnh (kể cả lệch Doppler chung của cả lần đo) không bao giờ được báo; xe phía trước vẫn dùng ground truth | `BridgeProtocolTest#onV6TheRadarDrivesTheRealAebAndGroundTruthIsTheShadow`, `BridgeProtocolTest#onV6APedestrianRunWithoutRadarIsRejectedNotSilentlyBlind`, `RadarTrackerTest#aStaticRoadsideObjectWithTheCommonDopplerOffsetIsNeverReported`, `RadarTrackerTest#aFenceAlongTheRoadIsNeverReported`, `CarlaSessionLogicTest#radarDrivesTheAebOnlyForPedestriansOnTheCurrentProfile` |
| Tắt backend giữa run CARLA: ghi cờ dừng trước để worker tự dọn world, quá hạn mới giết | `CarlaWebTest#shuttingDownMidRunAsksTheWorkerToCleanUpBeforeKillingIt` |
| Adapter CARLA áp góc lái của chính tick đó (không dùng `get_control()` của tick trước) và phanh/ga do lõi Java quyết định | `test_brake_override_keeps_this_ticks_steering` |
| Mọi tham số AEB được simulator dùng; seed Java khớp SQL; AEB có đúng 4 tham số chỉnh được | `AebParameterSeedTest#everySeededParameterIsUsedByTheSimulator`, `AebParameterSeedTest#javaParameterSeedMatchesSqlSeed`, `SimulatorBehaviorTest#aebHasExactlyTheFourTunableParameters` |
| Mọi route `/api/v1/vehicsim/*` cần đăng nhập; ENGINEER / EXPERIENCER / ADMIN ghi kỹ thuật được, MANAGER chỉ xem danh mục phương tiện chung và không truy cập kỹ thuật khác | `VehicSimSecurityTest#everyVehicsimRouteRequiresLogin`, `VehicSimSecurityTest#technicalRolesCanReadButOnlyWriteRolesCanWrite`, `VehicSimSecurityTest#managerCannotBypassTechnicalPagesUsingDirectApiRequests` |
| Chỉ REVIEWER quyết định recommendation; được chạy regression theo ADR-049, không chạy baseline độc lập; chỉ ADMIN khởi tạo dữ liệu | `VehicSimSecurityTest#onlyReviewerCanAcceptOrReject`, `VehicSimSecurityTest#reviewerCanRunRegressionWithoutGainingScenarioOrCandidateWrites`, `VehicSimSecurityTest#onlyAdminCanBootstrap` |
| EXPERIENCER chỉ mở project `ACTIVE` của chính mình (project người khác, project nhóm, project lưu trữ bị chặn); role khác bỏ qua header, giữ project nhóm | `ProjectScopeTest#theHeaderMustPointToAnActiveProjectOfTheExperiencer`, `ProjectScopeTest#otherRolesKeepTheTeamProjectAndIgnoreTheHeader` |
| API project cá nhân cần đăng nhập; quản lý / làm việc chỉ EXPERIENCER, chủ project đã đổi role chỉ đọc; ghi qua hạn mức; lỗi mang tên lỗi và câu tiếng Việt | `ProjectSecurityTest#onlyExperiencersManageAndWorkInPersonalProjects`, `ProjectSecurityTest#ownersWhoChangedRoleStillReadTheirPersonalProjects`, `ProjectSecurityTest#writesHonourTheQuotaButReadsDoNot`, `ProjectSecurityTest#projectErrorsCarryTheirNameAndVietnameseDetail` |
| Project cá nhân: chỉ chủ project chọn ứng viên làm baseline, chỉ khi test PASSED, baseline chưa đổi, ứng viên chưa quyết định, có lý do và xác nhận (ADR-046) | `ProjectServiceTest#aPassedCandidateBecomesTheBaselineWithTheReasonKept`, `ProjectServiceTest#adoptingNeedsAReasonAConfirmationAndAFinishedPassedTest`, `ProjectServiceTest#anOutdatedTestOrADecidedCandidateCannotChangeTheBaseline` |
| Hành trình: bước đang chạy không tính là xong; thêm họ kịch bản sau không kéo bước baseline về; chỉ đếm run của bộ mô phỏng đang cấu hình | `ProjectServiceTest#theBaselineIsDoneOnlyWhenEveryCurrentVariantHasACompletedRun`, `ProjectServiceTest#addingAFamilyLaterKeepsTheBaselineStepDoneAndListsTheFamilyAsPending`, `ProjectServiceTest#onlyTheOwnerReadsTheJourneyCountedOnTheConfiguredSimulator` |
| Không giới hạn số project; danh sách theo trạng thái, tìm theo tên, phân trang; có lượt chạy thì không đổi xe; còn việc chạy thì không lưu trữ / xoá; xoá vĩnh viễn phải gõ đúng tên | `ProjectServiceTest#thereIsNoLimitOnHowManyProjectsAreActive`, `ProjectServiceTest#theListIsPagedPerStatusAndSearchedByName`, `ProjectServiceTest#theVehicleIsLockedOnceTheProjectHasRuns`, `ProjectServiceTest#runningWorkBlocksArchiveAndDelete`, `ProjectServiceTest#deleteNeedsTheExactNameThenRemovesRowsAndRunFolders` |
| Chỉ REVIEWER quyết định recommendation; REVIEWER được chạy regression, không ghi kịch bản/candidate/baseline độc lập; chỉ ADMIN khởi tạo dữ liệu | `VehicSimSecurityTest#onlyReviewerCanAcceptOrReject`, `VehicSimSecurityTest#reviewerCanRunRegressionWithoutGainingScenarioOrCandidateWrites`, `VehicSimSecurityTest#onlyAdminCanBootstrap` |
| Người tạo khuyến nghị không tự duyệt | `RegressionDecisionTest#theAuthorOfTheRecommendationCannotApproveIt` |
| Accept hạ baseline cũ trước rồi nâng candidate; Reject giữ baseline; Request more tests không đổi version | `RegressionDecisionTest#acceptDemotesTheOldBaselineBeforePromotingTheCandidate`, `RegressionDecisionTest#rejectMarksTheCandidateButKeepsTheBaseline`, `RegressionDecisionTest#requestingMoreTestsChangesNoVersion` |
| Candidate chạy đúng seed baseline | _chưa có test_ (TD-33) |
| Test FAILED không Accept được; test chưa xong không quyết định được | `RegressionDecisionTest#aFailedTestCanNeverBeAccepted`, `RegressionDecisionTest#aTestThatHasNotFinishedCannotBeDecided` |
| Quyết định cần lý do + xác nhận; quyết định cuối không bị ghi đè | `RegressionDecisionTest#decisionNeedsAReasonAndExplicitConfirmation`, `RegressionDecisionTest#aFinalDecisionCannotBeOverwritten` |
| Baseline đã đổi ⇒ không Accept test cũ; candidate đã quyết định ở test khác ⇒ không Accept/Reject | `RegressionDecisionTest#acceptIsRefusedWhenTheBaselineChangedSinceTheTestRan`, `RegressionDecisionTest#acceptOrRejectIsRefusedWhenTheCandidateWasAlreadyDecidedElsewhere`, `ReviewDecisionServiceTest#utcid07` |
| Tiêu chí regression bắt buộc không tắt được; kết luận (confidence) cần PASS + không ca nào xấu đi + đủ kịch bản | `RegressionRulesTest#defaultsKeepRequiredCriteriaOn`, `RegressionRulesTest#confidenceNeedsPassAndNoRegressionAndEnoughScenarios` |
| Tham số candidate nằm trong khoảng; preview khớp bộ kịch bản thật của test | _chưa có test_ (TD-33) |
| Candidate chạy đúng seed của run baseline (đã có test, bổ sung cho dòng "_chưa có test_" ở trên) | `RegressionPairingTest#aRegressionRunCopiesTheSeedOfItsBaselineRunNotTheDefaultSeed` |
| Regression không ghép động học với CARLA, hay khác xe (đã có test, bổ sung cho dòng ở trên) | `RegressionPairingTest#aKinematicBaselineIsNeverPairedWithACarlaRunEvenWhenCarlaIsConfigured`, `RegressionPairingTest#aCarlaBaselineIsNeverPairedWithAKinematicRunEvenWhenKinematicIsConfigured`, `RegressionPairingTest#aBaselineRunOnAnotherVehicleCannotBePaired`, `RegressionPairingTest#theBaselineLookupIsScopedToTheConfiguredSimulatorAndVehicle` |
| Preview khớp bộ kịch bản thật của test (đã có test); run bị dừng/hỏng không cho verdict | `RegressionPairingTest#thePreviewMatchesTheScenarioSetOfTheTestThatIsCreated`, `RegressionPairingTest#aStoppedRunMakesTheTestFailWithoutVerdictOrRecommendation` |
| Ngưỡng phanh oan mặc định 5 điểm %; test cũ giữ ngưỡng đã lưu (ADR-044) | `RegressionRulesTest#defaultFalseActivationThresholdIsFivePoints`, `RegressionRulesTest#aTestStoredWithTheOldThresholdIsStillJudgedByIt` |
| Gói xuất chỉ cho test đã xong, không email, CSV chống công thức; lịch sử baseline gồm baseline khởi tạo | `RegressionReportServiceTest#anUnfinishedTestCannotBeExported`, `RegressionReportServiceTest#theExportCarriesTheManifestPairsSeedsAndDecisionButNoEmail`, `RegressionReportServiceTest#theCsvHasOneRowPerPairAndNeutralisesFormulas`, `RegressionReportServiceTest#theHistoryListsDecisionsNewestFirstAndTheBaselineChainWithItsInitialBaseline` |
| Route xuất / lịch sử dành cho các role kỹ thuật, MANAGER không truy cập; ADMIN / ENGINEER / EXPERIENCER tạo regression như cũ; REVIEWER cần project tường minh, membership và trạng thái ACTIVE | `VehicSimSecurityTest#regressionExportsAndDecisionHistoryAreAvailableToTechnicalRoles`, `VehicSimSecurityTest#reviewerRegressionRequiresAnExplicitProjectAndHonoursWriteQuota`, `RegressionPairingTest#reviewerRegressionCannotStartWithoutMembershipOrInArchivedProjectsAndWorkspaces` |
| Run baseline FAILED / STOPPED không bao giờ được ghép làm baseline của regression | `RegressionPairingTest#aStoppedOrFailedBaselineRunIsNeverReusedAsTheBaseline` |
| Tập biến thể chọn tay: đúng các biến thể đã chọn, phải thuộc họ và không rỗng, preview khớp test; không gửi thì như cũ | `RegressionPairingTest#aHandPickedSetRunsExactlyThoseVariantsInFamilyOrderAndIsRecorded`, `RegressionPairingTest#aHandPickedSetMustBeNonEmptyAndBelongToTheFamily`, `RegressionPairingTest#thePreviewOfAHandPickedSetMatchesTheTestAndListsTheVariants`, `RegressionPairingTest#withoutVariantIdsTheOldSelectionIsKept` |
| Ba mục tiêu ADR-040 hiện theo từng cặp nhưng không quyết định verdict; NULL giữ nguyên, không thành 0 | `RegressionRulesTest#objectivesAreShownPerPairButNeverDecideTheVerdict` |
| Luật theo category kịch bản (ADR-040) | `ScenarioRulesTest#checkThrowsInvalidRequestWithEveryProblem`, `ScenarioRulesTest#everyCategoryOfTheSchemaEnumIsKnown` |
| IR từ LLM ngoài khoảng bị báo để sửa; LLM trả lời qua tool-call ép cấu trúc | `DescribeServiceTest#outOfRangeValuesAreReportedForRepair`, `DescribeServiceTest#llmPathParsesTheForcedToolCallAndComputesCost` |
| LLM lỗi ⇒ lùi về luật; mô tả mơ hồ bị từ chối trước khi gọi LLM | `DescribeServiceTest#withoutApiKeyDescribeFallsBackToRulesAndSaysWhy`, `DescribeServiceTest#vagueSentencesAreRejectedBeforeAnyLlmCall` |
| Bước 1 cần quyền ghi (ENGINEER/EXPERIENCER/ADMIN); MANAGER không truy cập nghiệp vụ kỹ thuật | `VehicSimSecurityTest#technicalRolesCanReadButOnlyWriteRolesCanWrite` |
| Giới hạn tần suất của bước 1; họ từ mô tả giữ nguồn `NATURAL_LANGUAGE` | _chưa có test_ (TD-33) |
| Mọi lời gọi LLM qua `LlmService`; test không gọi LLM thật (máy chủ giả) | `ArchitectureRulesTest#onlyLlmServiceKnowsTheLlmProviders`, `DescribeServiceTest` |
| Không lộ email có tồn tại hay không (trừ bước xin mã đăng ký, ADR-070); mã OTP chỉ lưu dạng hash gắn mục đích, dùng một lần | `AuthPrivacyTest#registrationCodeIsNotSentToAnEmailThatAlreadyHasAnAccount`, `AuthPrivacyTest#wrongPasswordAndUnknownEmailGiveTheSameError`, `AuthPrivacyTest#otpIsStoredOnlyAsAPurposeBoundHash`, `AuthPrivacyTest#otpWorksOnceAndOnlyWithTheRightCode` |
| Đăng ký OTP ở production, một bước ở dev; giá trị lạ không mở đăng ký | `RegistrationModeTest` |
| Mật khẩu ≤ 72 byte; token mất hiệu lực khi đổi mật khẩu; hash PBKDF2 cũ vẫn đăng nhập được | `AuthPasswordRuleTest`, `JwtServiceTest#changingThePasswordHashInvalidatesOldTokens`, `LegacyAwarePasswordEncoderTest` |
| Nhật ký thao tác một dòng mỗi sự kiện, không chèn được dòng giả; mật khẩu / token không vào log | `AuditLogTest#newlinesInAValueCannotForgeASecondLogLine`, `ArchitectureRulesTest#logStatementsDoNotMentionSecretValues` |
| Ô CSV bắt đầu bằng `=` `+` `-` `@` bị vô hiệu hoá | `HardeningTest#csvCellNeutralisesSpreadsheetFormulas` |
| Tài liệu cho agent: ngắn, link sống, tên test có thật, từ điển dữ liệu phủ hết bảng/cột, mọi ADR trong mục lục | `RepoDocsTest` |

`RepoDocsTest` bắt tên test ở bảng này (và ở `AGENTS.md`) phải còn tồn tại — đổi tên test thì sửa bảng.

## Frontend

- Trang VehicSim nằm **thẳng** trong `app/` (`app/page.tsx`, `app/scenarios`, `app/aeb`,
  `app/analysis`, `app/validation`), URL không có tiền tố. Khung riêng `components/VehicSimShell.tsx`
  (sidebar Figma, kiểm tra đăng nhập, Plus Jakarta Sans, token `vehicsim-*`
  trong `globals.css`), theo Figma *VehicSim — FE-12/13/14 UI (Trung)* (file key
  `k6LErf7biJUfWfd320Foe0`). Màn đăng nhập/đăng ký không có trong Figma, dựng theo
  cùng token.
- Client API: `services/vehicsim.ts`; kiểu: `types/vehicsim.ts` (khớp payload
  `views.py`). Component VehicSim nằm thẳng trong `components/`:
  `VehicSimShell`, `VehicSimSidebar`, `VehicSimPage`, `VehicSimContext`, `VehicSimUi`,
  `FlowBar`, `FamilyForm`, `ScenarioMap`, `TelemetryChart`, `vehicsimFlow`, `vehicsimFonts`,
  `vehicsimI18n`.
- `/` là Tổng quan; chưa đăng nhập thì chuyển sang `/login`. Hồ sơ cá nhân ở `/profile` (bấm
  tên ở cuối sidebar). URL cũ `/vs/*` được chuyển hướng trong `frontend/next.config.ts`.
  Mọi trang trong `app/` tự nằm trong `VehicSimShell` (sidebar + kiểm đăng nhập); trang không
  cần đăng nhập thì thêm vào `STANDALONE_PATHS` (`components/AppLayoutWrapper.tsx`).
  Ảnh SVG của Figma nằm ở `frontend/public/vehicsim/`.
- Giao diện tiếng Việt; **DB và API giữ nguyên tiếng Anh**. Câu do backend sinh ra (mô tả
  lỗi, nguyên nhân gốc, tiêu đề, nhãn sự kiện, tóm tắt biến thể, tiêu chí, đánh đổi, bằng
  chứng) được dịch **ở tầng hiển thị** bởi `components/vehicsimI18n.ts` (`vi`, `viSummary`,
  `viWeather`, `viTime`): khớp mẫu câu, giữ số, không khớp thì hiện nguyên văn. Đổi câu
  chữ trong `evaluation.py` / `simulator.py` / `views.py` / `regression.py` thì sửa mẫu ở đó.
  Tên do DB/người dùng đặt (họ kịch bản, tham số AEB, workspace) hiển thị nguyên văn.

## Cấu hình

| Biến | Ý nghĩa |
|---|---|
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | MySQL (mặc định `vehicsim` ở `localhost:3306`) |
| `SPRING_REDIS_HOST` / `SPRING_REDIS_PORT` | Redis: OTP + rate limit |
| `VEHICSIM_RUN_MODE` | `async` (mặc định, thread pool) hoặc `inline` |
| `VEHICSIM_RUN_CONCURRENCY` | Số run song song của bộ động học (CARLA luôn 1) |
| `VEHICSIM_WORKER_PYTHON`, `VEHICSIM_WORKER_DIR` | Python ≥ 3.10 và thư mục `worker/` cho tiến trình con |
| `SIMULATION_TIMEOUT_S` | Trần thời gian một run (mặc định 120; CARLA nên 300) |
| `VEHICSIM_SIMULATOR` | `kinematic` (mặc định), `carla` (runner trực tiếp cũ, đã gỡ ở ADR-042), `carla-xosc` (ScenarioRunner + controller AEB) |
| `VEHICSIM_CARLA_COMMAND` | Lệnh gọi CLI CARLA, JSON list (vd. `["…/worker/.venv-carla/Scripts/python.exe","worker/run_xosc.py","--camera"]`) |
| `VEHICSIM_CARLA_VERSION` | Phiên bản server CARLA mà run mới yêu cầu (mặc định `0.9.15`) |
| `VEHICSIM_DATA_ROOT` | Thư mục `runs/<id>/` của run CARLA (mặc định `./data/vehicsim`) |
| `VEHICSIM_WRITES_PER_WINDOW`, `VEHICSIM_MAX_ACTIVE_RUNS_PER_USER` | Hạn mức ghi và số run chờ + chạy của một người (mặc định 30 / 1500) |
| `APP_ENV` | `development` (mặc định) hoặc `production` (bắt buộc `JWT_SECRET`, tắt Swagger, không log OTP) |
| `JWT_SECRET`, `ACCESS_TOKEN_TTL_MINUTES` | Phiên đăng nhập (`JWT_SECRET`: Base64 ≥ 256 bit) |
| `CORS_ORIGINS` | Origin của frontend được gọi API |
| `OTP_TTL_SECONDS`, `OTP_MAX_ATTEMPTS`, `OTP_RESEND_COOLDOWN_SECONDS` | Mã 6 số |
| `REGISTRATION_MODE` | `auto` (mặc định: production → `otp`, còn lại → `one_step`), `one_step`, `otp`, `closed` (tắt đăng ký công khai; tài khoản do quản trị tạo, 403 ở mọi route đăng ký) |
| `FORWARD_HEADERS_STRATEGY` | `none` (mặc định) hoặc `native` khi đứng sau reverse proxy (TD-36) |
| `RATE_LIMIT_WINDOW_SECONDS`, `LOGIN_ATTEMPTS_PER_IP`, `LOGIN_ATTEMPTS_PER_ACCOUNT`, `OTP_REQUESTS_PER_IP`, `REGISTER_REQUESTS_PER_IP` | Giới hạn tần suất xác thực |
| `LLM_PROVIDER`, `OPENAI_API_KEY`, `DEEPSEEK_API_KEY` | Lớp LLM dùng chung (chỉ bước 1 "Sinh từ mô tả" gọi LLM) |
| `SMTP_*` | Gửi mã qua email (STARTTLS bắt buộc) |
