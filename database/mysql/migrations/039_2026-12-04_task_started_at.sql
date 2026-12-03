-- Migration 039 (04/12/2026, ADR-084): ngày bắt đầu của task tính từ lúc có người phụ trách.
-- Chạy một lần sau 038 trên DB hiện có, sau khi sao lưu. DB dựng mới từ 01_schema.sql đã có cột này.
-- started_at đặt khi task có người nhận (từ chưa giao sang có người, hoặc đổi sang người khác) và về NULL khi bỏ người nhận.
ALTER TABLE workspace_tasks
  ADD COLUMN started_at DATETIME NULL COMMENT 'Lúc người phụ trách hiện tại được giao; NULL khi chưa có người phụ trách' AFTER assigned_to_user_id;

-- Task đang có người nhận: chưa lưu lúc giao nên lấy lúc tạo task làm mốc gần nhất; task chưa giao giữ NULL.
UPDATE workspace_tasks SET started_at = created_date WHERE assigned_to_user_id IS NOT NULL AND started_at IS NULL;
