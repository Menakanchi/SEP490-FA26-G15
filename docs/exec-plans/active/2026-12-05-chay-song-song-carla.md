# Chạy nhiều lượt CARLA song song và giảm thời gian mỗi lượt (05/12/2026)

Người dùng chờ lâu khi chạy baseline, tối ưu MOBO và kiểm thử hồi quy trên CARLA: mọi lượt CARLA của cả backend chạy lần lượt trên
một server. Kế hoạch này làm theo 3 giai đoạn: **đo** → **giảm thời gian mỗi lượt trên 1 server** → **nhiều server CARLA**. Không đổi logic
AEB, luật chấm hay vật lý; giữ bất biến 4 (tái lập, cùng simulator), 8 (logic chỉ ở lõi Java) và 9 (không ghép động học với CARLA) trong
[AGENTS.md](../../../AGENTS.md).

## Đã đọc và chỗ tài liệu khác code

- Đã đọc: [CLAUDE.md](../../../CLAUDE.md) mục 5–7, [carla-local.md](../../vehicsim/carla-local.md) phần "Hợp đồng và giới hạn",
  [kế hoạch MOBO 01/12](2026-12-01-mobo-performance.md), [exec plan thành viên 2](2026-10-22-chay-baseline-thanh-vien-2.md) mục 3b; đọc lướt phần
  cảm biến của [ADR-043](../../adr/ADR-043-perception-tu-radar-chay-bong-truoc.md) và [ADR-055](../../adr/ADR-055-chot-chi-so-va-che-do-aeb-tat-13-11.md).
  Người triển khai phải đọc hết các tài liệu CARLA trong bảng "Bắt buộc" của CLAUDE.md trước khi sửa.
- Tài liệu khác code: carla-local.md và CLAUDE.md mục 6 còn ghi profile hiện tại `-xosc15`, run thật đang ghi `carla-0.9.16-xosc16` (AGENTS.md đúng).
  TD-21 trong [tech-debt-tracker](../tech-debt-tracker.md) ghi "web chưa phát video CARLA", nay web đã phát video (local và R2).
- Dung sai chạy lặp ở mục 3b chốt trên `-xosc6`, xe e-tron; **chưa đo lại cho `-xosc16`**. Giai đoạn 0 phải đo lại trước khi dùng làm
  thước so giữa hai server.

## Hiện trạng (đo 03–05/12/2026 trên máy chủ production)

**Vì sao chỉ chạy được một lượt mỗi lần**

1. Backend: pool `simulationExecutor` có 1 luồng khi `VEHICSIM_SIMULATOR` là CARLA (`VehicSimConfig`), và mọi lượt CARLA lấy chung
   `RunService.CARLA_LOCK` (gồm cả dọn worker mồ côi `stopOrphan`).
2. CARLA: một server chỉ có một world. ScenarioRunner chạy `--sync` và giữ quyền tick cả world; `release_world` trong
   [run_xosc.py](../../../worker/run_xosc.py) xóa **mọi** xe/người/cảm biến trước và sau mỗi lượt. Hai lượt trên một server sẽ phá nhau →
   song song chỉ có thể bằng **nhiều server**.
3. Worker cố định cổng Traffic Manager `8005` (lệnh ScenarioRunner và `release_world`). Hai ScenarioRunner cùng máy sẽ tranh cổng này.
4. MOBO: `OptimizationService` chạy lần lượt các lượt trong một trial (`runService.executeRun` trong vòng lặp). Baseline và regression
   đẩy cả loạt qua `RunService.dispatch`, nên sẽ tự song song khi pool > 1.

**Mỗi lượt tốn thời gian vào đâu** (run 249, CP_CROSSING, 3,65 s mô phỏng, theo mtime file trong thư mục run)

| Bước | Thời gian |
|---|---|
| Chuẩn bị: bundle, chụp `vsos-core.jar`, JVM đọc `.xosc`, probe, `release_world` | 4,5 s |
| ScenarioRunner: khởi động, 365 tick (camera 1280×720), dọn dẹp | 27 s (chưa tách được; server không ghi log) |
| Ghi kết quả, dọn world | 0,4 s |
| Ghép video ([make_video.py](../../../worker/make_video.py)), chạy **trong** lúc giữ khóa CARLA | 4–9 s (đo khi ghép bù run 243–250) |

Tổng khoảng **40 s mỗi lượt**. Thêm: camera render mỗi tick (100 Hz, chưa đặt `sensor_tick`) nhưng chỉ lưu 1/3 ảnh; mỗi lượt ghi ~230 MB PNG.

**Tài nguyên máy chủ:** RTX 5060 8 GB VRAM (trống ~3,4 GB), 32 GB RAM (trống ~12,8 GB), Ryzen 7 9800X3D 8 nhân/16 luồng. Một server CARLA
(Town04, `-quality-level=Low`, cửa sổ 1280×720) dùng 2,4 GB VRAM và 5,1 GB RAM → đủ cho **2 server**; 3 server cần chạy không cửa sổ và bớt
ứng dụng dùng GPU. `127.0.0.1:2000` bị Aura Wallpaper Service giữ, nên backend dùng `CARLA_HOST=127.0.0.2`.

## Rủi ro chính

1. **Kết quả AEB có thể phụ thuộc tải máy.** Callback radar trong [vehicsim_aeb_control.py](../../../worker/vehicsim_aeb_control.py) gán
   "lần đo mới nhất" từ luồng cảm biến; `run_step` không kiểm lần đo thuộc tick nào. Collision sensor cũng ghi bằng callback. Máy bận (chạy song
   song, đổi nhịp camera) có thể làm dữ liệu trễ một tick → quyết định AEB lệch. Phải đo ở giai đoạn 0; nếu có lệch, sửa đồng bộ theo frame là
   **đổi hành vi CARLA** → cần ADR và định danh mới (quy tắc bổ sung trong AGENTS.md), làm trước giai đoạn 2.
2. Các server dùng chung một GPU: 2 server không nhanh gấp đôi. Server rảnh ở chế độ bất đồng bộ (sau `release_world`) vẫn render liên tục và
   giành GPU của server đang chạy.
3. Hủy/phục hồi (TD-37): worker mồ côi phải được dọn đúng server nó đã dùng; hủy họ/campaign khi nhiều lượt đang chạy.
4. Supervisor của máy chủ (ngoài repo) chưa biết bật lại nhiều server.

## Giai đoạn 0 — Đo (0,5–1 ngày; cần cửa sổ bảo trì không ai chạy trên web)

1. Worker ghi mốc thời gian từng bước vào `lifecycle.json`: bắt đầu, chụp jar, probe, `release_world`, khởi động ScenarioRunner, tick đầu thấy ego,
   ScenarioRunner thoát, dọn world, ghép video xong. Không đổi `result.json`.
2. Ghi chẩn đoán độ trễ radar/collision ra file riêng (không vào `result.json`): ở mỗi `run_step`, frame của lần đo radar đang dùng so với frame
   hiện tại; đếm số tick dùng dữ liệu cũ.
3. Thêm `--tm-port` cho `run_xosc.py` (mặc định 8005, giữ nguyên hành vi). Cần có trước bước 5 để hai runner tay không tranh cổng.
4. Lấy `scenario.xosc` của một run thật (ví dụ run 243) và một ca va chạm, chạy `worker/repeat_xosc.py --runs 5 --camera` trên server hiện tại
   → bảng thời gian từng bước, **dung sai chạy lặp `-xosc16`** (cùng cách tính mục 3b), độ trễ radar khi máy rảnh.
5. Bật server thứ hai (`-carla-rpc-port=2010`, cổng 2010–2012 phải trống, Traffic Manager 8015) rồi chạy hai bộ repeat cùng lúc trên hai server
   → thời gian mỗi lượt khi tranh GPU, VRAM/RAM đỉnh, độ trễ radar khi máy bận, kết quả có nằm trong dung sai bước 4 không.

**Xong khi:** có bảng số của bước 4–5 ghi vào mục Kiểm chứng; quyết định đi tiếp giai đoạn 2 hay phải sửa đồng bộ radar trước.

## Giai đoạn 1 — Giảm thời gian mỗi lượt, vẫn 1 server (1–2 ngày)

1. **Ghép video ngoài khóa CARLA.** Worker thêm cờ bỏ qua ghép video; backend ghép (`make_video.py`) và tải R2 trên một pool nhỏ riêng sau khi trả
   khóa, nên lượt sau chạy ngay. Khởi động lại backend thì ghép bù cho run COMPLETED còn ảnh mà chưa có video (idempotent). Giao diện hiện
   "đang ghép video" thay vì câu ffmpeg khi run vừa xong.
2. **Camera `sensor_tick` = khoảng lưu ảnh** (0,03 s) để CARLA chỉ render camera khi cần; bỏ lọc `frame % N` trong `SensorRecorder`, kiểm ảnh
   vẫn khớp `frames.csv` theo số frame (lớp chữ trên video, `frame_step_s`).
3. **Tùy chọn chạy không cửa sổ:** `dev-carla.ps1 -Offscreen` → `-RenderOffScreen`; worker bỏ `follow_hero` khi không có cửa sổ. Bật hay không
   do người vận hành quyết (mất màn hình theo dõi trực tiếp trên máy chủ).
4. Chỉ rút gọn bước chuẩn bị 4,5 s nếu số đo giai đoạn 0 cho thấy đáng làm; không bỏ bước lõi Java kiểm `.xosc`.

**Xong khi:** cùng `.xosc` chạy 5 lần trước/sau thay đổi cho sự kiện rời rạc trùng tuyệt đối và số liên tục trong dung sai `-xosc16` (camera không đi
vào lõi AEB, nên định danh simulator giữ nguyên); thời gian trung bình mỗi lượt ≤ 28 s (mục tiêu, so với ~40 s); một họ chạy qua web có video đủ;
`ruff`, `pytest`, `mvnw clean test` pass.

## Giai đoạn 1b — Video dài hơn sau va chạm, sửa mất khung, tắt camera lượt tối ưu/hồi quy (05/12/2026)

Người dùng chốt: đoạn đuôi **2 s** sau va chạm; **tắt camera** cho lượt `OPTIMIZATION` và `REGRESSION`; người đi bộ **bật vật lý để CARLA tự tính** (không
thêm lực giả). Quyết định ở [ADR-085](../../adr/ADR-085-video-carla-doan-duoi-va-camera-theo-muc-dich.md).

1. Sửa mất khung cuối: callback camera chỉ đưa ảnh vào hàng đợi, luồng `camera-writer` nén PNG; gỡ camera ngay như cũ rồi chờ luồng ghi (tối đa 20 s).
2. Đoạn đuôi: `run_xosc.py --video-tail` (mặc định 2 s, chỉ khi `--camera`) → thuộc tính `video_tail_s` trong `.xosc` runtime. Controller: lõi chốt `COLLISION`
   → ghi `evaluation_end.json`, giữ 3 tick như cũ, rồi bỏ giữ tốc độ, `walker.set_simulate_physics(True)`, dừng sau 2 s. Recorder cắt CSV đo ở khung chốt + 3
   (bản đầu ghi + 2 là sai, đã sửa khi kiểm CARLA thật), phần sau ghi `frames_tail.csv`; `make_video.py` vẽ tốc độ từ cả hai.
3. Backend bỏ `--camera` cho `OPTIMIZATION`/`REGRESSION` (`RunService.recordsCamera`); `carlaData` trả `camera_skipped`, web giải thích.

> **Cập nhật 12/12/2026:** lượt `REGRESSION` ghi camera trở lại (Reviewer cần xem video trước khi Accept / Reject); chỉ `OPTIMIZATION` bỏ `--camera`.
> Ghi ở ADR-085 mục 3. Còn phải chạy một lần kiểm thử hồi quy trên CARLA thật để thấy video hiện ở web.

> **Cập nhật 05/12/2026 tối (kiểm dữ liệu module 2 → module 3):** lượt va chạm có camera ghi thêm 2 khung ground truth sau tiếp xúc và đủ sự kiện tiếp xúc,
> lượt không camera thì không (ca xe-xe mất tiếp xúc như run 21 cũ), và số tham khảo F12/F13/F14 bị cú đâm kéo lệch (run 277: 63,82 thay vì 6,38 m/s²). Sửa:
> (4) mọi lượt va chạm giữ kịch bản tới khung chốt + 3 và cắt CSV đo ở đó, có camera hay không; (5) F12/F13/F14 chỉ dùng ground truth trước tiếp xúc
> (`run-dataset-derived/2`). Ghi ở ADR-085 mục 4–5; bằng chứng ở mục Kiểm chứng.

**Xong khi (CARLA thật):** (a) ca va chạm (run 243): sự kiện rời rạc trùng code cũ, `frames.csv` cùng số dòng và `summary.json` trong dung sai, video dài hơn
~2 s, xem cảnh người đi bộ; (b) ca dừng (run 249) chạy liên tiếp có ghép song song: đủ ~135 khung; (c) cùng ca, tắt camera: sự kiện rời rạc trùng, số liên
tục trong dung sai so với có camera.

## Giai đoạn 2 — Nhiều server CARLA (3–5 ngày)

Điều kiện: giai đoạn 0 cho thấy kết quả không phụ thuộc tải (hoặc đã sửa đồng bộ radar có ADR riêng); máy đủ tài nguyên cho số server chọn.

1. **ADR mới** (số kế tiếp trong [ADR index](../../adr/README.md)): một backend dùng nhiều server CARLA cùng phiên bản/map/thiết lập; thay quy tắc
   "một backend local dùng một server CARLA" trong carla-local.md, `architecture.md` và CLAUDE.md mục 5.
2. **Cấu hình:** `VEHICSIM_CARLA_SERVERS` = danh sách `host:cổng:cổng_TM`, ví dụ `127.0.0.2:2000:8005,127.0.0.2:2010:8015`; trống thì dùng
   `CARLA_HOST`/`CARLA_PORT` + 8005 như hiện nay. Sửa `VehicSimProperties`, `application.yml`, `.env.example`.
3. **Backend:** thay `CARLA_LOCK` bằng hàng chờ server rảnh — mỗi lượt lấy một server (vẫn kiểm hủy khi đang chờ), truyền `--host --port --tm-port`
   cho worker, ghi server đã dùng vào `worker.pid`/`lifecycle.json`; `stopOrphan` khóa đúng server đó. Pool `simulationExecutor` = số server khi chạy
   CARLA. Bộ động học giữ nguyên.
4. **MOBO:** chạy song song các lượt của một trial (đẩy vào pool, chờ đủ, vẫn kiểm hủy giữa chừng); kết quả gom theo run id để thứ tự không đổi.
   Phối hợp với [kế hoạch MOBO 01/12](2026-12-01-mobo-performance.md).
5. **Trạng thái:** `/carla/status` và bảng CARLA trên web hiện từng server (đổi câu backend thì cập nhật `vehicsimI18n.ts`).
6. **Vận hành:** `dev-carla.ps1 -Servers N` bật N server với cổng cách nhau 10; cập nhật supervisor của máy chủ; ghi cách làm vào CLAUDE.md mục 5
   và carla-local.md.

**Xong khi:**

- Unit test: lấy/trả server, hủy khi đang chờ, dọn mồ côi đúng server, kích thước pool, tham số worker.
- CARLA thật: cùng `.xosc` 5 lần trên mỗi server → sự kiện rời rạc trùng, số liên tục trong dung sai `-xosc16`.
- Một họ ≥ 10 biến thể (kèm AEB tắt) qua web với 2 server: mọi lượt COMPLETED, ghép cặp bật/tắt đúng, có video; ghi thời gian so với 1 server
  (mục tiêu ≥ 1,5 lần nhanh hơn).
- Hủy họ khi 2 lượt đang chạy: cả hai dừng, hai server sạch (không còn actor, về bất đồng bộ). Khởi động lại backend giữa chừng: nhặt lại đúng, không
  chạy đôi.
- Campaign MOBO nhỏ (3 trial) chạy song song cho kết quả trial trong dung sai so với chạy lần lượt.

## Giai đoạn 3 — Mở rộng (chưa lên lịch)

- Server CARLA trên máy khác trong LAN: danh sách server ở giai đoạn 2 đã hỗ trợ host khác. Lưu ý băng thông: camera 1280×720 ở 33 ảnh/giây
  ~120 MB/s ảnh thô, xấp xỉ giới hạn mạng 1 Gbps → phải giảm độ phân giải hoặc ghép video ở máy chạy CARLA.
- MOBO đề xuất nhiều điểm một lượt (q > 1) để chạy nhiều trial song song; đổi thuật toán, cần ADR riêng.

## Ngoài phạm vi

- Chạy nhiều kịch bản trong cùng một world (chung tick, `release_world` xóa actor của nhau, radar thấy actor của kịch bản khác).
- Đổi vật lý, AEB, luật chấm, định nghĩa chỉ số; đổi thuật toán MOBO.
- Thiết lập "Chạy kèm lượt AEB tắt" làm gấp đôi số lượt của baseline; tắt cho họ không cần đối chứng là lựa chọn sản phẩm, không thuộc kế hoạch này.

## Nhật ký quyết định

- 05/12/2026: chọn nhiều server thay cho nhiều kịch bản trong một world (lý do ở "Ngoài phạm vi"). Làm giai đoạn 1 trước vì rẻ, không cần thêm
  tài nguyên và không đổi kết quả. Đề xuất 2 server trên máy chủ hiện tại.
- Chờ quyết định: chạy không cửa sổ (`-RenderOffScreen`) hay giữ màn hình theo dõi; giờ của cửa sổ bảo trì cho giai đoạn 0.
- 05/12/2026 (giai đoạn 1, nhánh `feat/carla-giai-doan-1`): làm trước giai đoạn 0 theo yêu cầu; kèm luôn bước 0.1 (mốc `timing_s` trong
  `lifecycle.json`) và 0.3 (`--tm-port`) vì cần để đo kết quả giai đoạn 1. `-Offscreen` là tùy chọn, **mặc định giữ cửa sổ** cho tới khi người vận
  hành quyết. Phát hiện thêm: `SensorRecorder.start()` chỉ xoá ảnh tên đúng 8 chữ số khi chạy lại run (cùng lỗi với run 243) — đã sửa.
  `sensor_tick` đặt 0,029 s (thấp hơn 3 bước 1/10 bước) để sai số float không đẩy sang bước thứ 4; nếu server bỏ qua `sensor_tick`, callback vẫn chỉ
  lưu ảnh cách ảnh trước ≥ 3 bước như cũ.
- 05/12/2026 18:00: kiểm CARLA thật đạt về kết quả AEB và tốc độ nhưng video mất đoạn cuối khi ghép song song (mục Kiểm chứng) → không deploy, production giữ
  `a06d1ee7`. Không giữ camera sống sau khi ScenarioRunner thoát (làm CARLA sập).
- 05/12/2026 tối: người dùng chốt làm F12/F13 chỉ trên khung trước tiếp xúc và yêu cầu lượt có camera / không camera cho cùng đầu ra → lượt va chạm không
  camera cũng giữ tới khung chốt + 3; F14 cắt cùng cửa sổ vì FORMULA_SPEC_V3 (XLS-F14) định nghĩa khoảng hở "pre-force". Deploy `d7e33fd1` lúc 22:46:59.
- Rủi ro mở (thêm 05/12/2026): ca CCRb dao động số liên tục giữa các lượt cùng `.xosc` (277: vận tốc va chạm 7,58–7,72 m/s, T_AEB trùng) dù xe mục tiêu dùng
  ground truth; lệch bắt đầu từ tốc độ chạy đều ở tick đầu. Cần đo thêm trước khi so regression ca CCRb sát dung sai. → Ghi TD-71; hồi quy không so dung sai
  số liên tục nên không lật kết luận; mục 3b của exec plan chạy baseline có khối cập nhật.
- 05/12/2026 khuya: run 285 / 289 phanh ở 0,3 s khi xe ego còn lơ lửng sau khi xuất hiện (giữ tốc độ bằng `enable_constant_velocity`) → rơi tự do 5 tick rồi
  dừng gấp 29 m/s². Người dùng chọn chặn + gắn cờ ([ADR-086](../../adr/ADR-086-bat-dau-ngoai-vung-aeb-va-co-phanh-khoi-tao-carla.md)); sửa adapter để ở TD-70.
- 05/12/2026 23:2x: người dùng yêu cầu sửa tất cả → `.xosc` v17 ([ADR-088](../../adr/ADR-088-xosc17-giu-toc-do-theo-phuong-ngang.md)): giữ tốc độ theo phương ngang,
  xe tiếp đất; đóng TD-70, TD-71 thu hẹp về thời điểm cảm biến/radar. Deploy `636b02fc` 23:26:17 (backend tắt 23:21:22–23:26:17); nhóm phải chạy lại
  baseline CARLA bằng `-xosc17`. Bảng số kiểm CARLA thật ở ADR-088.

## Kiểm chứng

**Giai đoạn 1 — mã nguồn (05/12/2026, nhánh `feat/carla-giai-doan-1`, chưa chạy CARLA thật):**

- Worker: `python -m ruff check worker` sạch; `python -m pytest worker/tests -q` 117 passed (mới: hoãn ghép video, `--tm-port`, `--no-follow`,
  `timing_s`, `sensor_tick`, lưu ảnh theo khoảng cách frame, xoá ảnh ≥ 8 chữ số khi chạy lại, CLI `make_video.py`).
- Backend: `mvnw -B clean test` 1882 test, 0 lỗi, 89 skip có sẵn (mới: `CarlaVideoServiceTest`, 4 ca trong `CarlaWebTest`); `RepoDocsTest` pass sau khi sửa tài liệu.
- Frontend: `npm run lint`, `npx tsc --noEmit`, `npm run test:analysis`, `npx next build` đều đạt. Chưa xem giao diện thật.
- `make_video.py <run> --background` với ffmpeg thật (venv CARLA) trên 60 ảnh tổng hợp 1280×720: mã 0, video 1,85 s, 33 khung/giây, ảnh PNG được dọn.

**CARLA thật trên máy chủ production, 05/12/2026 17:40–17:58 (backend tắt để không ai chạy song song):** `.xosc` của run 249 (CP_CROSSING, e-tron,
40 km/h, xe dừng cách người 0,976 m), 5 lượt liên tiếp mỗi nhóm bằng script ngoài repo (`D:\doan\tools\p1-verify\loop.sh`, `compare.py`).

| Nhóm | Thời gian mỗi lượt | Sự kiện rời rạc | Quãng dừng (m) | RMS jerk lọc (m/s³) |
|---|---|---|---|---|
| Run 249 gốc trong DB | — | 2,20 / 2,25 / 2,25 / 2,50 / T_AEB 2,52, `EGO_STOPPED`, không va chạm | 9,365 | 12,36 |
| Code cũ `a06d1ee7` (video ghép trong worker) | 38,7–39,4 s | trùng tuyệt đối ×5 | 9,347–9,370 | 12,128–12,206 |
| Code mới `df51af28` (`--defer-video`, ghép nền song song lượt sau) | 27,9–31,0 s (TB 29,6) | trùng tuyệt đối ×5 | 9,347 ×5 | 12,128 ×5 |

- **Kết quả AEB không đổi**: mọi sự kiện rời rạc trùng, số liên tục trong dung sai mục 3b; 5 lượt code mới giống hệt nhau. Nhanh hơn ~24 %; chưa đạt mục tiêu
  ≤ 28 s. `timing_s`: chuẩn bị ~4,4 s (kết nối, dọn world), ScenarioRunner 23–26 s, dọn ~0,1 s.
- **Lỗi: video mất ~0,5 s cuối ở 3/5 lượt code mới** (119–129 khung thay vì 135; khung cuối t = 3,5 s thay vì 4,0 s). Lượt chạy riêng lẻ và code cũ đủ khung.
  Ảnh vẫn phủ đủ lượt khi không có ghép video song song. Giả thuyết: callback camera tự nén PNG (`save_to_disk`), máy bận vì ghép video lượt trước thì hàng
  đợi ảnh dài ra và bị bỏ khi recorder gỡ camera.
- Thử sửa bằng cách chờ camera hết ảnh rồi mới gỡ (`D:\doan\tools\p1-verify\drain-attempt-failed.patch`): **sai** — sau khi ScenarioRunner thoát world về bất
  đồng bộ nên camera gửi ảnh liên tục (video 18 s, ~600 khung), camera gắn xe đã huỷ sống thêm vài giây và **CARLA sập 2 lần** (supervisor bật lại 17:52, 17:56).
  Không dùng cách này.
- `sensor_tick` 0,029 s: Unreal cộng dồn phần dư nên cứ ~29 tick lại giao sớm một ảnh, bộ lọc bỏ ảnh đó → khoảng hở 5 tick; video vẫn đúng thời lượng.
- **Không deploy**: production trả về `a06d1ee7` lúc 17:58:53 (backend tắt ~18 phút).

**Việc tiếp:** tách nén PNG khỏi callback (callback chỉ chép byte ảnh vào hàng đợi, một luồng ghi riêng nén PNG; gỡ camera ngay như cũ rồi chờ luồng ghi xong),
cân nhắc ghép video khi server CARLA rảnh; kiểm lại 5 lượt có ghép song song (đủ 135 khung) trước khi deploy.

**Giai đoạn 1b — CARLA thật 05/12/2026 18:14–18:25 (backend tắt; worker mới chạy từ worktree, production giữ `a06d1ee7`):** ca va chạm = `.xosc` run 243
(e-tron 40 km/h, đâm người đi bộ), ca dừng = run 249; mỗi nhóm 3 lượt (`D:\doan\tools\p1-verify\loop2.sh`).

| Nhóm | Thời gian/lượt | Kết quả AEB (243: T_AEB, vận tốc va chạm, quãng dừng; 249: T_AEB, quãng dừng) |
|---|---|---|
| Code cũ, 243, có camera | 41,1 s | 2,52 / 3,56 m/s / 9,346 m ×3 (run 243 gốc trên production, cùng code cũ: 2,56 / 3,767 / 9,497) |
| Code mới, 243, có camera (lần 1, cắt CSV +2) | 28,9 s | 2,51–2,52 / 3,573–3,755 / 9,365–9,463 — vượt dung sai ở 2/3 lượt |
| Code mới, 243, có camera (lần 2, cắt CSV +3) | 28,9 s | 2,52 ×3 / 3,567–3,576 / 9,356–9,369 — trong dung sai |
| Code mới, 249, có camera, ghép song song | 27,9 s | 2,52 / 9,347 ×3 — trùng code cũ |
| Code mới, 249 và 243, **không camera** | **7,8 s** | trùng tuyệt đối code cũ lúc máy rảnh (249: 9,347; 243: 3,56 / 9,346 / 14,162) |

- **Tắt camera hợp lệ cho regression/tối ưu:** kết quả trùng code cũ; lượt nhanh gấp ~3,6 lần.
- **Cắt CSV:** lõi chốt ở **đúng khung va chạm**, CSV cũ hết ở khung chốt + 3 (không phải + 2 như suy từ run 243). Sửa `EVALUATION_STOP_FRAMES = 3`: CSV, xung
  lực va chạm (16,68 / 16,36 m/s²) và `max_deceleration` khớp code cũ.
- **Kết quả AEB ca va chạm có camera dao động theo tải máy** (lần 1 vượt dung sai; run 243 gốc của code cũ cũng lệch cỡ đó) — đã có từ trước, là rủi ro 1
  (radar lấy "lần đo mới nhất"). Không camera thì tất định.
- **Lỗi chặn deploy — video:** callback không còn chặn nên ScenarioRunner chạy cả lượt + đoạn đuôi trong ~4,3 s, nhưng luồng ghi nén PNG (`save_to_disk`, ~160 ms
  mỗi ảnh 1280×720) tồn ~20 s; hết hạn chờ 20 s thì tiến trình thoát, ảnh cuối bị cắt dở ("image file is truncated"), video 3,3 s thay vì ~5,7 s. Cũng cho thấy
  **nén PNG là phần tốn thời gian nhất của lượt có camera** (trước đây nó chặn callback và làm chậm cả server).
- Đề xuất sửa: nén nhanh hơn và song song (Pillow từ byte BGRA, `compress_level=1`, 3–4 luồng; Pillow nhả GIL khi nén), ghi file tạm rồi đổi tên để không bao
  giờ để lại PNG dở, chờ luồng ghi tới khi xong (giới hạn theo `SIMULATION_TIMEOUT_S`). Kiểm lại CARLA thật trước khi deploy.

**Giai đoạn 1 + 1b — CARLA thật lần cuối, 05/12/2026 18:29–18:34, rồi deploy:** nén PNG bằng Pillow mức 1 trên 4 luồng (benchmark trên 126 ảnh CARLA thật:
`save_to_disk` ~160 ms, Pillow mức 6 56 ms, mức 1 18,5 ms, 4 luồng 4,9 ms/ảnh); recorder tìm ego mỗi 0,02 s (0,2 s làm 2/3 lượt bắt đầu trễ 15–18 tick,
CSV 389–392 dòng).

| Nhóm | Thời gian/lượt | Video | CSV đo | Kết quả AEB |
|---|---|---|---|---|
| 243 có camera + đoạn đuôi, 6 lượt | 8,8–9,9 s (code cũ 41,1 s) | 189 khung, 5,73 s ×6 (3,73 s + 2 s đuôi) | hết ở va chạm + 3, xung lực 16,68 / 16,36 | 5/6 lượt 2,52 / 3,56–3,578 / 9,346–9,383; 1/6 lượt 2,51 / 3,762 / 9,482 |
| 249 có camera, 4 lượt liên tiếp ghép song song | 7,9–8,0 s (code cũ 39 s) | 136 khung ×4 | 407 dòng ×4 | 2,52 / 0,976 / 9,347 ×4 — trùng code cũ |
| 243 không camera | 7,8 s | — | như cũ | 2,52 / 3,56 / 9,346 — trùng code cũ |

- Đoạn đuôi: người đi bộ bật vật lý ngã chúi trước đầu xe (t ≈ 4,0–4,3 s) rồi bị thân xe che khuất trong góc camera phía sau; va chạm 12,8 km/h (AEB đã phanh)
  nên không văng xa. Chưa kiểm người đi bộ nằm trên mặt đường hay rơi xuyên map (cần ground truth đoạn đuôi).
- **Ca va chạm có hai "chế độ"**: va chạm ở frame 363 (T_AEB 2,52, 3,56 m/s) hoặc sớm 1 tick (2,51, ~3,76 m/s). Run 243 gốc của **code cũ** trên production rơi
  vào chế độ thứ hai (2,56 / 3,767) — không do thay đổi này. Nguồn nghi ngờ: radar lấy "lần đo mới nhất" (rủi ro 1). Không camera thì luôn chế độ một.
  Việc tiếp: đồng bộ radar theo frame (đổi hành vi CARLA → ADR + định danh mới) trước giai đoạn 2.
- **Deploy 18:34:50:** production chạy nhánh `feat/carla-giai-doan-1` @ `61322516` (backend tắt 18:29:08–18:34:50); frontend build `iiU9_bMzdSzb0o-Da_sW1`.
  Chưa kiểm luồng web đầy đủ (chạy họ qua web, trạng thái "đang ghép video", upload R2) — cần tài khoản người dùng.

**Dữ liệu module 2 → module 3, 05/12/2026 tối** (script ngoài repo `D:\doan\tools\m2m3-check`): 40 run web sau deploy (251–290, 6 va chạm CCRb) và 59 run cũ
(15–22, 200–250). Bytes `result.json` trong `fa_json_sources` = file trên đĩa, hash khai báo khớp (ghép video sau không đổi file đã băm), mọi `status` của
khối dataset OK; chỉ số lõi, `simulated_duration_s`, `telemetry_json` dừng ở mốc lõi chốt. FA V3 offline (`OfflineDiagnosticAnalysis`) trên đúng các bytes đó:
CCRb va chạm mới 6/6 `RECORDED_CONTACT` đủ, không INVALID/CONFLICTING; run 21 cũ mất tiếp xúc → `COLLISION_EVIDENCE_DISAGREEMENT`. Lệch tìm ra: lượt có
camera thêm 2 khung ground truth sau tiếp xúc nên F12 ca CCRb AEB bật nhảy 6,4 → 50–64 m/s² (`/1`); lượt không camera (giả lập từ run 277, 281, 290) mất sự
kiện tiếp xúc như run 21. Sửa ở commit `d7e33fd1` (ADR-085 mục 4–5).

**CARLA thật 22:39:27–22:46:59 (backend tắt; worker và `RunDatasetWriter` của `d7e33fd1`), 32 lượt, mỗi ca có camera (như baseline, ghép video nền) và không
camera (như tối ưu/hồi quy); khối dataset dựng bằng `RunDatasetWriter.build` thật, rồi FA V3 offline:**

| Ca (.xosc) | Lượt có / không camera | `frames.csv` / GT (dòng) | Tiếp xúc (khung − chốt) | F12 /2 (m/s²) | FA |
|---|---|---|---|---|---|
| 277 CCRb AEB bật | 6 / 6 | 193 / 386 cả 12 lượt | +2, +3 (1 lượt không camera +1, +3) | 6,46–6,49 | va chạm, tiếp xúc đủ ×12 |
| 281 CCRb AEB bật | 2 / 2 | 206 / 412 | +2, +3 | 6,47–6,48 | như trên ×4 |
| 278, 290 CCRb AEB tắt | 4 / 4 | 183 / 366; 141 / 282 | +1, +3; +2, +3 | 1,24–1,26 | như trên ×8 |
| 243 người đi bộ | 2 / 2 | 367 / 734 | 0 | 10,46–10,48 | như trên ×4 |
| 249, 285 xe dừng | 2 / 2 | 407 / 810; 196 / 388 (như cũ) | — | 10,48; 29,38 | không va chạm ×4 |

- **Hai kiểu lượt cho cùng đầu ra:** cùng số dòng, ground truth tới khung chốt + 3, cùng sự kiện tiếp xúc, FA không còn mất tiếp xúc; không camera thêm
  ~0,04 s mô phỏng (lượt 6,9 s so với 7,8–8,9 s có camera). Ca không va chạm giữ hình dạng cũ.
- **Dao động sẵn có của CARLA ở CCRb (không do thay đổi này, không do camera):** 277 có T_AEB 1,24 ×12 nhưng vận tốc va chạm 7,58–7,72 m/s (có camera
  7,606–7,623; không camera 7,581–7,721, 2/6 lượt đầu lệch ~0,1), quãng dừng 16,76–16,99 m — vượt dung sai ±0,05 m/s mục 3b ở 2/12 lượt. Tốc độ chạy đều đã
  khác vài phần nghìn từ tick đầu (13,85 / 13,87 m/s, xe mục tiêu dùng ground truth nên không phải radar). Ghi vào rủi ro mở; cần thêm lượt để kết luận nguồn.
- Ca CCRb dừng kịp (285): F12 29,38 m/s² là giảm tốc thật trong ground truth ngay sau khi phanh lúc 0,3 s — phi thực tế với xe thật, có từ trước. Nguyên nhân và
  cách xử lý: ADR-086 (chặn biến thể TTC lúc bắt đầu < 2 s, gắn cờ objective khi phanh trong 0,5 s đầu), TD-70.
- **Deploy 22:46:59:** production `feat/carla-giai-doan-1` @ `d7e33fd1` (backend tắt 22:39:27–22:46:59, ~7,5 phút; không đổi frontend), log 0 ERROR;
  `api.vehicsim.com/health` và `vehicsim.com/login` 200. Run đã lưu giữ số `d_*` `/1`; run mới ghi `/2`.
