# 09 — Lộ trình sau audit: Phase 02–05

Ngày 29/11/2026. Đây là đề xuất, **không phải thay đổi đã triển khai**. Mỗi task chỉ bắt đầu sau khi thống nhất contract và kiểm source hiện hành; ưu tiên sửa/tái dùng thành phần hiện có. Không thay định nghĩa ba objective, công thức, thuật toán MOBO, approved context/domain/policy, schema hay Module 2 theo suy đoán. Việc đòi nguồn event mới hoặc schema/producer thay đổi cần phối hợp và phê duyệt nhóm. Tham chiếu khoa học `REF-*` và `F-*` phải theo catalog/hồ sơ [02](02-scientific-reference-catalog.md), [03](03-formula-audit.md); SOURCE_UNVERIFIED không được dùng làm căn cứ triển khai.

## Phase 02 — Chốt dữ liệu và provenance

### P02-1 — Hợp đồng quan sát và đồng bộ

- **Phát hiện:** PARTIALLY_CORRECT / HIGH — playback dùng projection, FA dùng source JSON; chưa chứng minh liên hệ event/clock từng run.
- **Mục tiêu:** phân biệt dữ liệu gốc, phép suy ra và dữ liệu thiếu; nối report, run và playback bằng identity/revision/SHA; ghi clock, trục và sampling.
- **Files dự kiến:** `FailureAnalysisDatabaseAdapter`, `AebTimelineBuilder`, `ImpactAnalyzer`, `AnalysisViewService`, DTO/report và test liên quan; chỉ đề xuất bổ sung producer `RunService`/worker khi nhóm đồng ý.
- **Nguồn:** contract `result.json`, [04](04-data-availability-matrix.md), [08](08-integration-audit.md); không đề xuất công thức mới.
- **Input → output:** producer bytes DB + run metadata + telemetry projection → event kèm source path, run/attempt, provenance, timestamp/clock và lý do thiếu; không bắt upload.
- **Rủi ro/dependency:** dữ liệu cũ thiếu clock hoặc source; không mặc định đồng bộ, không sửa DB nhóm. Dựa vào Module 2 đã persist và thiết kế quyền đọc.
- **Acceptance/tests:** run sai project/attempt/revision/SHA bị chặn; thiếu source trả lý do; replay/report cùng run và event source chỉ được liên kết khi kiểm clock/identity; kiểm null, timestamp trùng/lệch, AEB OFF, sensor/core sai clock và projection cũ.
- **Hoàn thành:** contract và audit trail được review, test pass, không fallback file hay làm đổi bản bytes nguồn.

### P02-2 — Đo mức sẵn có và calibration

- **Phát hiện:** DATA_UNAVAILABLE / HIGH — chưa có bằng chứng calibration/uncertainty và applied actuator đủ cho mọi run.
- **Mục tiêu:** kiểm kê có/không theo từng run và miền hiệu chỉnh; không tự áp sai lệch chung.
- **Files:** `EvidenceReport`, `AnalysisContextValidator`, `DiagnosticReport`, schema DTO và fixture/test hiện có; producer/sensor chỉ điều chỉnh sau quyết định nhóm.
- **Nguồn:** hồ sơ calibration có thật của nhóm, contract/tài liệu CARLA; [02](02-scientific-reference-catalog.md), [04](04-data-availability-matrix.md). Không gán uncertainty khi chưa có nguồn được duyệt.
- **Input → output:** trace + metadata simulator/xe/điều kiện + calibration được cấp → trạng thái applicable/outside/unknown và các bằng chứng thiếu.
- **Rủi ro/dependency:** thiếu hồ sơ, tác động runtime/compatibility; cần authority và cách đánh giá miền.
- **Acceptance/tests:** có/không calibration, sai version/điều kiện, hết miền, timestamp thiếu đều trả trạng thái đúng; không suy applied command từ shadow decision.
- **Hoàn thành:** có inventory thực tế và test cho từng gate; nếu không có bằng chứng thì giữ UNKNOWN với lời giải thích.

## Phase 03 — Mô hình và khả năng so sánh

### P03-1 — Chứng thực stopping model và window

- **Phát hiện:** PARTIALLY_CORRECT / HIGH — stop 1D có delay/ramp; `feasibility` gọi `StoppingModel.windows(..., true)` mà chưa chứng minh toàn đường trước quyết định chưa phanh.
- **Mục tiêu:** kiểm tra assumptions, chọn window chỉ khi hợp lệ; không đổi công thức đúng hay biến screen thành deadline 2D.
- **Files:** `StoppingModel`, `DiagnosticReport.feasibility`, `PhysicsFormulaTest`, evidence tests; model/contract thay đổi phải được review.
- **Nguồn:** hồ sơ stopping, cap và window trong [03](03-formula-audit.md), bài có thể truy cập ở [02](02-scientific-reference-catalog.md); công thức project điều chỉnh phải ghi rõ.
- **Input → output:** frames trước quyết định, trạng thái phanh, cap, delay/ramp và mốc → distance/margin/window có giả định hoặc trạng thái không đủ dữ liệu.
- **Rủi ro/dependency:** thiếu applied brake, clock, ma sát; nhầm khoảng cách/neo vị trí; phụ thuộc P02-1/2.
- **Acceptance/tests:** kiểm tích phân độc lập, xe dừng trong ramp và sau ramp, v=0, cap thiếu, frame gap, đã phanh trước quyết định, dữ liệu sau va chạm và censoring; không gắn kết luận phanh muộn chỉ từ margin âm.
- **Hoàn thành:** từng output có source path, units, giả định; negative tests khóa các kết luận không được phép; peer review phương trình và compatibility.

### P03-2 — Đánh giá đối chiếu và pedestrian crossing

- **Phát hiện:** MISSING / HIGH — chưa có predicted collision time 2D được xác thực để so trực tiếp với event.
- **Mục tiêu:** định nghĩa cặp đại lượng có thể so, và chỉ nghiên cứu dự báo 2D khi có mô hình, input, calibration và uncertainty phù hợp.
- **Files:** `GeometryEngine`, `AvoidabilityAnalyzer`, `ImpactAnalyzer`, `DiagnosticReport` và các test hiện có; không sửa objective canonical.
- **Nguồn:** TTC, crossing, mô hình trong [02](02-scientific-reference-catalog.md) và [03](03-formula-audit.md); chỉ dùng nguồn đã đọc đúng phạm vi, nếu chưa đủ thì tiếp tục SOURCE_UNVERIFIED.
- **Input → output:** source frames, vận tốc ego/ped, geometry, timestamp, event và calibration → dự đoán có điều kiện + phạm vi/uncertainty hoặc không thể so; không suy thời điểm va chạm từ một TTC dọc.
- **Rủi ro/dependency:** chuyển động ngang, occlusion, frame gaps, va chạm bị censor, hệ tọa độ; phụ thuộc P02 và mô hình được nhóm duyệt.
- **Acceptance/tests:** pedestrian đi vào/ra vùng xung đột, đã đứng yên, không va chạm, unknown, timebase sai, tốc độ bằng 0, tương tác sau impact. Test độc lập xác nhận có thể so hay không và đơn vị/mốc.
- **Hoàn thành:** chỉ cho phép so trực tiếp khi cùng định nghĩa và clock; không gán sai số nếu uncertainty chưa xác thực.

### P03-3 — Làm rõ ba objective mà không thay số

- **Phát hiện:** PARTIALLY_CORRECT / HIGH — stopping canonical có thể gồm phần ngoại suy; impact có định nghĩa relative/ego khác nhau; jerk phụ thuộc dt và cửa sổ.
- **Mục tiêu:** giữ canonical, hiển thị nguồn, method, đơn vị, phần quan sát/ngoại suy khi thật sự tách được.
- **Files:** `CanonicalObjectiveReader`, `ObjectiveExplainer`, `EvidenceReport`, report DTO và test hiện có; phối hợp consumer MOBO.
- **Nguồn:** ADR-040/055, implementation và nguồn tham khảo jerk/impact được kiểm trong [02](02-scientific-reference-catalog.md).
- **Input → output:** canonical metrics và trace/method → value không đổi + metadata/giới hạn; decomposition unknown khi thiếu dữ liệu.
- **Rủi ro/dependency:** nhầm giá trị tính lại với objective đã lưu; phụ thuộc P02.
- **Acceptance/tests:** xe dừng, run kết thúc còn chạy, không phanh, va chạm và không va chạm, đổi dt, khác vận tốc ego/relative; byte/giá trị handoff và aggregation MOBO không thay.
- **Hoàn thành:** giải thích nhất quán từ FA đến MOBO, kiểm tính tương thích API và số objective.

## Phase 04 — Phân loại, nguyên nhân và bàn giao

### P04-1 — Chẩn đoán có mức độ bằng chứng

- **Phát hiện:** PARTIALLY_CORRECT / HIGH — ba loại lỗi có suspect/support tùy điều kiện, confirmed root cause chưa được tự xác nhận; không được suy “bình thường” chỉ vì không có lỗi được hỗ trợ.
- **Mục tiêu:** phân biệt tình trạng bình thường có đủ evidence, nghi ngờ lỗi AEB (ba loại), vấn đề ngoài AEB khi đủ căn cứ, chưa xác định; phân tách giả thuyết và nguyên nhân xác nhận.
- **Files:** `DiagnosisPolicy`, `HypothesisInvestigator`, `EvidenceReport`, `DiagnosticReport`, report schema và golden tests hiện có.
- **Nguồn:** quy tắc project/review và evidence model ở [05](05-failure-diagnosis-audit.md); nguồn khoa học ở [02](02-scientific-reference-catalog.md) không thay authority nghiệp vụ.
- **Input → output:** event nguồn, trạng thái AEB, model screen, requirements/controls được duyệt → candidate type, mức evidence, lý do và nguồn; input thiếu không tự lấp.
- **Rủi ro/dependency:** kết luận sai do thiếu trace hoặc status; phụ thuộc P02–P03 và quyết định nhóm cho tiêu chí xác nhận/lỗi ngoài AEB.
- **Acceptance/tests:** ON/OFF, va chạm có/không phanh, không va chạm không tự là false brake, phanh muộn nhưng tại quyết định không thể tránh, thiếu clock/detection/requirement, nhiều hypothesis; output không nói confirmed khi thiếu gate.
- **Hoàn thành:** bảng quyết định được duyệt, golden/negative tests pass, từng kết luận giải thích được evidence và sự thiếu hụt.

### P04-2 — Giữ provenance khi chuyển MOBO

- **Phát hiện:** PARTIALLY_CORRECT / HIGH — source có V3 handoff/cohort/GP path nhưng chưa xác minh CARLA mới và DB nhóm trong đợt này.
- **Mục tiêu:** xác nhận các trường scientific/UX mới không làm đổi approved review/domain, frozen partition hay objectives; đảm bảo GP dùng history trial chạy đúng optimization cohort.
- **Files:** `FailureAnalysisHandoffService`, `FailureAnalysisHandoffAdapter`, `MoboHandoffBuilder`, `OptimizationService`, `MainFlowMysqlTest` và regression tests hiện có; không chỉnh MOBO khi không có lỗi được chứng minh và phê duyệt.
- **Nguồn:** contract/ADR project [08](08-integration-audit.md); đây là validation tích hợp, không phải công thức paper.
- **Input → output:** producer DB → reviewed context/handoff → frozen optimization/validation IDs → candidate trials/GP → verification; giữ checksum/revision.
- **Rủi ro/dependency:** stale catalog, retry, DB thật và quyền phê duyệt; phụ thuộc P02–P04-1.
- **Acceptance/tests:** handoff checksum sai, cross-project, stale attempt/baseline/catalog, retry, thiếu controls; optimization/validation không lẫn; chứng minh trial aggregate → GP history và holdout chỉ verification.
- **Hoàn thành:** integration test cô lập pass; CARLA thật chỉ PASS khi có evidence thực, không dùng fixture để khẳng định.

## Phase 05 — Trình bày và kiểm chứng người dùng

### P05-1 — Hai tầng Xem phân tích và playback

- **Phát hiện:** PARTIALLY_CORRECT / HIGH — thuật ngữ, nguồn số và liên kết hai màn còn khó hiểu; không phải mọi timestamp đồng bộ.
- **Mục tiêu:** mặc định kể chuyện: xe gặp gì → CARLA ghi nhận → mô hình cho biết gì → lý do nghi ngờ/thiếu → việc cần kiểm tra → ba chỉ số. Tầng chuyên môn giữ trace, nguồn, công thức, đơn vị, assumption.
- **Files:** `FailureAnalysisV3Report.tsx`, `FailureAnalysisScenarioExplorer.tsx`, `AnalysisPlaybackScene.tsx`, trang playback/run detail và frontend tests hiện có; đối chiếu [07](07-ui-ux-language-audit.md).
- **Nguồn:** report và [03](03-formula-audit.md), [05](05-failure-diagnosis-audit.md), [06](06-carla-physics-comparison.md); không sáng tác giá trị.
- **Input → output:** DTO/event đã có provenance → ngôn ngữ phổ thông, ô mở rộng, lý do thiếu và liên kết đi/về đúng run/report; phân biệt dựng lại telemetry/video camera.
- **Rủi ro/dependency:** đơn giản hóa quá mức thành kết luận chắc chắn; đồng bộ sai, mất dữ liệu chuyên môn; phụ thuộc contract P02–P04.
- **Acceptance/tests:** AEB OFF không ghi quyết định/lệnh thực; không hiển thị predicted timestamp thiếu; no brake/ineffective/false/unknown có câu ngắn, lý do thiếu; keyboard, responsive và quay về đúng context; browser test với fixture được ghi là fixture.
- **Hoàn thành:** review người dùng phổ thông, accessibility và regression UI pass; mỗi số ghi rõ nguồn/loại và phần nâng cao còn truy cập được.

### P05-2 — Kiểm chứng E2E thực tế và nghiệm thu

- **Phát hiện:** DATA_UNAVAILABLE / CRITICAL — chưa có evidence CARLA mới xuyên suốt DB → FA → handoff → MOBO trong audit này.
- **Mục tiêu:** ghi nhận một chuỗi CARLA thật trên môi trường cô lập/được phép, với cấu hình và dữ liệu thực đã review.
- **Files:** tái dùng test tích hợp/worker hiện có, không yêu cầu script hoặc thay DB nhóm; lưu bằng chứng được phép và audit hiện hữu.
- **Nguồn:** contract hệ thống, hồ sơ calibration/quality/domain thực; [08](08-integration-audit.md).
- **Input → output:** run CARLA thật, bytes SHA/attempt và approved context/partition → report, sealed handoff, trial, verification, bằng chứng truy hồi đồng nhất.
- **Rủi ro/dependency:** thiếu CARLA server/worker, quyền truy cập DB cô lập, calibration, dữ liệu và người review; phụ thuộc hoàn thành các phase trước.
- **Acceptance/tests:** kiểm bytes/checksum ở producer/FA, timestamp/clock, classification evidence, không upload, partition/history GP, holdout, restart/retry, stale data và permission; báo từng bước PASS/FAIL/BLOCKED.
- **Hoàn thành:** evidence có thể kiểm lại, được nhóm review; nếu môi trường/authority thiếu ghi BLOCKED, không tuyên bố full E2E PASS.

## Thứ tự ưu tiên và blocker cần phối hợp

Làm P02 trước, sau đó P03 và P04, rồi P05. Các blocker thực sự là nguồn calibration và clock/applied-control đáng tin cậy nếu không có trong dữ liệu, định nghĩa/authority cho xác nhận nguyên nhân, và quyền/môi trường CARLA thực cùng DB cô lập để chứng minh E2E. Không cần dựng dữ liệu thay thế để mở khóa. Danh sách nguồn còn chưa truy cập hoặc không có phương trình phải được xử lý ở [02](02-scientific-reference-catalog.md), không che bằng số test PASS.
