# Audit UI/UX và ngôn ngữ Failure Analysis

Audit tĩnh trên working tree 29/11/2026, không sửa UI, không chạy browser hoặc kiểm thử với người dùng. Các câu ví dụ dưới đây là **đề xuất giao diện**, không phải kết quả CARLA hay kết luận của run thật. Mức ưu tiên đánh giá nguy cơ gây hiểu sai, không phải điểm kiểm thử khả dụng. Cần giữ nguyên dữ liệu chuyên môn, API và gate; thay cách trình bày không được nâng độ chắc chắn của kết luận.

## Đường đi hiện có

`/analysis/failures` mở dashboard → `FailureAnalysisV3` → `FailureAnalysisScenarioExplorer`. Tìm tên/mã ở cấp họ; mở họ sẽ có biến thể, từng run và tìm nâng cao theo mode, phân loại, loại lỗi, giả thuyết, kết quả, thời tiết, ID, tốc độ, khoảng cách ([FailureAnalysisScenarioExplorer.tsx:102](../../../frontend/src/components/analysis/FailureAnalysisScenarioExplorer.tsx#L102)). Nhấn “Phân tích” kiểm nguồn run trong DB trước khi gửi phân tích ([dòng 81](../../../frontend/src/components/analysis/FailureAnalysisScenarioExplorer.tsx#L81)); “Xem phân tích” dùng execution/report đã có, “Xem phát lại” dùng run ID ([dòng 130–132](../../../frontend/src/components/analysis/FailureAnalysisScenarioExplorer.tsx#L130)). Hai cụm nguồn/lịch sử được ẩn theo yêu cầu trước ([FailureAnalysisV3.tsx:45](../../../frontend/src/components/analysis/FailureAnalysisV3.tsx#L45)).

`Xem phân tích` mở báo cáo V3 trong danh sách qua `fa_execution`/`fa_report`; playback lại có nút “Xem phân tích run” tới trang chi tiết run ([FailureAnalysisV3.tsx:65](../../../frontend/src/components/analysis/FailureAnalysisV3.tsx#L65), [playback/page.tsx:168](../../../frontend/src/app/analysis/failures/%5BrunId%5D/playback/page.tsx#L168)). Trang chi tiết run kết hợp inspection V2 với báo cáo V3 nếu có, và không gọi V3 cho OFF ([page.tsx:46](../../../frontend/src/app/analysis/failures/%5BrunId%5D/page.tsx#L46)). Đây là hai màn khác nhau, có thể làm người dùng tưởng cả hai nút mở cùng một báo cáo; không được gọi dữ liệu V2 là V3.

## Phát hiện

| Vấn đề | Trạng thái / ưu tiên | Bằng chứng và tác động |
|---|---|---|
| Danh sách nhiều cột cùng lúc | PARTIALLY_CORRECT / MEDIUM | Bảng run 10 cột, min-width 1250px gồm nguồn, phân loại, giả thuyết, ba objectives và hai nút ([explorer:128](../../../frontend/src/components/analysis/FailureAnalysisScenarioExplorer.tsx#L128)). Có cuộn ngang và nhóm biến thể, nhưng người dùng phải hiểu nhiều khái niệm trước khi chọn run. Không kết luận hỏng responsive chỉ từ đọc code. |
| Bộ lọc phân loại cần rõ trạng thái | PARTIALLY_CORRECT / HIGH | UI chỉ đưa lựa chọn backend có thể hỗ trợ, loại `CONFIRMED`/`NO_SUPPORTED_FAILURE` khỏi lọc ([explorer:102](../../../frontend/src/components/analysis/FailureAnalysisScenarioExplorer.tsx#L102)); backend hiện không cấp currentness để thống kê kết luận được hỗ trợ. Các cột “Lỗi AEB”, “Chưa có lỗi được hỗ trợ” dễ tạo kỳ vọng đây là số đã xác nhận; nên hiển thị trạng thái không khả dụng thay vì tự quy thành 0. |
| Báo cáo có phân biệt triệu chứng và nguyên nhân | VERIFIED_CORRECT / HIGH | Tách dấu hiệu nghi ngờ/hỗ trợ và thông báo nguyên nhân chưa xác nhận ([FailureAnalysisV3Report.tsx:43](../../../frontend/src/components/analysis/FailureAnalysisV3Report.tsx#L43), [dòng 79](../../../frontend/src/components/analysis/FailureAnalysisV3Report.tsx#L79)); cần giữ khi làm gọn. |
| Mô hình và số quan sát chưa thành câu chuyện | PARTIALLY_CORRECT / HIGH | Báo cáo có mục diễn biến và sàng lọc dừng 1D, nhưng người đọc phải tự liên kết; số cùng hàng chưa chứng minh có thể so sánh. Giao diện kiểm clock/frame trước phương trình chênh lệch và nói rõ phép tính có điều kiện, không chứng minh tránh va chạm 2D ([report:19](../../../frontend/src/components/analysis/FailureAnalysisV3Report.tsx#L19), [report:67](../../../frontend/src/components/analysis/FailureAnalysisV3Report.tsx#L67)). Không diễn giải margin âm thành “đã phanh muộn” khi chưa có cơ hội và bằng chứng trước đó. |
| Thiếu giải thích tác động của từng dữ liệu thiếu | PARTIALLY_CORRECT / HIGH | UI hiển thị tối đa bốn mục đầu rồi cho mở rộng; `missingEvidencePresentation` bỏ những reason code chưa được map, giữ chúng trong báo cáo gốc ([failureAnalysisV3Data.ts:77](../../../frontend/src/components/analysis/failureAnalysisV3Data.ts#L77), [report:85](../../../frontend/src/components/analysis/FailureAnalysisV3Report.tsx#L85)). Danh sách như “Độ bất định hình học đã được xác thực” không nói cần nó để kết luận điều gì. Không nói tất cả nguyên nhân thiếu đều đã được giải thích. |
| Thuật ngữ quan sát và tính toán | PARTIALLY_CORRECT / MEDIUM | “RMS Jerk”, “có điều kiện”, “sàng lọc dừng”, “mốc giới hạn”, “ego”, “target Y”, “TTC ground truth” khó cho người mới; `quãng dừng` gốc có thể gồm ngoại suy ([failureAnalysisV3Data.ts:58](../../../frontend/src/components/analysis/failureAnalysisV3Data.ts#L58), [AnalysisPlaybackScene.tsx:40](../../../frontend/src/components/analysis/AnalysisPlaybackScene.tsx#L40)). Đơn vị và nguồn vẫn cần giữ ở phần chuyên môn. |
| Playback không phải video CARLA | VERIFIED_CORRECT / HIGH | UI nói rõ cảnh dựng từ tọa độ API, camera/RGB/LiDAR chưa đồng bộ; hiển thị OFF/shadow riêng ([playback/page.tsx:187](../../../frontend/src/app/analysis/failures/%5BrunId%5D/playback/page.tsx#L187), [AnalysisPlaybackScene.tsx:23](../../../frontend/src/components/analysis/AnalysisPlaybackScene.tsx#L23), [playbackPresentation.ts:18](../../../frontend/src/components/analysis/playbackPresentation.ts#L18)). Nên chuyển giải thích này lên gần tên màn và không gọi là hình camera thực. |
| Mốc phát lại và mốc report | PARTIALLY_CORRECT / HIGH | Timeline dùng sự kiện playback có timestamp hợp lệ, giữ frame trước khi không có khung đúng và cảnh báo ([AnalysisPlaybackTimeline.tsx:41](../../../frontend/src/components/analysis/AnalysisPlaybackTimeline.tsx#L41)); report có core/recorder clock riêng ([report:19](../../../frontend/src/components/analysis/FailureAnalysisV3Report.tsx#L19)). Hiện liên kết mở run, không thấy hợp đồng đồng bộ từng mốc evidence report sang playback; chưa chứng minh clock/identity đủ để dùng một timestamp report nhảy đến frame tương ứng. |
| Trạng thái AEB OFF | VERIFIED_CORRECT / HIGH | Playback ưu tiên collision/stopped, sau đó `AEB TẮT`; event decision có nhãn shadow, không khẳng định OFF ra quyết định thực ([playbackPresentation.ts:58](../../../frontend/src/components/analysis/playbackPresentation.ts#L58)). Không đổi thành dấu hiệu lỗi. |
| Handoff sang MOBO | PARTIALLY_CORRECT / HIGH | `Handoff` chỉ hiện tiếp tục khi `dispatch_allowed` và digest có giá trị, còn lại hướng chuẩn bị và rà soát ([FailureAnalysisV3.tsx:83](../../../frontend/src/components/analysis/FailureAnalysisV3.tsx#L83)). “Chưa đủ điều kiện” chưa nói cụ thể vướng điều kiện nào; không tự bật dispatch hay lược bỏ quality gate. |

## Từ khó hiểu và cách diễn đạt đề xuất

Chỉ sử dụng lời giải thích khi bằng chứng tương ứng có mặt; “chưa ghi nhận” khác “không xảy ra”.

| Hiện tại | Câu đề xuất ở tầng phổ thông | Điều kiện/cảnh báo |
|---|---|---|
| “RMS Jerk” | “Độ giật khi phanh” | Mô tả là chỉ số tổng hợp theo cửa sổ/lọc của hệ thống; giữ giá trị gốc, m/s³ và phương pháp trong phần chuyên môn. |
| “TTC nhận thức” | “Thời gian dự tính còn lại theo cảm nhận của hệ thống” | Phải chỉ rõ dự tính tại thời điểm đang xem, không phải chắc chắn sẽ va chạm sau đúng số giây đó. |
| “TTC ground truth” | “Thời gian dự tính từ trạng thái mô phỏng” | Không gọi phép đo ngoài đời; vẫn là TTC dưới giả định mô hình, khác TTC của cảm biến. |
| “Mốc giới hạn theo phép sàng lọc dừng” | “Mốc tính thử để xe có thể dừng theo mô hình” | Kèm cảnh báo chỉ là ước lượng 1D, không chứng minh an toàn 2D hoặc quyết định muộn. |
| “có điều kiện” | “Kết quả tính theo các giả định bên dưới” | Hiển thị các giả định thực sự có; thiếu dữ liệu thì nói chưa xác minh. |
| “Dấu vết lệnh thực sự được áp dụng và nguồn lệnh” | “Chưa biết lệnh nào thực sự điều khiển phanh; vì vậy chưa xác định được nguyên nhân đáp ứng phanh.” | Chỉ hiện nếu reason code thích hợp; không kết luận không có lệnh. |
| “Dữ liệu đầu vào dự đoán tại thời điểm ra quyết định” | “Chưa biết hệ thống thấy nguy cơ gì lúc ra lệnh, nên chưa xác nhận được phanh nhầm.” | Phù hợp khi thiếu trace dự đoán ex-ante; không suy từ kết quả về sau. |
| “Đồng bộ đồng hồ và định danh đối tượng” | “Chưa chắc các mốc nói về cùng thời điểm và cùng đối tượng, nên chưa thể so sánh trực tiếp.” | Chỉ khi thiếu clock mapping/actor binding; lưu chi tiết kỹ thuật. |
| “Chưa có lỗi được hỗ trợ” | “Chưa có đủ bằng chứng để kết luận có lỗi; điều này chưa chứng minh xe an toàn.” | Không thay bằng “bình thường”; giải thích theo trạng thái report. |

## Bố cục đề xuất cho giai đoạn sau

### Xem phân tích

1. **Tình huống và kết quả đã ghi trong mô phỏng:** ON/OFF, va chạm/chưa rõ, phát hiện, quyết định, command lõi và đáp ứng vật lý — chỉ trình bày mốc có nguồn và đúng mức chắc chắn. Nêu simulator CARLA hay động học theo dữ liệu thực tế.
2. **Mô hình tính gì:** khoảng cách tham chiếu, khoảng cách dừng tính toán và giả định chính nếu có; nếu thiếu dữ liệu, nêu cái thiếu và không tạo số. Cặp đại lượng có đồng hồ, hệ tọa độ, định nghĩa và thời điểm khác nhau chỉ đặt cạnh nhau như thông tin riêng, không tính độ lệch.
3. **FA nhận định:** loại dấu hiệu `SUSPECTED`/`SUPPORTED`, phân biệt nguyên nhân chưa xác nhận; vài căn cứ có liên kết và các khả năng đối chứng. Không kết luận mọi collision là lỗi hoặc mọi trường hợp no-contact là phanh nhầm. Nếu AEB OFF: nêu đối chứng, không gán lỗi.
4. **Cần kiểm tra tiếp:** một hoặc hai thiếu sót tác động trực tiếp đến nhận định; phần mở rộng liệt kê đầy đủ mã, nguồn và lý do. Nếu chưa thể phân biệt mục tiêu, nói rõ.
5. **Ba chỉ số:** độ giật, tốc độ tương đối khi va chạm, quãng dừng canonical có thể ngoại suy; không tự đổi công thức hay đưa số không áp dụng thành 0. Tiếp cận tối ưu chỉ sau gate hiện có.
6. **Chi tiết cho chuyên môn:** công thức, biến, đơn vị, giả định, nguồn khoa học đã kiểm tra, thời điểm, coordinate frame, provenance, uncertainty, log và đối chiếu baseline. Chưa có evidence hoặc nguồn thì ghi chưa kiểm chứng; không xóa dữ liệu gốc.

### Xem phát lại

Nêu “cảnh dựng từ dữ liệu mô phỏng, không phải video cảm biến”; ưu tiên timeline các sự kiện có evidence như phát hiện → quyết định → command → tác dụng vật lý → va chạm/dừng. Không tạo event thiếu; không đổi command lõi thành tác dụng vật lý. Cho mở rộng TTC, GT, quỹ đạo, tọa độ và đồ thị. Nút từ report nhảy tới thời điểm playback chỉ được bật khi đã kiểm run/attempt/revision, clock mapping, actor identity, range và uncertainty; thiếu thì giải thích không thể đồng bộ. Nút quay về cần giữ đúng execution/report và bộ lọc, tránh nhầm trang V2 với report V3.

## Acceptance và kiểm thử Phase 04

Test browser ở danh sách nhiều run, tìm họ/biến thể/lọc AEB OFF, không report, report không khớp nguồn, dữ liệu lỗi, phân trang và quyền chỉ xem. Test ba nhóm `SUSPECTED`, `SUPPORTED`, `INCONCLUSIVE`, OFF, thiếu/conflict, cùng/khác đồng hồ và thiếu mốc; kiểm không xuất số/nguyên nhân giả, không gọi “an toàn” từ `NO_SUPPORTED_FAILURE`, không nâng mức kết luận. Test hai đường từ report ↔ playback có identity và mốc được chứng minh, khi clock không tương thích phải không nhảy sai. Test mô phỏng có dữ liệu recorder và không có; màn hẹp/bàn phím; người mới giải thích lại nguồn và mức chắc chắn của ba lớp. Mọi fixture phải đánh dấu là fixture; CARLA thực cần bằng chứng riêng.
