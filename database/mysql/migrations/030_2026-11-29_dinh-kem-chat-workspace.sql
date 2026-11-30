-- =====================================================================
-- Migration 030 — 29/11/2026: file / ảnh đính kèm của tin chat workspace (39 → 40 bảng).
--
-- workspace_message_attachments: mỗi tin chat tối đa một file (≤ 5 MB), nội dung lưu trong DB (MEDIUMBLOB) để không phụ thuộc
-- đĩa của máy chạy backend. Xoá tin hoặc workspace thì file đi theo (ON DELETE CASCADE).
-- DB tạo mới từ 01_schema.sql hiện tại thì KHÔNG cần chạy file này.
--
-- Chạy một lần (giữ dữ liệu), sau khi sao lưu:
--   docker compose exec -T mysql sh -c 'mysql --default-character-set=utf8mb4 -uroot -p"$MYSQL_ROOT_PASSWORD" vehicsim' --     < database/mysql/migrations/030_2026-11-29_dinh-kem-chat-workspace.sql
-- =====================================================================
CREATE TABLE workspace_message_attachments (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  message_id   BIGINT UNSIGNED NOT NULL,
  workspace_id BIGINT UNSIGNED NOT NULL,
  file_name    VARCHAR(255) NOT NULL COMMENT 'Tên file người gửi chọn (đã bỏ đường dẫn)',
  content_type VARCHAR(100) NOT NULL COMMENT 'Kiểu do backend suy từ đuôi file trong danh sách cho phép, không tin client',
  size_bytes   INT UNSIGNED NOT NULL,
  content      MEDIUMBLOB NOT NULL,
  created_date DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_wma_message (message_id),
  KEY idx_wma_workspace (workspace_id, id),
  CONSTRAINT ck_wma_size CHECK (size_bytes > 0 AND size_bytes <= 5242880),
  CONSTRAINT fk_wma_message   FOREIGN KEY (message_id)   REFERENCES workspace_messages(id) ON DELETE CASCADE ON UPDATE RESTRICT,
  CONSTRAINT fk_wma_workspace FOREIGN KEY (workspace_id) REFERENCES workspaces(id)         ON DELETE CASCADE ON UPDATE RESTRICT
) ENGINE=InnoDB;
