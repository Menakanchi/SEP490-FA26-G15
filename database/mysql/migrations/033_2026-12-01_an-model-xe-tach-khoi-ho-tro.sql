-- =====================================================================
-- Migration 033 — 01/12/2026 (ADR-080): tách "Admin ẩn model xe" khỏi "cho project chọn". Không đổi số bảng.
--
-- carla_vehicle_models.is_hidden: ADMIN ẩn model khỏi danh mục Phương tiện và lựa chọn xe của mọi role khác.
-- is_supported giữ nghĩa cũ: FALSE = chỉ để xem (vẫn hiện trong danh mục, không cho project chọn), ví dụ xe tải HGV.
-- ADR-077 đã dùng nhầm is_supported cho chức năng ẩn nên xe tải biến khỏi danh mục; file này trả lại nghĩa đúng.
-- Model đang is_supported = FALSE không bị đánh dấu ẩn (giữ dạng "chỉ xem"). Ai đã ẩn bằng trang Admin trước đây cần ẩn lại.
-- DB tạo mới từ 01_schema.sql hiện tại thì KHÔNG cần chạy file này.
--
-- Chạy một lần (giữ dữ liệu), sau khi sao lưu:
--   docker compose exec -T mysql sh -c 'mysql --default-character-set=utf8mb4 -uroot -p"$MYSQL_ROOT_PASSWORD" vehicsim' \
--     < database/mysql/migrations/033_2026-12-01_an-model-xe-tach-khoi-ho-tro.sql
-- =====================================================================
ALTER TABLE carla_vehicle_models
  ADD COLUMN is_hidden BOOLEAN NOT NULL DEFAULT FALSE
    COMMENT 'ADMIN ẩn model khỏi danh mục và lựa chọn của role khác (ADR-080); khác is_supported' AFTER is_supported;
