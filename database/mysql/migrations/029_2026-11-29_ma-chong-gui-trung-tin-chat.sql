-- =====================================================================
-- Migration 029 — 29/11/2026 (TD-73): mã chống gửi trùng của tin chat workspace. Không đổi số bảng.
--
-- workspace_messages.client_message_id: mã do client sinh cho mỗi lần soạn tin. Gửi lại cùng mã (sau khi mất phản hồi POST) thì
-- backend trả tin đã lưu thay vì tạo tin thứ hai. NULL = client cũ không gửi mã; nhiều dòng NULL không vướng ràng buộc duy nhất.
-- DB tạo mới từ 01_schema.sql hiện tại thì KHÔNG cần chạy file này. Tin cũ giữ nguyên (NULL).
--
-- Chạy một lần (giữ dữ liệu), sau khi sao lưu:
--   docker compose exec -T mysql sh -c 'mysql --default-character-set=utf8mb4 -uroot -p"$MYSQL_ROOT_PASSWORD" vehicsim' \
--     < database/mysql/migrations/029_2026-11-29_ma-chong-gui-trung-tin-chat.sql
-- =====================================================================
ALTER TABLE workspace_messages
  ADD COLUMN client_message_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL
    COMMENT 'Mã do client sinh cho mỗi lần soạn tin; gửi lại cùng mã thì không tạo tin mới (migration 029, TD-73); NULL = client không gửi mã' AFTER edited_at,
  ADD UNIQUE KEY uq_wmsg_client (workspace_id, sender_id, client_message_id);