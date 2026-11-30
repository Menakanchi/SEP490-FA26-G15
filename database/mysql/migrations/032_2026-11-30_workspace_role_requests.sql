-- Chạy trên database được chọn; chỉ thêm bảng, giữ nguyên dữ liệu hiện có.
CREATE TABLE workspace_role_requests (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  workspace_id BIGINT UNSIGNED NOT NULL,
  user_id BIGINT UNSIGNED NOT NULL,
  requested_by_user_id BIGINT UNSIGNED NOT NULL,
  requested_role ENUM('ENGINEER','REVIEWER') NOT NULL,
  status ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING',
  decided_by_user_id BIGINT UNSIGNED NULL,
  created_date DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  decided_at DATETIME NULL,
  pending_user_id BIGINT UNSIGNED GENERATED ALWAYS AS (CASE WHEN status = 'PENDING' THEN user_id ELSE NULL END) VIRTUAL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_workspace_role_request_pending (workspace_id, pending_user_id),
  KEY idx_workspace_role_request_status (status, id),
  CONSTRAINT fk_wrr_workspace FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE,
  CONSTRAINT fk_wrr_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT fk_wrr_requester FOREIGN KEY (requested_by_user_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT fk_wrr_decider FOREIGN KEY (decided_by_user_id) REFERENCES users(id) ON DELETE RESTRICT
) ENGINE=InnoDB;
