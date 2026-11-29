# 01 — Kiến trúc Failure Analysis hiện tại và đích

Audit source working tree `main-chuvvV1`, HEAD `639db389`, ngày 29/11/2026. Phase 01 chỉ đọc và lập tài liệu. Các nhãn phản ánh bằng chứng cụ thể, không có nghĩa toàn bộ luồng CARLA thực địa đã chạy. Chi tiết và điều kiện tái kiểm ở [08](08-integration-audit.md).

## Luồng hiện tại

```mermaid
flowchart LR
    U[Người dùng] --> W[Chọn kịch bản / chạy]
    W --> R[RunService và worker]
    R --> C[CARLA / simulator theo cấu hình]
    C --> J[result.json]
    J --> P[Module 2 kiểm tra và lưu producer bytes]
    P --> DB[(DB: fa_json_sources và simulation_runs)]
    DB --> A[FailureAnalysisDatabaseAdapter]
    A --> F[RestJsonAnalysis / FA core]
    F --> Q[Diagnostic report, evidence, objectives]
    Q --> S[(DB: execution / report / handoff)]
    S --> H[Kiểm context, selection, quality, domain]
    H --> M[Campaign MOBO / GP]
    M --> V[Candidate và regression]
    DB --> X[AnalysisViewService: projection telemetry]
    X --> Y[Playback dựng cảnh từ telemetry]
    Q --> UI[Xem phân tích V3]
```

Các mũi tên là đường đi trong source, không khẳng định môi trường hiện tại đã có CARLA hay DB thật. Worker được phép đọc file do chính Module 2 tạo để lưu vào DB; **FA trong luồng tích hợp lấy producer source đã persist từ DB**, không tự tìm file để thay thế. API upload riêng vẫn tồn tại cho luồng độc lập; sự tồn tại của nó không chứng minh tích hợp bắt người dùng upload.

| Phát hiện | Nhãn / ưu tiên | Bằng chứng và phạm vi |
|---|---|---|
| Module 2 → JSON → DB | VERIFIED_CORRECT / HIGH | `RunService.runWorkerProcess`, `persist`; `FailureAnalysisService.persistProducerResult`, `producerResult`: có đường ghi/đọc producer bytes. Phân biệt cấu hình CARLA với Java kinematic; source không chứng minh một lượt CARLA mới thành công. |
| FA lấy đúng producer source | VERIFIED_CORRECT / HIGH | `FailureAnalysisDatabaseAdapter.read`, `snapshot`, `analyze`: scope project/run, attempt và digest, báo `DB_RESULT_NOT_PERSISTED` khi không có. Kiểm thêm identity/member ở adapter. Không suy đoán run lịch sử đã được backfill. |
| Intake, xử lý, persist, đọc lại | VERIFIED_CORRECT / HIGH | `FailureAnalysisController` có database run/collection executions và endpoint lấy report/handoff; `FailureAnalysisService` và `FailureAnalysisStore` xử lý persistence. Kiểm tình trạng runtime thực tế riêng theo [08](08-integration-audit.md). |
| Handoff tới MOBO | PARTIALLY_CORRECT / HIGH | Có `FailureAnalysisHandoffService`, `FailureAnalysisHandoffAdapter`, `MoboHandoffBuilder`, `OptimizationService`; có review/domain/cohort và consumer. Không coi handoff tồn tại là bằng chứng GP đã dùng đúng dữ liệu trên DB nhóm; vẫn phải kiểm cả gate, provenance và candidate run. |
| Dữ liệu phát lại so với report | PARTIALLY_CORRECT / HIGH | `AnalysisViewService` đọc projection `simulation_runs.telemetry_json` để dựng playback; FA đọc original JSON DB. Cùng run không tự chứng minh hai nguồn, timestamp và event đồng bộ; cần kiểm linkage/version và clock. |
| Objective canonical | VERIFIED_CORRECT / HIGH | `CanonicalObjectiveReader`, `AnalysisMetrics`, `ObjectiveExplainer`: giữ ba objective theo định nghĩa project. `stopping_distance_m` có thể gồm phần ngoại suy, không được diễn giải luôn là xe đã thực sự dừng trong CARLA. Xem [06](06-carla-physics-comparison.md). |
| Mô hình và chẩn đoán | PARTIALLY_CORRECT / HIGH | `DiagnosticReport`, `StoppingModel`, `AvoidabilityAnalyzer`, `DiagnosisPolicy`: sàng lọc có điều kiện, phân loại và nêu thiếu evidence; chưa phải mô hình chứng nhận tránh va chạm 2D hoặc kết luận nhân quả mọi run. |

## Năm tầng kiến trúc đích và khoảng cách

1. **Quan sát**: lưu nguồn và phân biệt sự kiện gốc, sự kiện được suy ra và nguồn đồng hồ; mô tả AEB OFF rõ ràng. Hiện đã có frames/timeline, nhưng không phải mọi trace, calibration và clock đều khả dụng ([04](04-data-availability-matrix.md)).
2. **Mô hình khoa học**: tái dùng phép tính đã kiểm và ghi giả định, input, đơn vị, nguồn, giới hạn. TTC dọc và stopping screen không phải chứng nhận va chạm người đi bộ 2D ([03](03-formula-audit.md)).
3. **Đối chiếu**: chỉ so sánh cùng đại lượng và mốc, nguồn, hệ tọa độ, khoảng quan sát; thiếu điều kiện thì giải thích lý do. Mô hình chưa tự cho timestamp va chạm thực tế ([06](06-carla-physics-comparison.md)).
4. **Chẩn đoán**: trình bày tình huống, ba nhóm lỗi và evidence; phân biệt nghi ngờ, được hỗ trợ, xác nhận và không thể áp dụng. Va chạm không tự chứng minh lỗi AEB; cũng không được suy xe hoạt động đúng chỉ vì không thể tránh ở thời điểm quyết định ([05](05-failure-diagnosis-audit.md)).
5. **Objectives và bàn giao**: giữ định nghĩa, dữ liệu, partition và gates hiện hành. Không thay số trong objective canonical bằng kết quả mô hình mới, không tự cấp approval hay thay nhiệm vụ MOBO ([08](08-integration-audit.md)).

## Quy ước đọc báo cáo

`VERIFIED_CORRECT` nghĩa là phần cụ thể đã được đối chiếu trong phạm vi nêu; không đồng nghĩa chứng thực mọi điều kiện thực địa. `PARTIALLY_CORRECT`, `INCORRECT`, `MISSING`, `SOURCE_UNVERIFIED`, `DATA_UNAVAILABLE`, `NOT_APPLICABLE` chỉ rõ hạn chế. `CRITICAL/HIGH/MEDIUM/LOW` là ưu tiên đề xuất, không phải tuyên bố rủi ro an toàn đã định lượng. Kết quả chạy test và quan sát dữ liệu mẫu được ghi tại tài liệu liên quan; dữ liệu lịch sử không chứng minh runtime hiện tại hay CARLA thật mới.

## Kiểm thử đã chạy trong Phase 01

Lệnh `mvnw.cmd -o -B -Dtest=PhysicsFormulaTest,EvidenceAndAvoidabilityTest,RestJsonAnalysisTest,AnalysisApiContractTest test` hoàn tất **74 test, 0 lỗi, 0 skip** (lần lượt 45, 24, 1, 4). Maven báo các class đã có trong `target` là up-to-date, nên đây là kết quả test với output build hiện có, không phải chứng minh rebuild cô lập từ source. Một số test dùng môi trường/đối tượng kiểm thử; không chứng minh CARLA thật, DB nhóm, calibration hoặc E2E production. Audit này không thay source/test hoặc expected result.
