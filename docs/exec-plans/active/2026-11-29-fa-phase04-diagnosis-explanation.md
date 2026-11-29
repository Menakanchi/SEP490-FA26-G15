# Phase 04 — Chẩn đoán và giải thích kết quả Failure Analysis

Ngày 29/11/2026. Kế hoạch và báo cáo duy nhất cho Phase 04. Bắt đầu từ nhánh `main-chuvvV1`, HEAD `cf6b68fa8bd6925577a2f123ca3a6b333b7a709a`, working tree sạch; stash được giữ nguyên. Phase 03 đã được commit trong HEAD. Không commit, push, merge hoặc sửa DB nhóm.

## Kế hoạch

- Đối chiếu contract hiện hành, evidence và khoa học Phase 01–03; tách kết quả vật lý, hành vi, loại lỗi, độ chắc chắn và giả thuyết, không tự cấp authority.
- Bổ sung lập luận và giải thích phổ thông dựa trên dữ liệu thực của từng report; giữ provenance, giá trị canonical và đường bàn giao. Kiểm tra khả năng lọc Explorer mà không biến dữ liệu lịch sử thành kết luận đã duyệt.
- Kiểm chứng sáu mẫu lịch sử, mở rộng test hiện có, clean build và regression; ghi rõ phần MySQL/CARLA chưa thể xác minh. Không thay đổi producer, schema, AEB, thuật toán MOBO hay redesign frontend.

## Kết quả

**Đã bổ sung chẩn đoán diễn giải và dữ liệu cho Phase 05; chưa thể nghiệm thu CARLA/MySQL thực địa.** Report vẫn tách quan sát, phép tính có điều kiện, dấu hiệu nghi ngờ và nguyên nhân chưa xác nhận. Không thay đổi logic xác nhận lỗi, authority hoặc mục tiêu MOBO.

### Kiến trúc, phân loại và đường lập luận

`DiagnosticReport.analyze` tiếp tục dùng `EvidenceValidator`, `AebTimelineBuilder`, `DiagnosisPolicy`, `HypothesisInvestigator`, `DataFoundation`, `PhysicsComparison` và objective producer. Sau khi xây các trường hiện hữu, `HumanReadableExplanation.build` tạo thêm `report.human_explanation` rồi tính lại report digest. Cấu trúc `vehicsim.fa-human-explanation/v1` gồm kết luận, diễn biến, model, đối chiếu ON/OFF, hướng điều tra, ba objective, danh sách lý do thiếu và `reasoning` trỏ về evidence/claim/model/dossier trong report. Đây là dữ liệu backend cho UI Phase 05, chưa redesign UI; report cũ không tự có metadata mới nhưng vẫn đọc được.

- **Kết quả mô phỏng:** contact hợp lệ, absence được review hoặc chưa rõ là claim riêng; không biến contact thành vi phạm AEB, không biến absence thành an toàn.
- **Hành vi:** detection, decision, command, applied control và physical onset được trình bày riêng. OFF dùng shadow; nếu decision thiếu mà command hợp lệ thì vẫn trình bày command. Decision có nhưng chưa thấy command có `unresolved_command_investigation` riêng với hướng kiểm tra pending/cancel/coverage; không tạo candidate hoặc hint MOBO.
- **Trách nhiệm và ba loại:** OFF là không áp dụng; `NO_SUPPORTED_FAILURE` chỉ nói chưa thấy lỗi được hỗ trợ trong phạm vi đánh giá. Ba candidate `NO_BRAKING`, `INEFFECTIVE_BRAKING`, `FALSE_BRAKING` giữ policy và nhãn `SUSPECTED`/`SUPPORTED` hiện hành; `SUPPORTED` không là root cause được xác nhận. Chưa có boundary/authority đủ để kết luận dương nguyên nhân ngoài AEB trong mẫu, không suy nguyên nhân ngoài AEB chỉ vì chưa chứng minh được lỗi AEB.
- **Chuỗi evidence:** từng candidate dẫn tới observations, model, ON/OFF, dossier, evidence ủng hộ/trái chiều, điều kiện còn thiếu và phép kiểm. Các giả thuyết cạnh tranh được giữ; câu phổ thông không lấy margin âm làm bằng chứng phanh muộn, không lấy TTC dọc thành thời điểm va chạm 2D, không suy applied control từ command. Reason code chưa có câu riêng vẫn được đưa ra cùng hướng mở chi tiết kỹ thuật, không bị bỏ qua âm thầm.
- **Bốn tham số:** dossier bổ sung `parameter_investigations`: giá trị đọc từ cấu hình thực ghi trong run, nguồn, vai trò, lý do, formula, điều kiện thiếu và phép kiểm. Đây chưa phải baseline được đối chiếu độc lập, domain hay đề xuất giá trị tối ưu; số âm hoặc chuỗi được đánh INVALID, không giả làm số quan sát. Với run 2499 có TTC 1,5 s, delay 0,15 s, max 8 m/s², buildup 20 m/s³; adapter cap 5,69 m/s² đang giới hạn phép tính, không suy tăng max cấu hình sẽ cải thiện đáp ứng.
- **Chỉ số:** giữ `rms_jerk_mps3`, `impact_speed_mps`, `stopping_distance_m`, định nghĩa và null gốc; lời giải thích phân biệt không áp dụng, thiếu và dữ liệu không hợp lệ. Stopping có thể chứa ngoại suy; impact canonical không mặc định là tốc độ xe riêng hoặc là tốc độ recorder trước tiếp xúc.

Nguồn khoa học và derivation giữ theo [Phase 03](2026-11-29-fa-phase03-scientific-comparison.md), [catalog](../../failure-analysis-v3/scientific-audit/02-scientific-reference-catalog.md) và [formula audit](../../failure-analysis-v3/scientific-audit/03-formula-audit.md): REF-01 Yang 2019, REF-08 Euro NCAP và REF-10 Brosowsky 2023. Không dùng paper làm authority để tự đặt ngưỡng hay chứng nhận lỗi; xung đột ID lịch sử T01 giữa travel và timestamp vẫn được ghi nhận, các phép mới dựa trên ngữ nghĩa và pointers cụ thể.

### Explorer và handoff

Explorer giữ scope project/run/attempt/SHA và `context_freshness=UNVERIFIED`. `hypothesis_status=SUSPECTED|INCONCLUSIVE` là bộ lọc dossier đã lưu; khi kết hợp `root_cause`, hai trường phải thuộc **cùng một claim**. Các status dossier này phản ánh trạng thái nguồn cơ chế, không phải xác suất hay xác nhận nguyên nhân. Lọc chỉ theo status có thể khớp report bất thường có claim thiếu type; report hợp lệ do core tạo có type. Không nhận filter CONFIRMED, không đếm no-failure chưa có authority; chưa lọc ma sát do chưa xác minh snapshot lịch sử. Truy vấn MySQL mới chưa chạy thực do môi trường thiếu DB cô lập.

Không thay sealed partitions, approval, policy, domain, canonical aggregates hoặc dispatch. `ParameterHintBuilder` vẫn dùng candidate/claim có sẵn và gates, không dùng `unresolved_command_investigation` để tạo hint. Digest report đổi vì metadata thay đổi; handoff phải bind report/digest tương ứng và kiểm lại gates. Golden18 và consumer unit không thay thế bằng chứng campaign/GP thực địa.

### Sáu mẫu lịch sử, so sánh trước và sau

Đã build riêng source **HEAD `cf6b68fa` trước sửa** từ `git archive` và source mới, chạy cùng các export collection 1032/1033/1034. So sánh trực tiếp sáu report: physical outcome, AEB timeline, model, `data_foundation`, `physics_comparison`, candidate, assessment, paired comparison và ba objective **không đổi**; metadata hypothesis và giải thích là bổ sung. Input là export lịch sử, không phải CARLA mới; trạng thái thiếu contact không chứng minh không xảy ra va chạm. Ký hiệu `—` là không áp dụng hoặc chưa có, không phải 0. Objectives theo thứ tự jerk m/s³ / impact m/s / stopping m.

| Run | Ghi nhận và đánh giá | Phép tính/evidence, giả thuyết và việc cần kiểm tra | Objective |
|---|---|---|---|
| 2498 ON | Phát hiện 2,15 s; chưa thấy decision/command; chưa thấy lỗi được hỗ trợ, outcome contact chưa rõ. | Tại detection: 10,748 m so với 22,329 m model, thiếu 11,581 m có điều kiện. Kiểm vị trí/nguy cơ, requirement và độ đầy đủ quyết định; chưa quy lỗi tham số hay NO_BRAKING. | — / — / — |
| 2510 OFF | Không đánh giá lỗi AEB; chưa thấy contact đủ căn cứ. | Có detection 2,15 s; dùng đối chứng 2498 theo điều kiện khai báo, không có hai contact để tính chênh impact. | — / — / — |
| 2499 ON | Có contact, decision 2,35 s và command core 2,60 s; **nghi ngờ** phanh không hiệu quả, nguyên nhân chưa xác nhận. | Model 17,964 / 22,335 m, thiếu 4,371 m; thời gian decision→command 0,25 s không là toàn bộ trễ vật lý. Bốn tham số để điều tra; cần clock, applied control, đáp ứng và cơ hội trước đó. Cặp OFF cho recorder relative 6,084 so với 13,999 m/s. | 17,68 / 6,067 / 17,518 |
| 2511 OFF | Có contact; 2,35 s là shadow, không là lệnh phanh thực; không gán lỗi AEB. | Đối chiếu 2499 có điều kiện theo context khai báo, không khẳng định quan hệ nhân quả. | — / 13,961 / — |
| 2500 ON | Có decision/command; **nghi ngờ** phanh không cần thiết, nguyên nhân chưa xác nhận; cuối 0,018 m/s, không chứng minh dừng hẳn. | Hình học hậu nghiệm cho mục tiêu dừng ngoài hành lang giả định, không chứng minh thông tin có tại decision. Kiểm dự đoán, tất cả mục tiêu và quy tắc phanh; TTC/delay là hướng kiểm tra, không xác nhận. | 21,621 / — / 16,627 |
| 2512 OFF | Shadow 2,30 s; không đánh giá lỗi AEB, contact chưa rõ. | Đối chứng 2500 theo khai báo; chưa có hai contact hợp lệ để tính chênh impact. | — / — / — |

Ví dụ report phổ thông từ chính output sau sửa:

**2499:** “Nghi ngờ phanh nhưng không đủ hiệu quả. Chưa xác nhận nguyên nhân.” Dữ liệu ghi contact; decision/command core là 2,35/2,6 s. “Tại mốc quyết định, khoảng cách dọc theo hình học lõi là 17,964 m; mô hình ước tính cần 22,335 m để dừng. Theo mô hình, khoảng cách còn thiếu khoảng 4,371 m.” Đây là giả định, chưa chứng minh phanh muộn hoặc thứ tự với contact. ON/OFF có recorder relative 6,084/13,999 m/s, chênh 7,915 m/s; cần kiểm lệnh đã áp dụng, clock, đáp ứng và cơ hội trước đó.

**2498:** “Chưa phát hiện lỗi được hỗ trợ trong phạm vi đánh giá; chưa thể kết luận hệ thống an toàn hoặc hoạt động đúng trong mọi tình huống.” Đã ghi detection ở 2,15 s, chưa thấy decision hợp lệ. Tại detection model cho 10,748 m so với 22,329 m, thiếu 11,581 m có điều kiện; cần kiểm nguy cơ của mục tiêu và độ đầy đủ bản ghi trước khi kết luận có cần phanh.

**2500:** “Nghi ngờ phanh khi không cần thiết. Chưa xác nhận nguyên nhân.” Đã thấy decision/command core; dấu hiệu dựa vào hình học và chuyển động hậu nghiệm của mục tiêu ngoài hành lang giả định, chưa xác định thông tin hệ thống có lúc decision. Cuối run ghi 0,018 m/s; cần kiểm dự đoán lúc decision, nguy cơ từ các mục tiêu khác và policy đã duyệt.

Ví dụ trước/sau cùng collection 1033/run 2499: trước đã có `INEFFECTIVE_BRAKING/SUSPECTED`, model và objective nhưng chưa có `human_explanation`; digest trước `fc817a0fb6bf85ee977849d9c227bfc4c9b84625e4f1493e2a032c61c84c3912`, sau `f9e0332c8be2f143dec8d21d06a2809bd1c1919dd35f6fba068a2839b4cf8211`. Input không bị sửa; digest là của report, không là SHA của producer.

### Kiểm chứng và giới hạn

- Clean build offline từ source cuối: 267 source/140 test source; full Java **1.962 PASS, 26 SKIP, 0 failure/error** trên 1.988 ca. Trong cùng lượt, 13 suite focused về FA/REST/physics/Golden18/consumer có **565 PASS, 1 SKIP** trên 566 ca. Skip gồm 21 ca MySQL chưa bật, 1 collection ngoài repo, 2 authorized exports, 1 S3 endpoint và 1 full Python parity; không tính SKIP là PASS.
- Frontend contract offline: 81/81 PASS bằng Node `--experimental-test-isolation=none`. Fixtures HTTP không xác minh giao diện mới với browser hoặc backend thật.
- Docker engine và CARLA listener `localhost:2000` không khả dụng, không thấy `mysqld` cô lập trong PATH: MySQL filter/DB, campaign/GP và CARLA mới **BLOCKED**; không kết nối DB nhóm. Cần dữ liệu và authority về coverage, requirement, clock, applied control, physical onset, calibration/uncertainty, actuator và cơ hội trước decision để xác minh các nguyên nhân tương ứng. Không tuyên bố đã xác định nguyên nhân hay chứng nhận an toàn.
- Đã đọc `AGENTS.md`, `CLAUDE.md`, README FA, scientific-audit Phase 01 và báo cáo Phase 02/03, analysis-metrics-contract, ADR-040/044/055/067 cùng source và test. Một số mô tả cũ trong AGENTS/contract nói consumer V3 chưa nối; source `FailureAnalysisHandoffService`/`OptimizationService` có consumer, chưa chứng minh deploy/DB nhóm hiện hành.

Source: `DiagnosticReport`, `HypothesisInvestigator`, mới `HumanReadableExplanation`; backend Explorer `FailureAnalysisController`, `FailureAnalysisExplorerRepository`. Test: `Batch03ContextTest`, `M1BPartialEvidenceTest`, `JsonInputIntegrationTest`, `FailureAnalysisRestTest`, `FailureAnalysisDatabaseMysqlTest`. Cập nhật README contract và báo cáo này. Không đổi Module 2, schema, controller AEB, UI hay MOBO.
