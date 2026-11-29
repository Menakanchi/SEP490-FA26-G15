# 08 — Audit tích hợp Module 2 → DB → FA → MOBO

Phạm vi: đọc source/schema/tests và một sample repository ngày 29/11/2026.
Không sửa source, không kết nối/sửa DB nhóm, không chạy CARLA/HTTP/MySQL trong
đợt này. Các trạng thái VERIFIED_CORRECT là kiểm tra **nhánh code/contract tĩnh**,
không phải kết quả triển khai thực địa hay chứng nhận an toàn. Lịch sử
`docs/LOGIC_AUDIT_REPORT.md` có bằng chứng integration Java kinematic trong môi
trường cô lập, không chứng minh CARLA mới hoặc DB nhóm hiện tại.

## Luồng đang có

```mermaid
flowchart LR
  CARLA[CARLA / worker] --> WR[Module 2: result + dataset writer]
  WR -->|bytes cuối + attempt| DB[(fa_json_sources + simulation_runs)]
  DB --> AD[FA DB adapter: identity + SHA]
  AD --> FA[FA V3: report + evidence]
  FA --> STORE[(fa_json_executions / reports / handoffs)]
  SELECT[(analysis_results: selection / reviewed context)] --> FA
  STORE --> GATE[MOBO: handoff + authority + replay]
  SELECT --> GATE
  GATE --> COHORT[Optimization partition + frozen config]
  COHORT --> TRIAL[Candidate runs + aggregate]
  TRIAL --> GP[3 GP / proposal]
  GATE --> HOLDOUT[Verification partition → regression]
```

Ngoài luồng DB chính còn có intake upload/offline và luồng dataset V2; tồn tại
endpoint tương thích không có nghĩa luồng tích hợp yêu cầu người dùng upload.
Không khẳng định mọi màn FA dùng V3: trang kết quả V2 và báo cáo V3 khác contract.

| Điểm nối / finding | Bằng chứng và giới hạn | Đánh giá / ưu tiên |
|---|---|---|
| Module 2 → nguồn gốc JSON | `RunService.prepareCarlaResult:756-760` lấy bytes sau writer; `persist:1663-1695` gọi `persistProducerResult`, cùng transaction với metrics/trạng thái. Lỗi persist làm rollback, run không được tuyên bố hoàn tất. Producer có thể đọc file lúc hoàn tất; FA tích hợp không dùng file làm nguồn thay DB. | VERIFIED_CORRECT / HIGH trên source; chưa kiểm đường worker CARLA thật và size thực tế. |
| Quá tải | `FailureAnalysisService.ingest:114-116` loại producer khỏi hai slot FA tương tác; interactive vẫn `tryAcquire` trả 429. Không lấy concurrency test lịch sử làm test mới. | VERIFIED_CORRECT / HIGH trên nhánh code; chưa đo concurrency production. |
| Bảo toàn bytes và scope | `FailureAnalysisJson.producerResultKey` hash project:run:attempt; `FailureAnalysisService:75-95,118-153`, `FailureAnalysisStore` lưu/kiểm SHA, provenance và chống ghi đè bytes khác. `01_schema.sql:964-1045` lưu payload/metadata và ràng buộc project/FK. | VERIFIED_CORRECT / HIGH trên source; DB nhóm chưa xác minh migration/tính hiện diện. |
| Source thiếu hoặc cũ | `FailureAnalysisDatabaseAdapter:222-254` đọc `producerResult` của attempt hiện hành, thiếu `DB_RESULT_NOT_PERSISTED`, không tự tìm file/tạo lại JSON; identity, revision và config được kiểm tại adapter/context. | VERIFIED_CORRECT / HIGH cho cách fail-closed; run cũ có thể cần producer source thật. |
| FA → Diagnostic Report | `FailureAnalysisService.analyze:204-340` parse bytes source, diagnose theo member, lưu report gắn project/source/execution, source hash, context digest; nguồn bị lỗi tạo trạng thái blocked/partial, không âm thầm giảm population. | VERIFIED_CORRECT / HIGH về thiết kế persistence; chưa chạy reload DB độc lập đợt này. |
| Handoff không context | `FailureAnalysisService:282-315` tạo diagnostic handoff với status `DIAGNOSTIC_ONLY`/`BLOCKED`, `dispatch_allowed=false`; schema/digest không cấp quyền chạy. | VERIFIED_CORRECT / HIGH; không nhầm handoff tồn tại với được phép dispatch. |
| Reviewed context/domain | `FailureAnalysisHandoffService:59-118` lưu review vào `analysis_results`, kiểm digest, selection, baseline parameters, catalog, member revision; `FailureAnalysisHandoffAdapter` tạo quality/domain references từ review. Không suy ra physical calibration/clock approval. | PARTIALLY_CORRECT / HIGH: có runtime authority, chưa chứng minh từng policy/data thực tế được duyệt trong môi trường nhóm. |
| Handoff → campaign | `FailureAnalysisHandoffService.campaign:142-176` kiểm READY, dispatch, context, content digest, readiness và replay; `OptimizationService:443-457,625-636,1286-1346` ghim `handoff_ref`, scope, partition và checksum. | VERIFIED_CORRECT / HIGH trên code; chưa chứng minh production có handoff READY và campaign thực. |
| Tập tối ưu → GP | `OptimizationService:821-850,918-944,1067-1073,1133-1159` chạy candidate trên optimization partition; xác thực candidate identity và aggregate trước khi history `COMPLETED` vào propose; `MoboEngine:151` ba GP. FA partition không phải toàn bộ vectors objective được bơm thẳng vào GP; GP fit lịch sử trial candidate. | VERIFIED_CORRECT / HIGH về route có handoff; không nhầm baseline sample hay holdout với GP training target. |
| Holdout → regression | `OptimizationService:1313-1317,2666-2690` chặn trùng variant holdout/training V3, giữ validation partition và provenance cho regression. | VERIFIED_CORRECT / HIGH theo code; chưa kiểm execution thật/restart trong đợt này. |
| Canonical objectives | `AnalysisMetrics:9-57` giữ `adr040-stored-aggregation/1`: RMS jerk m/s³, relative impact m/s theo profile, stopping m. Noncollision được aggregate impact=0 theo policy; OFF/control và giá trị thiếu không trở thành phép đo vật lý 0. | PARTIALLY_CORRECT / HIGH: semantic cần phân biệt profile cũ, số canonical, observed trace và modeled stop tail. |
| DB/source size | `FailureAnalysisJson`/README: từng producer 1 MiB, collection 2 MiB/16 thành viên; resource lớn bị từ chối không cắt ngầm. | PARTIALLY_CORRECT / MEDIUM: chưa khảo sát phân bố kích thước CARLA production; quá hạn mức có thể chặn persist. |

## Ba objective và các nhầm lẫn cần tránh

1. `rms_jerk_mps3` là canonical producer/ADR, profile CARLA mới có lọc và cửa
   sổ riêng. Jerk GT/IMU raw phục vụ chẩn đoán không thay thế target optimizer.
2. `impact_speed_mps` của profile hiện hành là vận tốc tương đối; lịch sử có
   profile ego. `dataset.collisions.events[].relative_speed_before_ms` là tick
   trước va chạm; không gọi chênh lệch so với core tick là lỗi dự đoán.
3. `stopping_distance_m` là quãng pha phanh cộng đuôi ngoại suy khi kết thúc
   còn vận tốc (`Simulator.java:275-306`). Đây không luôn là quãng đo đến dừng
   hẳn; giữ target hiện hữu, hiển thị minh bạch, đề xuất policy thay đổi bằng ADR
   riêng nếu nhóm muốn định nghĩa objective khác.

## Test và điều chưa được chứng minh

- Có các test `FailureAnalysisDatabaseAdapterTest`, `FailureAnalysisDatabaseMysqlTest`,
  `FailureAnalysisMysqlTest`, `CarlaResultSubmissionTest`, `MainFlowMysqlTest`,
  `MoboHandoffBuilderTest`; chúng là bằng chứng **test tồn tại**, không phải
  test đã chạy trong lượt audit này. Test MySQL có điều kiện cấu hình DB cô lập.
- MISSING / HIGH: chưa có evidence mới đối chiếu bytes của một run CARLA mới →
  DB → FA report → approved handoff → campaign/GP; cần hash và kiểm identity
  độc lập từng checkpoint, không dùng sample giả tuyên bố thông suốt.
- DATA_UNAVAILABLE / HIGH: chưa xác minh DB production đã có migrations, source,
  context/quality review, domain hoặc matching revision. Không đọc `.env`/DB nhóm
  để suy đoán; thực hiện trên bản sao/instance được phép và không chỉnh data.
- DATA_UNAVAILABLE / HIGH: không có chứng nhận clock alignment, writer/control
  provenance, calibration domain và full-body geometry chỉ từ hash JSON; những
  claim vật lý liên quan phải giữ conditional/unknown.
- MEDIUM: kiểm retry, duplicate, timeout, restart và giới hạn kích thước trên
  môi trường cô lập; kiểm DB/transaction/consumer bằng test hiện có trước khi
  xây thêm, ghi rõ test nào skip.

## Hướng Phase sau — không sửa Module 2/MOBO trong Phase 01

Tái sử dụng DB adapter, immutable resource và guard; bổ sung diễn giải nguồn,
clock, input và uncertainty trong FA khi được giao Phase 02 trở đi. Bằng chứng
E2E phải cho thấy ID/attempt/revision/checksum trước và sau từng bước, ba
objective + definition/version và partition fit/holdout. Mỗi cảnh báo hoặc
thiếu authority cần hiển thị lý do rõ, không bật cờ để ép dispatch.
