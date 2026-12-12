@AGENTS.md

# Bàn giao và vận hành VehicSim cho thành viên mới

Đọc [AGENTS.md](AGENTS.md) trước để biết bản đồ code và các bất biến. File này bổ sung cách dựng máy,
kiểm tra luồng và xử lý những bẫy vận hành đã gặp; dùng chung cho thành viên và trợ lý lập trình.

> **Bắt buộc sau khi pull (30/10/2026):** gói Java đổi từ `com.vehicsim` sang `com.vsos`. Trước khi code tiếp, đọc
> [hướng dẫn cập nhật](docs/vehicsim/huong-dan-cap-nhat-sau-doi-ten-goi.md) và tra mục 7 của
> [quy tắc đặt tên](docs/vehicsim/quy-tac-dat-ten.md) để đổi `package`/`import`.

> **Bắt buộc sau khi pull (06/12/2026, [ADR-087](docs/adr/ADR-087-mobo-chuyen-sang-botorch-python.md)):** bộ tối ưu MOBO chạy bằng
> Python `BoTorch` (`mobo/engine.py`, `mobo/bridge.py`, cầu nối `vsos-mobo/1`). Chạy một lần để cài `mobo/.venv` (Python ≥ 3.11):
> Windows `powershell -ExecutionPolicy Bypass -File .\scripts\setup-mobo.ps1`; macOS/Linux `bash scripts/setup-mobo.sh`. Thiếu `mobo/.venv` thì backend vẫn khởi động bình thường nhưng bước chạy tối ưu MOBO sẽ báo lỗi.

> **Bắt buộc sau khi pull (05/12/2026, [ADR-088](docs/adr/ADR-088-xosc17-giu-toc-do-theo-phuong-ngang.md)):** định danh CARLA đổi sang `.xosc` v17 / `-xosc17`
> (xe ego và xe phía trước giữ tốc độ theo phương ngang, hết lơ lửng sau khi xuất hiện). **Chạy lại baseline CARLA**; run `-xosc16` giữ số, không ghép,
> backend không chạy lại. Không cần migration.

> **Bắt buộc sau khi pull (04/12/2026, [ADR-084](docs/adr/ADR-084-go-thanh-vien-project-bo-giao-task-va-ngay-bat-dau.md)):** DB đã có: sao lưu rồi chạy
> [migration 039](database/mysql/migrations/039_2026-12-04_task_started_at.sql) (cột `workspace_tasks.started_at`, ngày bắt đầu tính từ lúc có người phụ trách); thiếu 039 thì
> backend lỗi khi đọc / giao task. DB dựng mới từ `01_schema.sql` đã có cột này. Thứ tự chạy theo số: 039 này, rồi 040 (khối 01/12 bên dưới).

> **Bắt buộc sau khi pull (01/12/2026, [ADR-080](docs/adr/ADR-080-an-model-xe-tach-khoi-ho-tro.md), [ADR-081](docs/adr/ADR-081-cap-tai-khoan-hang-loat-kich-hoat.md)):**
> DB đã có dữ liệu: sao lưu rồi chạy theo thứ tự [033](database/mysql/migrations/033_2026-12-01_an-model-xe-tach-khoi-ho-tro.sql) (`is_hidden`),
> [034](database/mysql/migrations/034_2026-12-01_ung-vien-toi-uu-chua-chon-ve-ban-thu.sql) (chỉ sửa dữ liệu: phiên bản AEB từ trial tối ưu chưa được chọn về DRAFT),
> [035](database/mysql/migrations/035_2026-12-01_account_requests.sql), [036](database/mysql/migrations/036_2026-12-01_account_request_delivery.sql) (yêu cầu cấp tài khoản),
> [037](database/mysql/migrations/037_2026-12-01_simulation_run_repetition_index.sql) (chỉ mục), [038](database/mysql/migrations/038_2026-12-01_task_report_attachments.sql) (tệp kèm báo cáo, lên 45 bảng) và [040](database/mysql/migrations/040_2026-12-01_ho-kich-ban-chay-kem-aeb-tat.sql) (`scenarios.run_aeb_off`: họ lưu thiết lập chạy kèm lượt AEB tắt). Thiếu 035 thì đăng nhập lỗi vì entity `User` đọc `personal_email`, `must_change_password`; thiếu 040 thì tạo / sửa họ lỗi.
> Cấp tài khoản cần SMTP thật (mật khẩu ban đầu chỉ gửi qua email); không đặt `app.account-provisioning.demo-password` ở production.

> **Bắt buộc sau khi pull (26/11/2026, [ADR-065](docs/adr/ADR-065-khoi-dataset-trong-result-json.md), [ADR-067](docs/adr/ADR-067-api-failure-analysis-v3-va-4-bang-fa-json.md)):**
> DB đã có dữ liệu: sao lưu rồi chạy [migration 019](database/mysql/migrations/019_2026-11-24_lan-lap-va-lan-thu-cua-run.sql) (cột `repetition`, `attempt`)
> và [020](database/mysql/migrations/020_2026-11-25_failure_analysis_json.sql) (4 bảng `fa_json_*`, lên 34 bảng) theo thứ tự; thiếu 019 thì backend lỗi khi tạo run.
> Tiếp đó [025](database/mysql/migrations/025_2026-11-26_pham-vi-tham-so-aeb-theo-mobo.sql): phạm vi 4 tham số AEB theo miền MOBO ([ADR-069](docs/adr/ADR-069-pham-vi-tham-so-aeb-theo-mien-mobo.md)).
> Môi trường CARLA chạy lại `setup-carla.ps1` (thêm `imageio-ffmpeg`, `pillow` cho video xem lại).

> **Bắt buộc sau khi pull (22/11/2026, [ADR-057](docs/adr/ADR-057-hanh-lang-aeb-theo-be-rong-xe.md), [ADR-058](docs/adr/ADR-058-thoi-diem-phanh-va-ban-dap-feed-forward.md), migration 016–017):**
> hành lang AEB theo bề rộng xe, phanh đúng mốc, bảng bàn đạp 3 xe ([ADR-059](docs/adr/ADR-059-ban-dap-theo-toc-do-3-xe.md)), ngưỡng đặt tốc độ theo bàn đạp ([ADR-060](docs/adr/ADR-060-nguong-dat-toc-do-theo-ban-dap.md)), bù pha tăng lực Patrol / Sprinter ([ADR-061](docs/adr/ADR-061-bu-pha-tang-luc-patrol-sprinter.md)), người đi bộ tăng tốc dần ([ADR-062](docs/adr/ADR-062-nguoi-di-bo-tang-toc-dan.md), 23/11), bù pha riêng Patrol / Sprinter ([ADR-063](docs/adr/ADR-063-bu-pha-tang-luc-rieng-theo-xe.md)) → bộ động học `vehicsim-kinematic-1.4`, CARLA `.xosc` v15 / `-xosc15`. DB đã có: chạy [migration 016](database/mysql/migrations/016_2026-11-22_hieu-chuan-phanh-3-xe.sql)
> [017](database/mysql/migrations/017_2026-11-22_gioi-han-phanh-theo-xe.sql) (phanh theo xe) và [018](database/mysql/migrations/018_2026-11-23_ttc-mac-dinh-1-5.sql) (TTC mặc định 1,5 s). **Chạy lại baseline** bằng định danh mới.

> **Bắt buộc sau khi pull (13/11/2026, [ADR-055](docs/adr/ADR-055-chot-chi-so-va-che-do-aeb-tat-13-11.md), [ADR-043](docs/adr/ADR-043-perception-tu-radar-chay-bong-truoc.md)):**
> định danh run đổi — bộ động học `vehicsim-kinematic-1.1`, CARLA `.xosc` v9 / `-xosc9`. (1) DB đã có: chạy
> [migration 015](database/mysql/migrations/015_2026-11-13_che-do-aeb-tat.sql) (cột `simulation_runs.aeb_mode`). (2) **Chạy lại baseline**
> (động học và CARLA) bằng định danh mới; run cũ giữ số, không ghép với run mới, run PENDING định danh cũ bị từ chối. (3) Đọc mục 1 dưới đây.

## Bắt buộc: đọc tài liệu trước khi làm (thành viên và AI agent)

Trước khi sửa code, chạy CARLA hoặc viết script, **mở và đọc hết** các tài liệu ứng với việc trong bảng dưới — không làm theo trí nhớ,
tóm tắt cũ hay số trong một tài liệu đơn lẻ. Ba luật đọc:

1. **Khối "Cập nhật <ngày>" mới hơn phần thân.** Exec plan/ADR có khối cập nhật (ví dụ "Cập nhật 14/11/2026" trong kế hoạch đo độ lệch CARLA)
   thì đọc khối đó trước; khi mâu thuẫn, làm theo khối cập nhật mới nhất, không theo bảng/định danh cũ ở phần thân.
2. **Định danh cũ là dấu hiệu tài liệu lỗi thời:** gặp `-xosc8` trở xuống, `vehicsim-kinematic-1.0`, `perception_shadow` (cho ca người đi bộ),
   `impact_speed_mps` hiểu là tốc độ ego → đối chiếu [ADR-055](docs/adr/ADR-055-chot-chi-so-va-che-do-aeb-tat-13-11.md) và code hiện tại trước khi dùng.
3. **Ghi lại đã đọc gì:** câu trả lời bàn giao / mô tả PR liệt kê tài liệu đã đọc và chỗ nào tài liệu khác code. Tài liệu sai thì sửa tài liệu
   (hoặc thêm khối cập nhật nếu là kế hoạch của người khác), không lặng lẽ làm khác.

| Việc | Phải đọc trước |
|---|---|
| Mọi việc CARLA (`.xosc`, worker, adapter, sensor) | Mục 5–7 file này, [carla-local.md](docs/vehicsim/carla-local.md), [ADR-043](docs/adr/ADR-043-perception-tu-radar-chay-bong-truoc.md), [ADR-055](docs/adr/ADR-055-chot-chi-so-va-che-do-aeb-tat-13-11.md) |
| Đo độ lệch CARLA so với bộ động học (người đi bộ) | [kế hoạch đo độ lệch](docs/exec-plans/active/2026-11-13-do-do-lech-carla-dong-hoc.md) (khối cập nhật 14/11 trước), [carla-ped-bench](docs/vehicsim/carla-ped-bench/README.md) |
| Chạy baseline, dung sai chạy lặp | [exec plan thành viên 2](docs/exec-plans/active/2026-10-22-chay-baseline-thanh-vien-2.md) mục 1c, 3b |
| Thời tiết, ma sát, `decel_available` | [exec plan 11/11](docs/exec-plans/active/2026-11-11-cong-thuc-cp-crossing-carla.md), [ADR-051](docs/adr/ADR-051-hieu-chuan-phanh-carla-xosc5.md) |
| Chỉ số, phân tích lỗi, dataset | [hợp đồng chỉ số](docs/vehicsim/analysis-metrics-contract.md), [ADR-055](docs/adr/ADR-055-chot-chi-so-va-che-do-aeb-tat-13-11.md) |
| Tối ưu AEB, regression, phê duyệt | [ADR-040](docs/adr/ADR-040-rut-scope-4-tham-so-aeb-7-category.md), [ADR-044](docs/adr/ADR-044-nguong-phanh-oan-regression-5-diem.md), [ADR-055](docs/adr/ADR-055-chot-chi-so-va-che-do-aeb-tat-13-11.md), [kế hoạch 20/10](docs/vehicsim/ke-hoach-sua-theo-pdf-va-quyet-dinh-2026-10-20.md) |
| Schema, migration | [database-schema.md](docs/vehicsim/database-schema.md), [01_schema.sql](database/mysql/01_schema.sql), mục 3 file này |
| Việc khác | [ADR index](docs/adr/README.md) và [exec plan đang làm](docs/exec-plans/active/) cùng chủ đề; [nợ kỹ thuật](docs/exec-plans/tech-debt-tracker.md) |

## 1. Hiểu đúng trạng thái bàn giao

- **Đang làm (13/11/2026, phần 2 "Chạy baseline" + hợp đồng chỉ số):** đã chốt và triển khai —
  AEB của ca người đi bộ trên CARLA dùng **radar** (bộ bám nhiều mục tiêu, ADR-043; xe phía trước vẫn ground truth);
  `impact_speed_mps` = **vận tốc va chạm tương đối** (tốc độ ego ở `ego_impact_speed_mps`); `rms_jerk_mps3` trên CARLA lọc **Euro NCAP**
  12-pole phaseless 10 Hz từ **T_AEB** (bộ động học 20 Hz không lọc được, giữ số chưa lọc); baseline đo **cả AEB tắt** (`aeb_mode = OFF`,
  không bao giờ làm baseline regression/tối ưu); **một ngưỡng phanh oan 5 điểm %** cho regression và tối ưu.
  Mỗi run CARLA có `sensors/ground_truth.csv` (vector vị trí/vận tốc/gia tốc ego + mục tiêu). Còn mở: dung sai chạy lặp `-xosc9`
  ([exec plan thành viên 2](docs/exec-plans/active/2026-10-22-chay-baseline-thanh-vien-2.md) mục 3b), baseline nhóm chạy lại.

- Backend hiện tại là Spring Boot Java 21; frontend Next.js; AEB/mô phỏng/chấm điểm ở lõi Java `com.vsos.core` (ADR-042);
  Python `worker/` chỉ còn adapter CARLA (ScenarioRunner, sensor, áp bàn đạp).
  MySQL là database nghiệp vụ duy nhất; Redis phục vụ OTP và giới hạn tần suất. Không khởi động FastAPI/Celery cũ.
- Đã có: mô tả → sinh biến thể → baseline → phân tích lỗi → candidate chỉnh tay → regression → Reviewer quyết định.
- Đã có: xuất `.xosc` và chạy ScenarioRunner/CARLA 0.9.16 từ web, ghi kết quả và ảnh/cảm biến theo từng run.
- Mục tiêu bàn giao 5 màn: thiết kế → chạy baseline → phân tích → **tối ưu AEB** → kiểm thử/phê duyệt.
  Đã có `OptimizationService` / `PythonMoboClient` (`mobo/engine.py`, BoTorch), vòng trial và Pareto; campaign nhận dataset FA v2 + checksum hoặc handoff V3 đủ điều kiện, giữ partition tối ưu/xác minh. V3 thiếu context hợp lệ chỉ dùng chẩn đoán. DB cũ cần migration 023 cho validation nhiều seed. Sensitivity/Robustness còn thiếu.
- Phạm vi, điểm nối và nghiệm thu của từng phần nằm trong
  [phân chia 5 thành viên](docs/vehicsim/phan-chia-cong-viec-5-thanh-vien.md).
  Tên người, deadline và tiến độ theo GitHub Issues/Project; không ghi tiến độ cá nhân vào file này.
- [Kế hoạch sửa theo PDF ngày 20/10](docs/vehicsim/ke-hoach-sua-theo-pdf-va-quyet-dinh-2026-10-20.md) chốt 5 quyết định
  (D1–D5: trial MOBO chấm bằng CARLA, gia tốc có hướng, 100 Hz + lọc 10 Hz, Engineer chọn/Reviewer duyệt, giữ ca an toàn).
  Chỗ nào khác bản phân chia thì theo kế hoạch này; đây là việc cần làm, không phải tính năng đã có.
- Ngưỡng phanh oan đã thống nhất (13/11/2026, [ADR-044](docs/adr/ADR-044-nguong-phanh-oan-regression-5-diem.md) Accepted): một hằng
  `RegressionCriteria.DEFAULT_FALSE_ACTIVATION_MAX_PTS` = 5 điểm %, cùng phép so cho regression và ràng buộc tối ưu. Regression còn bắt buộc
  không va chạm mới, nên candidate thuộc Pareto vẫn cần kiểm thử xác minh. Test regression đã tạo giữ ngưỡng đã lưu (có test cũ 0,5 điểm %).
  Không tự đổi ngưỡng khi nhận bàn giao.

## 2. Dựng máy Windows lần đầu

Cài Git, Docker Desktop, **JDK 21**, **Node.js 22** (khớp CI), Python ≥ 3.10 cho adapter CARLA và `pytest` của worker.
CARLA trên Windows cần thêm **Python 3.12** và CARLA server 0.9.16; venv riêng ở phần 5.
Maven dùng wrapper trong repo, không bắt buộc cài Maven toàn cục.

Chạy từ thư mục gốc repo; nếu máy mới chưa có `.env`, tạo từ mẫu:

```powershell
Copy-Item .env.example .env
powershell -ExecutionPolicy Bypass -File .\scripts\setup-mobo.ps1
Push-Location frontend
npm ci
Pop-Location
```

- Mỗi thành viên tự điền `.env`; không lấy hoặc commit khóa/token/tài khoản của người khác.
  Khi chưa dùng LLM/SMTP, bỏ giá trị mẫu ở các khóa đó và để trống. Không có khóa LLM thì bước mô tả dùng bộ luật dự phòng.
- Chạy backend trực tiếp dùng MySQL/Redis tại `localhost`; backend trong Docker dùng hostname service `mysql`/`redis`.
  Khi đổi `MYSQL_USER`/`MYSQL_PASSWORD`, cập nhật cả `SPRING_DATASOURCE_USERNAME`/`SPRING_DATASOURCE_PASSWORD` tương ứng.
- Frontend mặc định gọi `http://localhost:8001` (`frontend/src/services/api.ts`). Chỉ khi backend ở địa chỉ khác mới
  cần tạo `frontend/.env.local` (repo chưa có file mẫu frontend riêng), ví dụ:

```dotenv
NEXT_PUBLIC_API_URL=http://localhost:8001
```

`.env` và `frontend/.env.local` là cấu hình cá nhân, không vào git. `JWT_SECRET` bắt buộc khi `APP_ENV=production`.
Chỉ bước sinh từ mô tả gọi LLM thật qua `LlmService`; không thêm test gọi provider thật.

## 3. Database, tài khoản và lần chạy đầu

```powershell
.\scripts\dev-up.cmd
```

Script bật Docker/MySQL/Redis, backend `:8001`, frontend `:3000`. Lần đầu volume MySQL rỗng mới chạy
[01_schema.sql](database/mysql/01_schema.sql). Script không tự chạy migration cho database đã có.
Muốn nâng DB cũ: sao lưu, xác định phiên bản hiện tại, đọc điều kiện đầu mỗi file trong
[migrations](database/mysql/migrations/) rồi chỉ chạy các migration còn thiếu theo thứ tự.
DB mới dựng từ schema hiện tại không cần chạy lại toàn bộ lịch sử. Không dùng `docker compose down -v` để sửa schema.

Khi backend đang chạy, tạo tài khoản dev và dữ liệu mặc định:

```powershell
java -cp target/classes scripts/CreateAdmin.java --email admin@example.com --seed
java -cp target/classes scripts/CreateAdmin.java --email engineer@example.com --role ENGINEER
java -cp target/classes scripts/CreateAdmin.java --email reviewer@example.com --role REVIEWER
```

Chương trình (chạy bằng source-file mode của JDK 21, cần `target/classes` từ `mvnw compile`) hỏi mật khẩu, đăng ký qua API rồi đổi role bằng SQL qua service Docker `mysql` của repo.
`--seed` cần ADMIN và gọi bootstrap idempotent. Dùng email riêng của nhóm khi thực hiện trên máy thật.
Nếu đã đăng nhập trước khi đổi role, đăng xuất/đăng nhập lại để nhận token mới.

- Tự đăng ký nhận EXPERIENCER. ADMIN/ENGINEER/EXPERIENCER được thao tác tạo/chạy theo hạn mức.
- EXPERIENCER làm việc trong project cá nhân: đăng nhập xong vào "Project của tôi" (`/projects`, không giới hạn số project,
  có tìm kiếm và phân trang), chọn một project mới vào làm việc; frontend gửi project đang mở qua header `X-VehicSim-Project`. Kỹ sư chọn project trong workspace mình thuộc về
  ([ADR-064](docs/adr/ADR-064-ky-su-tao-project-cua-workspace.md)); ADMIN vẫn dùng project nhóm do bootstrap tạo
  ([exec plan](docs/exec-plans/active/2026-10-31-experiencer-project-ca-nhan.md)). Được nâng thành Kỹ sư / Người duyệt vẫn làm tiếp project cá nhân của mình như EXPERIENCER ([ADR-076](docs/adr/ADR-076-chu-project-ca-nhan-van-lam-nhu-experiencer.md)).
- MANAGER quản lý workspace và project của workspace được giao ([ADR-079](docs/adr/ADR-079-manager-quan-ly-project-workspace.md)), xem danh mục phương tiện chung; không truy cập kỹ thuật khác ([ADR-072](docs/adr/ADR-072-manager-xem-danh-muc-phuong-tien.md)). REVIEWER đọc và là role duy nhất được Accept/Reject; ADMIN cũng không thay quyền Reviewer.
  Ngoại lệ: trong project cá nhân, chủ project tự chọn ứng viên đạt kiểm chứng làm baseline (ADR-046, Proposed).
- API nghiệp vụ dùng tiền tố `/api/v1/vehicsim` và Bearer token. ADMIN có thể seed bằng `POST /api/v1/vehicsim/bootstrap`.
- Development mặc định đăng ký trực tiếp; OTP không có SMTP được ghi log ngoài production.
  Không dùng các thiết lập dev này cho môi trường công khai.

Kiểm tra backend tại `http://localhost:8001/health`, Swagger tại `http://localhost:8001/swagger-ui.html`,
web tại `http://localhost:3000`. Swagger chỉ có ngoài production.

## 4. Chọn chế độ chạy và kiểm tra lỗi khởi động

`scripts/dev-up.ps1` bỏ qua dịch vụ nếu cổng đã có tiến trình nghe. Chạy lại script không cập nhật môi trường backend cũ.
Sau khi sửa `.env` hoặc đổi Python/profile, khởi động lại đúng backend của repo; không dừng tiến trình lạ đang giữ cổng.

- Bộ động học: dùng terminal mới, đặt `VEHICSIM_SIMULATOR=kinematic` trong `.env`, rồi bật app.
  Bộ động học chạy ngay trong tiến trình Java, không cần Python.
- Backend riêng: `.\mvnw.cmd spring-boot:run`; Docker riêng: `docker compose up -d mysql redis`.
- CARLA `.xosc`: dùng phần 5 để script đặt đúng môi trường và khởi động lại backend.
- `Unresolved compilation problem`/`ClassFormatError`: IDE có thể đã ghi `.class` lỗi vào `target/`;
  dừng backend, chạy `.\mvnw.cmd clean` rồi build/chạy lại.
- Không kết nối được DB: kiểm tra `docker compose ps`, cổng `3306`, thông tin datasource và trạng thái migration.
- `/analysis/carla` báo chưa cấu hình: backend đang chạy thiếu `VEHICSIM_CARLA_COMMAND` hoặc chưa nhận profile mới.
  Chạy `dev-carla.ps1 -RestartBackend`; nút kiểm tra kết nối không tự sửa môi trường tiến trình Java.

## 5. CARLA 0.9.16 và OpenSCENARIO trên Windows

Chuẩn bị server CARLA 0.9.16 ở `C:\Carla_package`; script không tải server CARLA.
Chạy setup một lần, rồi dùng lệnh dev mỗi khi cần bật lại dự án với CARLA:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\setup-carla.ps1
powershell -ExecutionPolicy Bypass -File .\scripts\dev-carla.ps1 -RestartBackend
```

Setup dùng `py -3.12`, tạo `worker/.venv-carla/`, cài
[requirements CARLA](worker/requirements-carla-0.9.16.txt), clone ScenarioRunner tag `v0.9.16`
vào `$HOME\scenario_runner` nếu thư mục chưa có. Nếu dùng checkout có sẵn, tự kiểm đúng tag trước khi chạy.

Vị trí tùy chỉnh:

```powershell
.\scripts\setup-carla.ps1 -ScenarioRunnerRoot 'D:\Tools\scenario_runner'
.\scripts\dev-carla.ps1 -CarlaRoot 'D:\Tools\CARLA_0.9.16' -ScenarioRunnerRoot 'D:\Tools\scenario_runner' -RestartBackend
```

Script dev đặt `CARLA_ROOT`, `SR_ROOT`, Python venv, `VEHICSIM_SIMULATOR=carla-xosc`,
`VEHICSIM_CARLA_VERSION=0.9.16`, lệnh `run_xosc.py --camera` và timeout backend 300 giây cho tiến trình con.
Script không ghi lại `.env`; backend cũ trên `:8001` chỉ được dừng khi thuộc repo này và có `-RestartBackend`.
Nếu cổng `2000` chưa mở, server được bật vào Town04; app chạy nền. Đợi server nạp map rồi kiểm kết nối trên web.
`-Offscreen` bật server không cửa sổ (`-RenderOffScreen`) và bỏ camera bám xe (`--no-follow`) để GPU chỉ render camera ghi video; mất màn hình theo dõi.

Vào **Phân tích → Dữ liệu CARLA**, chọn một họ nhỏ, kiểm tra kết nối rồi chạy.
Một server chạy từng run lần lượt; không bật runner tay song song hoặc đổi map khi web đang chạy.
Lệnh kiểm tra/chạy ngoài web (dùng `--sr-root` nếu đường dẫn khác mặc định):

```powershell
worker\.venv-carla\Scripts\python.exe worker\run_xosc.py --status
worker\.venv-carla\Scripts\python.exe worker\run_xosc.py vehicsim-run-42.xosc --out data\manual-run --camera
```

`--status` phải báo client/server tương thích và có ScenarioRunner; server đang nghe cổng chưa đủ để kết luận sẵn sàng.
Chi tiết thao tác và API ở [CARLA local](docs/vehicsim/carla-local.md).

## 6. Hợp đồng artifact và cách hiểu kết quả

- Đường web hiện tại: bộ xuất Java (`XoscExport`) → `.xosc` → `run_xosc.py` → ScenarioRunner → `vehicsim_aeb_control.py`
  (chỉ đọc trạng thái CARLA, áp bàn đạp) → cầu nối `vsos-bridge/1` → cùng `AebStack` và luật chấm của lõi Java.
  Mỗi run chụp lõi thành `core/vsos-core.jar` riêng, nên `mvnw clean` giữa run không làm hỏng run đó.
- Artifact hiện tại là `vehicsim.xosc/v17`, profile `carla-0.9.16-xosc17` (v17 = v16 + adapter giữ tốc độ xe theo phương ngang để xe tiếp đất,
  [ADR-088](docs/adr/ADR-088-xosc17-giu-toc-do-theo-phuong-ngang.md); v16 = v15 + xác nhận va chạm người đi bộ bằng cảm biến CARLA,
  [ADR-066](docs/adr/ADR-066-xac-nhan-va-cham-nguoi-di-bo-carla.md); lịch sử: bước 0,01 s; v4 = v3 + người "dừng ở lề" đứng lại, TD-47;
  v5 = v4 + mô-men phanh đã hiệu chuẩn `vs_physics_wheel_max_brake_torque`, ADR-051; từ 11/11 thêm thời tiết theo preset CARLA và
  `decel_available` theo phanh 100% đo được, [exec plan 11/11](docs/exec-plans/active/2026-11-11-cong-thuc-cp-crossing-carla.md); v6 = v5 + lệnh giảm tốc ra bàn đạp kẹp ở μ·g, ADR-052; v7 = v6 + dưới 6 m/s adapter đặt tốc độ thay cú dừng gấp, ADR-053; v8 = v7 + bảng bàn đạp e-tron theo tốc độ, người đi bộ khởi hành sớm v × 0,34 s, trượt dừng lề 0,056 s, ADR-054; v9 = v8 + AEB của ca người đi bộ nhận perception từ radar, [ADR-043](docs/adr/ADR-043-perception-tu-radar-chay-bong-truoc.md) và ADR-055; v10 = v9 + bù pha tăng lực phanh e-tron, [ADR-056](docs/adr/ADR-056-xosc10-bu-pha-tang-luc-phanh.md); v11 = v10 + hành lang AEB theo bề rộng xe, [ADR-057](docs/adr/ADR-057-hanh-lang-aeb-theo-be-rong-xe.md); v12 = v11 + phanh đúng mốc, bàn đạp thuần feed-forward khi có bảng, [ADR-058](docs/adr/ADR-058-thoi-diem-phanh-va-ban-dap-feed-forward.md); v13 = v12 + bảng bàn đạp Model 3 / Patrol / Sprinter, [ADR-059](docs/adr/ADR-059-ban-dap-theo-toc-do-3-xe.md), ngưỡng đặt tốc độ theo bàn đạp và khôi phục khâu bù, [ADR-060](docs/adr/ADR-060-nguong-dat-toc-do-theo-ban-dap.md); v14 = v13 + bù pha tăng lực Patrol / Sprinter, [ADR-061](docs/adr/ADR-061-bu-pha-tang-luc-patrol-sprinter.md); v15 = v14 bỏ khởi hành sớm của người đi bộ, đi cùng bộ động học 1.4 (người tăng tốc dần), [ADR-062](docs/adr/ADR-062-nguoi-di-bo-tang-toc-dan.md), và bù pha tăng lực riêng Patrol 0,11 s / Sprinter 0,17 s, [ADR-063](docs/adr/ADR-063-bu-pha-tang-luc-rieng-theo-xe.md)). File v1 phải xuất lại từ web; không ghép baseline
  `-xosc1`, `-xosc2` (20 Hz), `-xosc3` (người dừng ở lề đi vào làn), `-xosc4` (phanh CARLA chưa hiệu chuẩn), `-xosc5` (chưa kẹp μ·g), `-xosc6` (còn cú dừng gấp), `-xosc7` (bàn đạp tuyến tính), `-xosc8` (AEB dùng ground truth),
  runner trực tiếp `carla-0.9.16` và `-xosc15` (`-xosc9`: chưa bù pha tăng lực; `-xosc10`: hành lang AEB 1,93 m; `-xosc11`: phanh trễ một bước, còn khâu bù; `-xosc12`: 3 xe bàn đạp tuyến tính; `-xosc13`: Patrol / Sprinter chưa bù pha tăng lực; `-xosc14`: người khởi hành sớm bù bộ động học ≤ 1.3, Patrol / Sprinter bù 0,055 s). Backend không chạy lại run `-xosc1`…`-xosc14`; `run_xosc.py` vẫn chạy file v2…v14 ngoài web.
- `.xosc` là đầu vào mô phỏng. JSON vẫn là hợp đồng nội bộ/result; không đổi đuôi JSON thành XML hoặc bỏ metadata seed/source.
  Runner CARLA trực tiếp nhận bundle JSON (`run_variant.py`) đã gỡ ở ADR-042; `run_xosc.py` từ chối `.json`. Chạy lại bundle bằng
  bộ động học: `java -cp target/classes com.vsos.core.bridge.BridgeMain kinematic <file>` (cần `mvnw compile`).
- File tải xuống `scenario.xosc` được giữ nguyên; wrapper tạo `scenario.runtime.xosc` để gắn đường dẫn controller local.
  Một run còn có `result.json`, `scenario_runner.log`, `follow_hero.log`, `lifecycle.json` (mốc thời gian từng bước `timing_s`) và thư mục sensor.
  Từ 05/12/2026 `video.mp4` do backend ghép sau khi trả khóa CARLA (`CarlaVideoService`, log `video.log`); web báo "đang ghép" trong lúc chờ.
  Lượt va chạm có camera quay thêm 2 s cho video (`sensors/frames_tail.csv`); lượt tối ưu MOBO không ghi camera (hồi quy ghi camera trở lại từ 12/12 để Reviewer xem video, ADR-085 mục 3). Mọi lượt va chạm cắt CSV đo ở khung chốt + 3
  (`evaluation_end.json`) nên có camera hay không đều cùng đầu ra; F12/F13/F14 chỉ dùng khung trước tiếp xúc
  ([ADR-085](docs/adr/ADR-085-video-carla-doan-duoi-va-camera-theo-muc-dich.md)).
- Xem CSV/ảnh trong `sensors/frames.csv`, `ground_truth.csv`, `collisions.json`, `summary.json`, `camera/*.png`
  (recorder có thể đặt trong thư mục con theo lượt). Không ghi camera thì không có RGB/video để hiển thị.
- Mô phỏng hoàn tất và AEB không đạt là hai trạng thái khác nhau. Worker có thể thoát 0 dù phát hiện va chạm.
  Trong tiêu chí ScenarioRunner, `CollisionTest = FAILURE` báo có va chạm, không tự có nghĩa tiến trình bị crash.
  `GLOBAL RESULT` tổng hợp nhiều tiêu chí; đọc `result.json`, log và tiêu chí va chạm thay vì suy diễn từ một nhãn.
- Nộp kết quả từ máy khác phải dùng `.xosc` tải từ đúng run CARLA PENDING/FAILED có seed/source hợp lệ;
  regression chứa run đó hoặc dùng nó làm baseline cũng phải chưa chốt.
  File xuất thử từ IR chưa có run trong DB không thay thế được hợp đồng này.

## 7. Những bẫy CARLA phải giữ khi sửa code

1. **Quỹ đạo người đi bộ:** ScenarioRunner 0.9.16 áp Orientation trước `LanePosition.offset`.
   Thêm `h=π/2` xoay offset ngang thành dịch chuyển dọc. CP_CROSSING dùng hai điểm cùng `s`, khác offset,
   không đặt Orientation; controller tự quay theo waypoint. Sửa từ xosc2, kiểm CARLA thật ngày 19/10/2026; xosc3/xosc4 giữ nguyên hình học băng ngang.
2. **Phạm vi map:** bộ xuất hiện dùng Town04 road 40/lane -4 và lấy cao độ theo map.
   Không thay bằng WorldPosition phẳng hay đổi road/map mà chưa kiểm hình học, cao độ và dải tham số.
3. **Dừng ở lề (sửa ở xosc4):** PedestrianControl bỏ waypoint khi còn cách < 1,0 m rồi đi tiếp theo hướng cũ. Bộ xuất đặt
   waypoint cuối quá lề đúng 1,0 m trừ v × 0,056 s (quãng trượt đo được; v4–v7 là 0,07 s, ADR-054), và event `StopAtCurb` đặt tốc độ 0 khi action `CrossRoad`
   kết thúc (`StoryboardElementStateCondition`). Đừng thay bằng `delay` của Condition (ScenarioRunner tính delay từ lúc bắt đầu kiểm,
   không phải từ lúc điều kiện đúng) hay `ReachPositionCondition` (khoảng cách 3D, lệch độ cao tâm người đi bộ ~0,9 m).
4. **Phanh CARLA (TD-17):** đã hiệu chuẩn mô-men (ADR-051), kẹp μ·g (ADR-052), thay cú dừng gấp dưới 6 m/s (ADR-053) và bảng bàn đạp e-tron (ADR-054); perception của ca người đi bộ từ radar từ v9 (ADR-043, ADR-055),
   xe phía trước vẫn từ ground truth (TD-01). Số CARLA dùng quan sát/đối chiếu, không sửa số để khớp và chưa đưa vào báo cáo như chứng nhận an toàn.
5. **Sensor khởi tạo/va chạm:** 0,5 giây đầu có xung do đặt lại vị trí/tốc độ; sau va chạm IMU đo xung lực đâm.
   CSV vẫn giữ các khung khởi tạo/sau va chạm nhưng đã lọc số phi lý; jerk IMU được làm mượt 0,1 giây.
   Summary và `TelemetryMetricsService` loại các đoạn đó khi tính chỉ số phanh; không lấy đỉnh thô làm chỉ số phanh.
6. **Vòng tick:** ScenarioRunner giữ quyền tick; recorder dùng `wait_for_tick()`;
   spectator chỉ đọc trạng thái/cập nhật camera, không gọi `tick()`.
   `run_xosc.py` tự chạy camera bám xe và dùng Traffic Manager `8005`; đừng tạo thêm tiến trình giành quyền tick.
7. **Hủy và phục hồi (TD-37):** đã có API hủy run/họ/regression/campaign; hủy vật lý và phục hồi vẫn cần kiểm CARLA thật. Campaign đã kết thúc giữ nguyên trạng thái khi nhận yêu cầu hủy muộn.
   Khi khởi động, backend nhặt PENDING và RUNNING quá hai lần timeout mô phỏng; đóng cửa sổ không đồng nghĩa hủy batch.
   `VEHICSIM_RECOVER_ON_STARTUP=false` chỉ chặn nhặt lại lúc khởi động, không hủy hàng đợi đang chạy.
   Không chỉ UPDATE trạng thái khi worker còn sống vì nó có thể ghi đè. Việc khôi phục thủ công cần dừng dispatch,
   dừng đúng cây worker, dọn actor/chế độ đồng bộ rồi cập nhật nhất quán; ghi bằng chứng vào exec plan.
8. **Không giết cứng runner để thử lại:** dọn dẹp nằm trong `finally`; giết giữa chừng có thể để server đứng hình
   ở synchronous mode. Đọc log và kiểm tiến trình trước; tránh chạy chồng hoặc vô tình khởi động lại cả batch.

Quan sát Linux lịch sử: máy có cả Intel iGPU/NVIDIA từng cần `__NV_PRIME_RENDER_OFFLOAD=1`
và `__VK_LAYER_NV_optimus=NVIDIA_only`; `-quality-level=Low` từng gây sập Town04 trên một cấu hình Linux,
trong khi script Windows hiện dùng được. Đây là dữ liệu chẩn đoán theo máy, không phải yêu cầu phần cứng chung.
Bản vá [AssignRouteAction](worker/patches/scenario_runner-0.9.16-assign-route.patch) thuộc quan sát ScenarioRunner cũ;
chỉ xem xét khi tái hiện đúng lỗi, không tự áp lên checkout đang chạy ổn.

## 8. Checklist khi bàn giao một phần code

- Đọc phạm vi thành viên, chốt ID/dữ liệu bàn giao với màn trước và sau; không đổi hợp đồng chung âm thầm.
- Dùng dữ liệu thật để chạy một tình huống xuyên màn; ghi rõ chức năng đã có, chưa có và nợ liên quan.
- Chạy gate phù hợp trong AGENTS; Java/worker test thường không cần DB, CARLA hoặc khóa LLM.
  Sửa UI phải xem UI thật. Sửa CARLA cần thêm lần chạy CARLA thật ngoài unit test.
- PR ghi thay đổi, cách dựng/chạy, kiểm chứng và giới hạn. Không đưa `.env`, token, DB dump, venv hoặc artifact `data/` vào git.
- Xem [nợ kỹ thuật](docs/exec-plans/tech-debt-tracker.md),
  [định nghĩa tham số/chỉ số](docs/vehicsim/aeb-parameter-ranges.md) và
  [kiến trúc](docs/vehicsim/architecture.md) trước khi mở rộng phạm vi.
