# Phase 05 — Giao diện phân tích lỗi và phát lại

## Bổ sung đối chiếu dự đoán và AEB bật/tắt

- Báo cáo có hai bảng sau diễn biến: dự đoán so với ghi nhận, và đối chứng AEB bật/tắt khi tìm được cặp CARLA duy nhất có nguồn và điều kiện phù hợp. Quãng đường đối chứng là đường đi ngang từ đầu lượt tới khung ngay trước va chạm, suy từ các vị trí liên tục; không phải quãng đường dừng. Hai điểm kết thúc tương ứng hai lượt, không chứng minh nhân quả.
- Dự đoán giao nhau là biến thể giới hạn của phương pháp hộp bao trong Schwarz 2014, áp dụng chuyển động thẳng giữ vận tốc trong 5 giây, hộp xe thẳng trục và mục tiêu xấp xỉ 0,6 m; không mô phỏng phanh sau mốc. Quãng dừng theo P02 là phép riêng với giả định phanh, có nguồn và dẫn xuất trong hồ sơ công thức. Chưa xác minh thứ tự mốc so với va chạm, đồng hồ hoặc tương đương tốc độ 2D/3D nên không xuất sai số trực tiếp; số dừng thực chưa đủ bằng chứng để tính cùng mốc.
- API đối chứng chỉ đọc source DB của đúng attempt, kiểm danh tính, checksum, điều kiện và tính duy nhất; thiếu hoặc mơ hồ thì không ghép. Hiện chưa hỗ trợ ghép Kinematic. Báo cáo cũ cần phân tích lại từ nguồn đã lưu để có dự đoán; không thay report đã ký, objective, schema hoặc logic MOBO.
- Clean Java regression từ source cuối: 1.991 ca, 1.965 PASS, 26 SKIP, không failure/error, bao gồm Golden18 và handoff. Các ca MySQL/external chưa bật không tính là PASS. Mẫu 2499/2511 là export lịch sử; kiểm thử browser dùng HTTP fixture. Chưa kiểm CARLA mới hoặc MySQL thực.
- Frontend cuối: lint, TypeScript, production build và 82/82 unit PASS; bốn suite browser FA và MOBO browser PASS với fixture. Hai lần đầu test phát lại thất bại ở thao tác bấm nhanh trong lúc chạy đồng thời các bộ kiểm thử; lượt chạy riêng đã PASS, chưa xác định chắc nguyên nhân lần thất bại. Bảy suite legacy và hai suite workspace ẩn không chạy.

Ngày 29/11/2026. Kế hoạch và báo cáo duy nhất cho Phase 05. Bắt đầu trên `main-chuvvV1`, HEAD `cf6b68fa8bd6925577a2f123ca3a6b333b7a709a`; giữ nguyên thay đổi Phase 04 chưa commit và stash. Không commit, push, merge, deploy hoặc thay database nhóm.

**Trạng thái:** giao diện và contract đã triển khai; nghiệm thu CARLA/MySQL/MOBO thực địa **BLOCKED**. Đã kiểm bằng output core từ mẫu lịch sử và browser với HTTP fixtures, không coi chúng là run CARLA mới, DB thật hay campaign thật. Chưa thử với người dùng thật nên không tuyên bố đã chứng minh mục tiêu đọc trong 15–30 giây.

## Cách sử dụng và kiến trúc

1. Mở **Xem kết quả → Kết quả & phân tích**, tìm họ theo tên/mã hoặc tìm số phiên bản, mã biến thể, ID lượt chạy; mở họ rồi mở biến thể. ID số được tìm chính xác, mã biến thể và tên/mã họ có thể tìm một phần. Các bộ lọc chính hiển thị ngay; bộ lọc nguyên nhân và trạng thái trong **Tìm kiếm nâng cao** có thể xóa cùng lúc. Danh sách thu gọn, ba chỉ số và giả thuyết ở phần **Chỉ số và nguyên nhân**.
2. Chọn **Phân tích** hoặc **Xem phân tích**. Phần đầu hiển thị kết luận, ba objective và mức chắc chắn; bên dưới phân biệt **Chuyện gì đã xảy ra**, **Công thức tính toán**, **Đối chiếu với lượt tắt AEB**, nguyên nhân cần điều tra và bước tiếp theo. Giá trị chưa có, không áp dụng và không hợp lệ không bị thay thành 0. Phần tham số chỉ nêu cấu hình đã ghi và phép kiểm, không tự đề xuất giá trị tối ưu.
3. Mở **Công thức và bằng chứng kỹ thuật** để xem P02/P04, input và từng pha nếu report có, giả định và các nguồn REF-01/08/10. P02 được ghi là suy diễn động học của project, không phải bản sao phương trình của Yang. T01 trùng ID lịch sử không được dùng để suy semantic. Link KIT là bản PDF trực tiếp; kiểm tra tự động đọc toàn văn bị giới hạn do PDF lớn.
4. Chọn **Xem phát lại**. Cảnh dựng từ telemetry, không phải video; thiếu tọa độ phù hợp thì báo thiếu, không vẽ cảnh giả. Có phát/tạm dừng, kéo thời gian, lùi/tiến khung, tốc độ và về đầu. Sự kiện chưa xác minh chỉ hiển thị; sự kiện báo cáo chỉ được nhảy nếu `playback-link` xác nhận mapping chính xác và source/projection được kiểm lại ngay trước thao tác. AEB OFF được ghi là tín hiệu tính thử, không biến thành lệnh phanh thực. Có nút trở lại đúng report V3.
5. Phần **Bước tiếp theo** phân biệt kết quả phân tích với điều kiện bàn giao; handoff bị chặn hiển thị lý do và đường chuẩn bị, chỉ mở MOBO khi backend cho phép và có digest. Không thay policy/gates, partition hoặc objective.

`FailureAnalysisScenarioExplorer` dùng API hiện có và giữ project scope. Backend repository được sửa tối thiểu để tìm `version_no` hoặc mã `code-NNN` trên họ/variant/run; kiểm thử MySQL tương ứng được bổ sung. `FailureAnalysisV3Report` dùng `human_explanation` cho câu phổ thông, `physics_comparison` cho screen/giới hạn, `data_foundation` cho semantic và provenance, cùng dossier/evidence cho tham số và căn cứ. Hai mốc khác đồng hồ không được ghép thành timeline chính xác; model dừng một chiều không phải dự báo va chạm 2D. Report cũ vẫn đọc được và báo thiếu metadata; người có quyền có thể phân tích lại từ producer JSON đã lưu trong DB, không upload lại. Report bị phân tích lại không ghi đè digest báo cáo cũ.

## Sáu mẫu lịch sử

Chạy `OfflineDiagnosticAnalysis` từ bản biên dịch sạch trên ba collection 1032/1033/1034 và render sáu report sinh ra. Đây là output offline từ export lịch sử, không phải CARLA hay database đang chạy. Browser với fixture envelope đã kiểm thêm 2499/2511; bốn report còn lại được kiểm bằng render component.

| Lượt | Kiểm tra nội dung |
|---|---|
| 2499 ON | Có tiếp xúc; nghi ngờ phanh không đủ hiệu quả, chưa xác nhận nguyên nhân. Decision/command core 2,35/2,60 s; model 17,964 so với 22,335 m, thiếu 4,371 m có điều kiện; recorder ON/OFF 6,084/13,999, chênh 7,915 m/s không chứng minh nhân quả. Objective 17,68 / 6,067 / 17,518. |
| 2498 ON | Có phát hiện; chưa ghi nhận quyết định/lệnh; chưa phát hiện lỗi được hỗ trợ, không suy NO_BRAKING hay an toàn. |
| 2500 ON | Nghi ngờ phanh khi không cần thiết; cần đối chiếu hình học hậu nghiệm và nguy cơ tại decision; tốc độ cuối nhỏ không chứng minh đã dừng hẳn. |
| 2510, 2511, 2512 OFF | Hiển thị AEB tắt, không trình bày lệnh phanh AEB thực; objective không áp dụng không đổi thành 0. |

## Kiểm chứng

| Kiểm tra | Kết quả và giới hạn |
|---|---|
| Java clean build + full regression, output tách biệt | 1.988 ca: 1.962 PASS, 26 SKIP, 0 failure/error. 21 ca MySQL cần DB cô lập; năm ca còn lại cần collection/exports, S3 hoặc parity grid ngoài repo. Test MySQL search mới chưa chạy thật. |
| Frontend unit | 82/82 PASS; kiểm thêm sáu report core offline qua `FA_PHASE05_REPORTS`. |
| Browser | Bộ `npm run test:analysis -- --browser` PASS: sáu suite hiện hành gồm overview, playback, workflow, results, V3 và DB-input; kiểm responsive, điều hướng, mapping và lỗi nguồn bằng HTTP/storage fixtures trên dev server. Browser V3 với hai output core offline và browser playback cũng PASS trên bản production build; V3 được chạy lại sau thay đổi cuối. Bảy browser suite cũ không chạy vì điều khiển tương ứng đã bị bỏ khỏi UI; không tính là PASS. Không phải backend/MySQL/CARLA. |
| MOBO browser | PASS fixture: context, partition/domain, digest và trường hợp chặn, không chứng minh campaign/GP thực. |
| Lint/typecheck/build | `npm run lint`, `npx tsc --noEmit --incremental false`, `npm run build`: PASS. |
| CARLA/MySQL và backend thật | BLOCKED: không có listener CARLA tại `127.0.0.1:2000`, Docker engine không khả dụng; không trỏ test tới DB nhóm. Chưa xác minh producer → DB → FA → playback → handoff → campaign trên môi trường thật. |

Browser dùng đăng nhập fixture, không xác minh đăng nhập backend thật. Chưa có Figma để đối chiếu. Ảnh chụp từ browser thật với HTTP fixture chỉ lưu local trong `data/` bị gitignore: [danh sách](../../../data/codex-phase05-20261129-evidence/explorer.png), [báo cáo mẫu 2499](../../../data/codex-phase05-20261129-evidence/report-sample-2499.png), [công thức](../../../data/codex-phase05-20261129-evidence/formula.png), [playback mobile](../../../data/codex-phase05-20261129-evidence/playback-mobile.png). Báo cáo 2499 dùng output core offline, envelope/telemetry là fixture; không là evidence CARLA hay MySQL live. Những ảnh này không được Git theo dõi.

## Checklist nghiệm thu thực địa

- [ ] Với môi trường cô lập đã được nhóm cung cấp, chạy CARLA thật qua luồng dự án; xác minh run hoàn tất và original result bytes/SHA được persist theo project/run/attempt, không dùng upload hay filesystem thay DB.
- [ ] Phân tích từ nguồn DB; so sánh ID, revision, SHA và ba objective với result producer. Kiểm tra report cũ, source bị đổi và retry.
- [ ] Mở report/playback với đúng project và attempt; kiểm `GET /api/v1/vehicsim/analysis/v3/reports/{id}/playback-link`, mapping hợp lệ/sai attempt/nguồn đổi, và điều hướng hai chiều.
- [ ] Rà soát context, quality policy, approved domain, sealed partitions và digest. Nếu backend cho dispatch, tạo campaign và đối chiếu nguồn dữ liệu GP; nếu bị chặn, ghi nguyên lý do, không bypass.
- [ ] Thử trực tiếp với người dùng ở desktop và viewport nhỏ, đối chiếu Figma nếu được cung cấp; không xem fixture là xác nhận usability thực tế.

Đã đọc root/frontend `AGENTS.md`, `CLAUDE.md`, README FA, bộ scientific-audit, Phase 02–04, contract chỉ số, ADR-040/044/055/067 và source liên quan. Một số tài liệu cũ ghi consumer V3 chưa nối, trong khi source có consumer; trạng thái triển khai thật chưa được xác minh.

Source Phase 05: `FailureAnalysisScenarioExplorer`, `FailureAnalysisV3`, `FailureAnalysisV3Report`, `AnalysisPlaybackScene`, `AnalysisPlaybackTimeline`, `playbackPresentation`, trang playback, service client `failureAnalysisV3`, backend `FailureAnalysisExplorerRepository`; mở rộng các test frontend analysis và `FailureAnalysisDatabaseMysqlTest`. Các thay đổi Phase 04, README và tài liệu của người dùng được giữ nguyên. Không sửa producer, schema, AEB controller, thuật toán MOBO hay canonical objectives.

## Cập nhật tối giản giao diện theo phản hồi người dùng

- Báo cáo tập trung vào nhận định, ba chỉ số, mốc đã ghi nhận và phép so sánh khoảng cách cùng mốc. Khoảng cách từ vị trí là giá trị suy ra; quãng dừng là phép tính có giả định. Chưa có dự báo va chạm 2D hợp lệ thì không tạo thời điểm dự đoán. Các mốc khác đồng hồ không được lấy hiệu. Cặp bật/tắt chỉ hiển thị khi điều kiện ghép phù hợp; AEB tắt không bị quy lỗi.
- Bỏ các khối tham số cần điều tra, danh sách dữ liệu thiếu, công thức, đường dẫn kỹ thuật và bàn giao khỏi giao diện FA. Không mount hai khối nguồn/lịch sử hoặc gửi request của chúng. Liên kết cũ `view=dataset` cũng không còn mở màn tạo tập; dữ liệu, API và màn nhận tập của MOBO được giữ. Vì vậy hiện không còn cách tạo tập bàn giao qua giao diện FA.
- Phân tích một lượt mở trực tiếp đúng báo cáo; kiểm định danh lượt trước điều hướng và chặn bấm lặp. Tập nhiều lượt hoặc kết quả bị chặn vẫn cần chọn/kiểm tra trạng thái. Playback rút gọn, giữ phân biệt AEB tắt và chỉ nhảy tới mốc đã đối chiếu.
- Đã đọc AGENTS gốc/frontend, CLAUDE, contract chỉ số, ADR-055 và hồ sơ Phase 02–05; một số mô tả cũ về consumer V3 trong AGENTS không phản ánh source hiện hành. Không thay backend, producer, schema, công thức, objective hoặc policy. Các kiểm thử browser dùng fixture HTTP; các collection lịch sử không phải CARLA mới.
- Kiểm thử cập nhật: frontend lint, TypeScript, production build, 82/82 unit và bốn suite browser hiện hành PASS; hai suite overview/workflow của workspace đã ẩn không chạy, cùng bảy suite legacy đã ghi ở trên. Browser MOBO PASS với tập V2/V3 đã có; không kiểm được tạo context/tập qua workspace đã ẩn. Render sáu report tạo lại từ ba collection lịch sử khớp các giá trị 2499 và không quy lỗi cho AEB OFF. Không kiểm CARLA hoặc MySQL live trong lượt này.
