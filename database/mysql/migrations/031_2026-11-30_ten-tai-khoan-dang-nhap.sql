-- =====================================================================
-- Migration 031 — 30/11/2026: tên tài khoản để đăng nhập thay email. Không đổi số bảng.
--
-- users.username: tuỳ chọn, duy nhất, 3–30 ký tự chữ thường / số / dấu chấm / gạch dưới (backend kiểm định dạng).
-- Người dùng tự đặt ở trang Hồ sơ; NULL = chưa đặt, chỉ đăng nhập bằng email. Nhiều dòng NULL không vướng UNIQUE.
-- DB tạo mới từ 01_schema.sql hiện tại thì KHÔNG cần chạy file này.
--
-- Chạy một lần (giữ dữ liệu), sau khi sao lưu:
--   docker compose exec -T mysql sh -c 'mysql --default-character-set=utf8mb4 -uroot -p"$MYSQL_ROOT_PASSWORD" vehicsim' \
--     < database/mysql/migrations/031_2026-11-30_ten-tai-khoan-dang-nhap.sql
-- =====================================================================
ALTER TABLE users
  ADD COLUMN username VARCHAR(30) NULL
    COMMENT 'Tên tài khoản tuỳ chọn để đăng nhập thay email (migration 031); chữ thường, số, . _' AFTER email,
  ADD UNIQUE KEY uq_users_username (username);
