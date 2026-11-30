-- Migration 035: yêu cầu cấp tài khoản hệ thống (Phase 01). Đổi số từ 033 khi gộp main 01/12/2026 (main đã có 033, 034).
-- Chỉ chạy một lần trên DB đã áp dụng migration 034; DB mới từ 01_schema.sql không chạy lại.
-- Các user cũ nhận personal_email=NULL và must_change_password=FALSE.
ALTER TABLE users
  ADD COLUMN personal_email VARCHAR(255) NULL COMMENT 'Email cá nhân nhận thông tin tài khoản, nếu được cung cấp' AFTER email,
  ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE AFTER personal_email,
  ADD UNIQUE KEY uq_users_personal_email (personal_email);
-- Yêu cầu cấp tài khoản hệ thống, độc lập với workspace và project.
CREATE TABLE account_requests (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  title VARCHAR(255) NOT NULL,
  description TEXT NOT NULL,
  requested_by_user_id BIGINT UNSIGNED NOT NULL,
  file_name VARCHAR(255) NOT NULL,
  file_content MEDIUMBLOB NOT NULL,
  status ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING',
  decided_by_user_id BIGINT UNSIGNED NULL,
  rejection_reason TEXT NULL,
  created_date DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  decided_at DATETIME NULL,
  PRIMARY KEY (id),
  KEY idx_account_requests_requester_status (requested_by_user_id, status, id),
  KEY idx_account_requests_status (status, id),
  CONSTRAINT fk_account_request_requester FOREIGN KEY (requested_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT fk_account_request_decider FOREIGN KEY (decided_by_user_id) REFERENCES users(id) ON DELETE RESTRICT
) ENGINE=InnoDB;

-- Email chờ được giữ duy nhất giữa các ticket; service giải phóng khi ticket không còn PENDING.
CREATE TABLE account_request_items (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  request_id BIGINT UNSIGNED NOT NULL,
  `row_number` INT UNSIGNED NOT NULL,
  last_name VARCHAR(80) NOT NULL,
  middle_name VARCHAR(80) NULL,
  first_name VARCHAR(80) NOT NULL,
  personal_email VARCHAR(255) NOT NULL,
  pending_personal_email VARCHAR(255) NULL,
  requested_role ENUM('ENGINEER','REVIEWER') NOT NULL,
  generated_email VARCHAR(255) NULL,
  created_user_id BIGINT UNSIGNED NULL,
  email_status ENUM('PENDING','SENT','FAILED') NOT NULL DEFAULT 'PENDING',
  email_sent_at DATETIME NULL,
  error_message TEXT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_account_item_row (request_id, `row_number`),
  UNIQUE KEY uq_account_item_pending_email (pending_personal_email),
  UNIQUE KEY uq_account_item_created_user (created_user_id),
  KEY idx_account_item_request (request_id, id),
  CONSTRAINT fk_account_item_request FOREIGN KEY (request_id) REFERENCES account_requests(id) ON DELETE CASCADE,
  CONSTRAINT fk_account_item_user FOREIGN KEY (created_user_id) REFERENCES users(id) ON DELETE RESTRICT
) ENGINE=InnoDB;


