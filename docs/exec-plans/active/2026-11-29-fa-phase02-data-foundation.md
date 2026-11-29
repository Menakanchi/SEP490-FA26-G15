# Phase 02 — Failure Analysis: dữ liệu và provenance

Ngày 29/11/2026. Kế hoạch và báo cáo bàn giao duy nhất cho Phase 02; các tài liệu Phase 01 đã có được giữ nguyên. Nền bắt đầu: nhánh `main-chuvvV1`, HEAD `639db389c957896cb416bc5f059dd41e5b75fad8`; working tree chỉ có chín tài liệu Phase 01 chưa theo dõi. Không commit/push và không thay stash.

## Phạm vi và kế hoạch

- Giữ nguyên producer Module 2, DB/schema, nội dung bytes và giá trị objective; FA vẫn lấy original JSON đã persist từ DB. Không thay policy/thuật toán MOBO.
- Kiểm provenance project/run/attempt/revision và khả năng nối report với playback; không coi projection telemetry là cùng nội dung hoặc cùng đồng hồ chỉ vì cùng run.
- Tách event decision/command/applied/physical response và kiểm đồng hồ theo evidence; dữ liệu không đủ không tạo event hoặc calibration giả.
- Kiểm kê dữ liệu từng run, nguồn semantics ba objective và lý do bằng ngôn ngữ có thể giải thích; giữ output cũ/đường handoff.
- Mở rộng test hiện có, clean rebuild output riêng, chạy focused và full regression nếu môi trường cho phép; thử dữ liệu mẫu repository, không nhận fixture là CARLA mới.

## Đã triển khai và tái sử dụng

- `DiagnosticReport` bổ sung `report.data_foundation`, tính lại digest sau khi thêm metadata; `DataFoundation` tái dùng `EvidenceValidator`, `AnalysisContextValidator`, `MetricProvenanceResolver` và các trường evidence/objectives sẵn có. Các trường cũ và số canonical không bị viết lại. Fingerprint core khiến execution mới không lấy nhầm execution cache của code cũ; báo cáo đã lưu vẫn đọc được.
- Kiểm kê theo nhóm identity, motion, perception, TTC, decision/command, applied control, đáp ứng, collision, tốc độ cuối, baseline, road, clock, calibration và ba objective. Trạng thái chỉ nói về các trường đã kiểm, không phải chứng nhận toàn trace. Value có nguồn/pointer, đơn vị, status, semantic và lý do phù hợp; không đổi `MAX_DECELERATION` cấu hình thành gia tốc thực.
- `AebTimelineBuilder` bổ sung `event_evidence`, `clock_comparison`, `reason_details`; tách decision/lệnh thực khỏi shadow OFF, pedal chưa rõ writer khỏi applied control, và physical onset. Không tạo start/stop/hazard/physical-onset timestamp khi thiếu bằng chứng. Clock core ↔ recorder không tự gán offset; recorder và ground truth chỉ được xác nhận trên các frame ID thực sự khớp, không suy xác nhận cả trace. Dữ liệu hợp lệ từng nguồn vẫn giữ.
- `FailureAnalysisDatabaseAdapter` và repository/controller bổ sung API đọc `GET /api/v1/vehicsim/analysis/v3/reports/{id}/playback-link`. API kiểm project/run/variant/seed/attempt/repetition/mode và identity khác, producer DB/byte SHA, revision nếu có, đối chiếu frames/events với `simulation_runs.telemetry_json`; kiểm lại row trước trả. Event core chỉ có mapping khi timestamp và frame khớp chính xác; recorder/physical onset không tự nối. Thiếu/sai/đã đổi trả lý do, không fallback file, không đưa upload trùng hash thành nguồn DB. Kết quả là snapshot lúc gọi; client phải kiểm lại nếu run thay đổi trước lúc phát.
- Hash result đơn và hash container collection được gắn scope riêng; hash không chứng minh binary hay calibration. `AnalysisContextValidator` chỉ trả miền theo bằng chứng/review đã cung cấp; không tự phê duyệt, áp offset hoặc thay uncertainty bị thiếu. REF-01 và REF-08 cùng hồ sơ công thức Phase 01 được giữ nguyên; Phase 02 không thêm mô hình vật lý.

## Mẫu lịch sử: cùng input, trước và sau

Đã đọc lại chín tài liệu scientific-audit, `docs/failure-analysis-v3/README.md`, `AGENTS.md` gốc/module, `CLAUDE.md` bảng yêu cầu, `analysis-metrics-contract.md`, ADR-040/051–055/067 và tài liệu đo CARLA. Tài liệu gốc AGENTS/CLAUDE có chỗ cũ nói MOBO V3 chưa nối; source `FailureAnalysisHandoffService`/`OptimizationService` có consumer, không coi lời cũ là trạng thái runtime. ADR-051–054 và carla-ped-bench chứa hồ sơ đo lịch sử có phạm vi/profile cụ thể, không chứng minh mọi run đều nằm trong miền hiệu chuẩn được phê duyệt.

Mẫu `result_run2499_full_dataset_v2.json` là export lịch sử, SHA-256 `33c935d8a8075edce3400879ebfd6f543b64fe1b380879eef3719c9899945244`. So với report sinh bằng build có sẵn lúc bắt đầu (không phải rebuild baseline cô lập), report build mới vẫn giữ collision quan sát, `INEFFECTIVE_BRAKING`/`SUSPECTED`, root cause chưa xác nhận và canonical `17,68 m/s³`, `6,067 m/s`, `17,518 m`. Mốc core detection/decision `2,35 s`, command `2,60 s`; chưa suy physical onset. Output mới nói rõ tốc độ cuối `5,867 m/s`, xe còn chạy, stopping canonical có thể chứa phần ước tính; calibration/clock còn UNKNOWN. Model decomposition cũ là phép tính có điều kiện, không xác nhận binary lịch sử hay số thực nghiệm tách riêng.

| Mẫu/variant | Run và AEB | Tình trạng đã kiểm bằng implementation mới | Giới hạn |
|---|---|---|---|
| standalone run2499; collection 1033 | 2499 ON | Collision sensor có binding; decision 2,35 s, core command 2,60 s; cuối 5,867 m/s; nghi ngờ phanh không hiệu quả. | Applied-control, physical onset và core↔recorder chưa xác minh; không xác nhận nguyên nhân. |
| collection 1033 | 2511 OFF | Collision ghi nhận; decision 2,35 s là shadow, command thực không áp dụng; cuối 13,868 m/s. | Không gán lỗi AEB OFF; không lấy null stopping thành 0. |
| collection 1032 | 2498 ON, 2510 OFF | Có detection, không có decision/command; cuối 13,874 m/s. | Không có contact được hỗ trợ không chứng minh an toàn hoặc sensor đầy đủ. |
| collection 1034 | 2500 ON, 2512 OFF | 2500 có decision/command, nghi ngờ phanh nhầm; cuối 0,018 m/s. 2512 có shadow, không có command. | Số cuối làm tròn không chứng minh đã dừng; nghi ngờ không phải nguyên nhân đã xác nhận. |

Những mẫu này là export/fixture lịch sử, không chứng minh DB đang chạy hay run CARLA mới. Collection offline báo SHA container, không gán SHA đó là bytes độc lập của mỗi member. Chưa có mẫu thực được chứng nhận xe dừng hẳn; kiểm thử số cuối bằng 0 là synthetic unit test, không phải evidence CARLA.

Report offline trước và sau có digest khác vì cấu trúc metadata đã thay: trước `884026467f0f384e868339a72ebb7d4b38ff33865c09b09a44f22b4464618bce`, sau `349d23172113efb9395c905885eb9391072645fdf43ae2f483afc5261cb6295d`. SHA input không đổi; digest report không phải checksum producer. Với 2511 OFF, stopping canonical là `NOT_APPLICABLE` và không phát lý do ngoại suy khi không có số.

## Contract và phạm vi còn lại

- `event_frame_mapping` có `event`, `report_pointer`, `frame_index`, `time_s`, `offset_s=0`, clock `core` và scope chỉ áp dụng outcome core; thiếu đối chiếu event/clock vẫn có `reason_codes`/`reason_details`. Khớp frame không chứng minh mốc recorder, cảm biến hoặc physical onset.
- Báo cáo cũ không tự có metadata mới; vẫn đọc được. Muốn có metadata mới cần thực hiện lại phân tích từ producer JSON đã persist của đúng attempt, không phải upload hoặc sửa report cũ.
- Link không thay report đã ký. Source `RUN` phải có provenance producer; `COLLECTION` phải bind từng source ID/SHA/attempt. DB producer chưa lưu, project/attempt/revision khác, upload cùng bytes, telemetry thay đổi hoặc projection khác không được gán link đã xác minh. Kiểm lại row không bảo đảm dữ liệu không đổi sau response; consumer cần kiểm lại trước hành động.
- Đã xác định được đối chiếu pointwise giữa recorder frames và ground truth nhờ frame ID, không có runtime authority/mapping tổng quát core ↔ recorder. Chưa triển khai suy offset hoặc một registry mapping có thẩm quyền; nếu nhóm cung cấp mapping hợp lệ cần tiếp tục nối và kiểm theo contract. Không khai các timestamp thiếu để lấp mười loại sự kiện.
- Calibration `IN_DOMAIN`/`OUT_OF_DOMAIN` chỉ theo constraints và review đã qua validator; thiếu residual vẫn `UNKNOWN`. Các đo lường ADR lịch sử chưa tự chứng minh calibration của sample 2499 hoặc dữ liệu nhóm. Cần nhóm cung cấp review/miền áp dụng, version simulator/xe/mặt đường, uncertainty và bằng chứng applied-control/clock nếu muốn xác thực các claim phụ thuộc.
- RMS jerk mô tả filter/cadence/window theo profile có bằng chứng, impact phân biệt ego/relative và tick/recorder, stopping giữ canonical và chỉ diễn giải decomposition hiện có với giả định. Không thay score/aggregation, approval, partitions hoặc thuật toán MOBO. Chưa xác minh MySQL thật và handoff/campaign thực địa trong đợt này.

Source thay đổi: `FailureAnalysisController`, `FailureAnalysisDatabaseRepository`, `FailureAnalysisDatabaseAdapter`, `AebTimelineBuilder`, `DiagnosticReport`, mới `DataFoundation`. Test mở rộng: `FailureAnalysisDatabaseAdapterTest`, `Batch03ContextTest`, `JsonInputAdapterTest`, `JsonInputIntegrationTest`, `M1BPartialEvidenceTest`. Không sửa UI, Module 2, schema hay MOBO.

## Kiểm thử và giới hạn

| Kiểm chứng | Kết quả và phạm vi |
|---|---|
| Clean build/focused từ source | Maven offline, POM/output tạm riêng trong `target`, `clean test`; biên dịch mới 265 source và 140 test source. **277 ca, 276 PASS, 1 SKIP, 0 failure/error**. Suite gồm JSON intake/sample, database adapter với memory store, REST contract, timeline, calibration context, physics, handoff. |
| Full Java regression trên cùng build sạch cuối | **1.973 ca, 1.947 PASS, 26 SKIP, 0 failure/error**. Có Golden18, handoff/consumer, MOBO engine và regression unit; không đồng nghĩa CARLA/DB production E2E. |
| 26 SKIP | 12 database adapter MySQL, 7 FA MySQL, 1 main-flow MySQL, 1 handoff MySQL; 1 collection ngoài repo, 2 authorized exports thiếu, 1 S3 endpoint, 1 full Python parity grid ngoài repo. Không tính SKIP là PASS. Docker engine không khả dụng; không trỏ tests vào DB nhóm. |
| Run samples | Hai bản run2499 và ba collection 1032/1033/1034 qua existing `JsonInputIntegrationTest`/offline CLI. Test so sánh canonical và SHA input, kiểm AEB OFF; mẫu lịch sử, không phải run CARLA mới. |
| Playback link | Unit test dùng repository mock và FA memory store: đúng identity/SHA, collection, cross-project, attempt/variant khác, projection khác/mất, source thiếu, upload trùng bytes, row đổi khi kiểm, events thiếu; mốc decision 2,35 s khớp chính xác frame core 235. Chưa kiểm truy vấn mới với MySQL thật hoặc client browser. |
| Handoff | Golden/`MoboHandoffBuilderTest`, canonical values, gates và compatible contracts được kiểm ở mức core/unit. MySQL campaign/GP/verification mới chưa chạy; không khẳng định E2E thực địa. |

**Trạng thái Phase 02:** phần nền tảng đã triển khai và kiểm thử offline; **chưa thể nghiệm thu tích hợp thực địa đầy đủ**. Đường DB source trong FA được giữ theo source và unit tests, nhưng DB/MySQL thực tế chưa được chạy; CARLA mới, binary/calibration thực, mapping core–recorder có thẩm quyền và applied-control/physical-onset còn `BLOCKED`/`UNKNOWN` tương ứng. Metadata identity, provenance, source refs, claim-local reasons và objective semantics đã sẵn sàng làm đầu vào Phase 03 với các giới hạn này; chưa được coi là chứng nhận vật lý hay căn cứ xác nhận lỗi.

Không thay producer bytes, Module 2, schema, canonical objectives, MOBO hoặc policy; không sửa UI, không commit/push. Thư mục build/report mẫu tạm của riêng đợt audit được dọn sau khi ghi evidence; các nguồn mẫu và chín tài liệu Phase 01 chưa commit được giữ nguyên.
