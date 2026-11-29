# Kiểm tra lựa chọn nhãn biến thể và dữ liệu baseline

- Xác định nguyên nhân danh sách lựa chọn bị cắt ở các dòng phía dưới; sửa tại màn họ kịch bản, giữ nguyên nhãn và kết quả đã lưu.
- Đối chiếu tạo biến thể, xếp run baseline và đọc dữ liệu phân tích; phân biệt dữ liệu chưa có với run ngoài nhóm xe/bộ mô phỏng.
- Kiểm thử các dòng đầu/cuối, chọn nhãn, phục hồi AUTO, bản cũ chỉ xem và dữ liệu chưa chạy; kiểm tra luồng bằng MySQL/Redis cách ly.
- Không sửa dữ liệu production, không tự gán nhãn an toàn hay chạy CARLA; ghi giới hạn kiểm chứng và tài liệu đã đối chiếu khi hoàn tất.

## Kết quả và bằng chứng

- Danh sách nhãn luôn có đủ `AUTO`, `DANGEROUS`, `SAFE`; menu cũ bị cắt bởi `overflow-hidden` và vùng cuộn bảng. Bộ chọn native tại từng hàng tránh cắt, hỗ trợ bàn phím và bản cũ chỉ xem; không đổi API hay dữ liệu nhãn.
- Với project Meomeo, họ PX3 hiện hành có bốn biến thể, cả bốn đều băng qua; nhãn tự suy nguy hiểm phản ánh quy tắc hiện hành. Bốn run baseline ON CARLA `-xosc16` đã COMPLETED; cả bốn có verdict, telemetry có frames, cờ phân loại và artifact `RESULT_FILE`. Cả bốn có bản ghi lỗi và nguồn `MODULE2_RESULT_DATABASE` của lần chạy hiện tại, với khóa định danh và SHA-256 nội dung/metadata khớp. Chưa có snapshot `analysis_results` hay báo cáo FA V3 gắn với bốn run này tại thời điểm kiểm tra. Chưa xác minh mọi sensor hay chất lượng vật lý. Không sửa production.
- `runFamily` tạo run cho mọi biến thể mà không lọc theo nhãn. Preview dataset v1 chọn một nhóm xe/bộ mô phỏng và mỗi biến thể giữ tối đa một run phù hợp; `NOT_RUN` không chứng minh chưa từng chạy ở nhóm khác. V1 hiển thị nhãn hiện tại, còn `run_config_json` giữ nhãn lúc chạy; không tự chấm lại run cũ. Làm rõ điều này trong hợp đồng chỉ số và UI.
- Lưới kết quả không còn gán cả ô là an toàn khi một biến thể cùng tốc độ/khoảng cách chưa có run phù hợp; lỗi đã ghi nhận vẫn hiện cùng số ca thiếu.
- `MainFlowMysqlTest#familyLabelsRetainEveryVariantThroughBaselineAndAnalysis`: tạo họ 4 biến thể, đổi nhãn, chạy 4 baseline động học, kiểm API phân tích giữ cả 4 và so run/seed/metrics không đổi sau đổi nhãn; MySQL/Redis cách ly, không chạy CARLA.
- `FamilyRiskLabelTest`, `AnalysisDatasetTest`, `ScenarioViewServiceTest`, `RepoDocsTest`: 15 test đạt; `test:scenario-grid`: 2 test đạt. `test:scenario-labels`: kiểm 4 hàng, chọn và trở về AUTO, bàn phím, bản cũ chỉ xem, màn hình rộng/hẹp và ô lưới thiếu dữ liệu bằng API giả lập. Frontend lint, TypeScript và build đạt. Đã chụp ảnh giao diện; chưa đối chiếu Figma.
- Đã triển khai riêng frontend lên `vehicsim.com`, build trỏ `https://api.vehicsim.com`, giữ nguyên backend và DB. `test:scenario-labels` đạt khi mở domain công khai với API giả lập; HTTP trang kịch bản và health API đều 200. Truy vấn lại Meomeo/PX3 sau triển khai vẫn có 4 biến thể và 4 baseline ON COMPLETED. Chưa thao tác nhãn trên tài khoản thật hoặc kiểm lại trên Figma.
- Đã đọc `AGENTS.md`, `CLAUDE.md`, `frontend/AGENTS.md`, hướng dẫn đổi gói và mục 7 quy tắc tên, ADR index, exec plan thành viên 2 (mục 1c/3b), hợp đồng chỉ số và ADR-055. Phần thân cũ của kế hoạch baseline còn nêu `-xosc6`; khối đổi tên và mã hiện hành dùng định danh mới, run thực tế ở trên là `-xosc16`.
