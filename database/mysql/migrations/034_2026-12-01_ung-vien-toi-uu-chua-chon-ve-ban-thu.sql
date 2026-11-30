-- Chạy trên database được chọn; chỉ sửa dữ liệu, không đổi cấu trúc bảng.
-- Từ commit b27ca7ce (30/11/2026), phiên bản AEB sinh từ trial tối ưu được tạo ở trạng thái DRAFT
-- và chỉ thành CANDIDATE khi người dùng bấm "Chọn làm ứng viên" (lúc đó hệ thống tạo bài kiểm chứng).
-- Các trial chạy trước bản sửa vẫn để CANDIDATE dù chưa ai chọn. Migration này hạ đúng các bản đó về DRAFT:
-- nguồn OPTIMIZATION, đang CANDIDATE và chưa có bài kiểm chứng nào dùng làm ứng viên.
-- Bản đã được chọn (có regression_tests trỏ tới) và bản tạo tay (MANUAL) giữ nguyên.
-- Chạy lại nhiều lần không đổi kết quả.
UPDATE aeb_versions v
SET v.status = 'DRAFT'
WHERE v.source = 'OPTIMIZATION'
  AND v.status = 'CANDIDATE'
  AND NOT EXISTS (SELECT 1 FROM regression_tests r WHERE r.candidate_aeb_version_id = v.id);
