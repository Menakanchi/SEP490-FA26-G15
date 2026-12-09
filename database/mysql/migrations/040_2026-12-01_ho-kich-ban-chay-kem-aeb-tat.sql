-- =====================================================================
-- Migration 040 — 01/12/2026: thiết lập "chạy kèm lượt AEB tắt" lưu theo họ kịch bản. Không đổi số bảng (45).
--
-- scenarios.run_aeb_off: TRUE = mỗi lần chạy baseline của họ thêm một lượt AEB tắt cho mỗi biến thể (cùng seed,
-- cùng lần lặp) để phân tích có cặp đối chứng AEB bật/tắt (ADR-055). Áp cho mọi đường chạy: tạo/sửa họ có "Chạy cơ sở",
-- trang Chạy baseline và Chạy CARLA. Trước đây tạo/sửa họ luôn chạy không kèm AEB tắt.
-- Họ đã có nhận TRUE (baseline đo cả AEB tắt theo ADR-055). Chỉ thêm cột, không sửa dữ liệu khác.
-- DB tạo mới từ 01_schema.sql hiện tại thì KHÔNG cần chạy file này.
--
-- Chạy một lần (giữ dữ liệu), sau khi sao lưu:
--   docker compose exec -T mysql sh -c 'mysql --default-character-set=utf8mb4 -uroot -p"$MYSQL_ROOT_PASSWORD" vehicsim' \
--     < database/mysql/migrations/040_2026-12-01_ho-kich-ban-chay-kem-aeb-tat.sql
-- =====================================================================
ALTER TABLE scenarios
  ADD COLUMN run_aeb_off BOOLEAN NOT NULL DEFAULT TRUE
    COMMENT 'Chạy baseline kèm một lượt AEB tắt cho mỗi biến thể (đối chứng, ADR-055); mặc định cho mọi lần chạy họ' AFTER description;
