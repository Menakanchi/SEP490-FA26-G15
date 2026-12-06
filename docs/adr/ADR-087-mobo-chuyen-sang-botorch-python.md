# ADR-087 — Chuyển bộ tối ưu MOBO từ Java tự viết sang Python BoTorch

**Trạng thái:** Proposed 06/12/2026 — đang giữ trên nhánh `feat/mobo-botorch-python` chờ nhóm xem xét trước khi gộp vào `main`.
**Liên quan:** [ADR-040](ADR-040-rut-scope-4-tham-so-aeb-7-category.md) (4 tham số AEB, 3 mục tiêu MOBO),
[ADR-042](ADR-042-loi-aeb-mo-phong-cham-diem-chuyen-sang-java.md) (lõi AEB / mô phỏng / chấm điểm ở Java; bổ sung phạm vi MOBO),
[ADR-069](ADR-069-pham-vi-tham-so-aeb-theo-mien-mobo.md) (miền tham số AEB).

## Bối cảnh

- Trước thay đổi này, thuật toán tối ưu đa mục tiêu (MOBO) nằm trong gói `com.vsos.core.mobo` dưới dạng code Java tự viết
  (`GaussianProcess.java`, `Hypervolume.java`, `MoboEngine.java`): sử dụng Gaussian Process kernel RBF siêu tham số cố định
  và lấy mẫu ngẫu nhiên để ước lượng EHVI thay vì thư viện tối ưu Bayes tiêu chuẩn.
- Nhóm cần sử dụng 100% thư viện chuẩn **BoTorch / GPyTorch / PyTorch** (tự học siêu tham số GP bằng Marginal Log Likelihood
  và tối ưu qEHVI bằng gradient `optimize_acqf`), nhưng vẫn phải giữ nguyên toàn bộ lõi AEB, bộ mô phỏng động học, luật chấm
  (`com.vsos.core`, ADR-042) và tách biệt hoàn toàn với adapter CARLA trong `worker/`.

## Các lựa chọn đã cân nhắc

1. **Giữ code MOBO tự viết bằng Java:** không cần Python trong backend, nhưng khó mở rộng, thiếu tối ưu siêu tham số GP bằng MLL và tối ưu qEHVI bằng gradient.
2. **Dựng dịch vụ HTTP riêng (FastAPI/Uvicorn) cho BoTorch:** thêm một tiến trình/cổng và cấu hình mạng riêng khi chạy local lẫn deploy.
3. **Cầu nối tiến trình nền stdio (`vsos-mobo/1`) do Java tự quản lý:** Java (`PythonMoboClient`) tự khởi chạy và giữ sống một tiến trình `mobo/bridge.py` (chỉ `import torch/botorch` một lần), trao đổi JSON theo từng dòng stdin/stdout, tự khởi động lại một lần nếu crash và tự đóng khi backend tắt.

## Quyết định

Chọn **phương án 3** và gỡ toàn bộ code thuật toán MOBO tự viết ở Java:

1. **Thư mục riêng `mobo/` cho 100% BoTorch:**
   - `mobo/engine.py` sử dụng hoàn toàn API BoTorch/GPyTorch: `normalize`/`unnormalize`, `draw_sobol_samples` (pha `INITIAL_DESIGN`),
     `SingleTaskGP` + `ScaleKernel(RBFKernel)` + `ModelListGP` + `SumMarginalLogLikelihood` + `fit_gpytorch_mll`,
     `is_non_dominated`, `FastNondominatedPartitioning`, `SobolQMCNormalSampler`, `qExpectedHypervolumeImprovement`, `optimize_acqf` (pha `ACQUISITION`).
   - Ba mục tiêu VehicSim (`rms_jerk`, `impact_speed`, `stopping_distance`) đều là bài toán **MINIMIZE**, được chuẩn hoá về `[0, 1]^3`
     và đổi dấu thành `[-1, 0]^3` (điểm tham chiếu `REF_POINT = (-1.1, -1.1, -1.1)`) để khớp quy ước **MAXIMIZE** của BoTorch.
   - Đặt ở `mobo/` tách khỏi `worker/` để giữ nguyên bất biến: `worker/` chỉ chứa adapter CARLA, không chứa logic AEB (`ArchitectureRulesTest#pythonWorkerHoldsNoAebLogic`).
2. **Cầu nối persistent stdio `vsos-mobo/1` trong backend Java:**
   - `PythonMoboClient` + `MoboProperties` (`vehicsim.mobo.*`: `VEHICSIM_MOBO_PYTHON`, `VEHICSIM_MOBO_SCRIPT`, `VEHICSIM_MOBO_TIMEOUT_S`).
   - Tự dò `mobo/.venv/bin/python` (macOS/Linux/Docker) hoặc `mobo/.venv/Scripts/python.exe` (Windows) khi chưa cấu hình `VEHICSIM_MOBO_PYTHON`.
   - `OptimizationService` gọi trực tiếp `PythonMoboClient`, không giữ fallback Java cũ.
3. **Dọn sạch code MOBO tự viết ở Java:**
   - Gỡ `GaussianProcess.java`, `Hypervolume.java`, `MoboEngine.java`, `MoboEngineTest.java` và fixture đối chiếu số cũ `parity/mobo_cases.json`.
   - Giữ lại 3 bản ghi hợp đồng dữ liệu ở `com.vsos.core.mobo`: `ParameterBounds`, `MoboTrial`, `MoboProposal`.
   - Lõi AEB, mô phỏng động học và luật chấm của ADR-042 giữ nguyên 100% ở Java.
4. **Đóng gói môi trường cài đặt & CI:**
   - `Dockerfile` cài Python 3 + PyTorch bản CPU (`https://download.pytorch.org/whl/cpu`) + `mobo/requirements.txt` vào `/app/mobo/.venv` và đặt sẵn `VEHICSIM_MOBO_PYTHON`/`VEHICSIM_MOBO_SCRIPT`.
   - Máy dev cài một lần bằng `scripts/setup-mobo.ps1` (Windows) hoặc `bash scripts/setup-mobo.sh` (macOS/Linux); `scripts/dev-up.ps1` cảnh báo khi thiếu `mobo/.venv`.
   - `.github/workflows/ci.yml` thêm cổng `mobo` (`ruff check mobo` + `pytest mobo/tests`).

## Hệ quả

- **Tích cực:** Thuật toán MOBO sử dụng hoàn toàn thư viện BoTorch chuẩn công nghiệp; giao diện web, API, schema DB, seed/reproducibility và hợp đồng Failure Analysis v2/v3 không đổi.
- **Chi phí môi trường:** Thành viên cần chạy script `setup-mobo` một lần sau khi pull; image Docker backend tăng dung lượng và mức dùng RAM so với image chỉ có JRE.
- **Số đo chưa có (cần đo trước khi deploy production):** dung lượng thực tế của image Docker mới và mức RAM đỉnh trên VPS khi chạy campaign BoTorch — **ai đo:** người phụ trách deploy khi build `Dockerfile` trên máy chủ đích.
- **Kiểm thử:** Bộ test đối chiếu số cũ (`mobo_cases.json`) không còn áp dụng vì BoTorch tự học siêu tham số GP và tối ưu bằng gradient; thay bằng kiểm thử hành vi trên BoTorch (`mobo/tests/test_mobo_botorch.py`) và kiểm thử tích hợp Java ↔ BoTorch (`PythonMoboClientTest`).

## Kiểm chứng

- Python: `mobo/.venv/bin/ruff check mobo` (0 lỗi) và `mobo/.venv/bin/python -m pytest mobo/tests -v` (4/4 pass: `INITIAL_DESIGN` trong biên & tái lập theo seed, Pareto & loại trừ ca vi phạm ràng buộc, vòng lặp 7 trial có mục tiêu hằng `impact_speed = 0.0`, cầu nối stdio `ping` + `propose`).
- Java: `./mvnw -B -Dtest=OptimizationEvidenceTest,PythonMoboClientTest,OptimizationServiceTest,M1DConsumerCharacterizationTest,ArchitectureRulesTest,RepoDocsTest test` (83/83 pass, gồm test live 5 trial Java ↔ `mobo/bridge.py`).
- Chưa đo build Docker thật trên môi trường Linux/VPS; cần xác nhận trước khi gộp vào `main`.
