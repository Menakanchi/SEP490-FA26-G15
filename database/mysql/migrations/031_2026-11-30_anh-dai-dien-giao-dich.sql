-- Sao lưu database trước khi chạy. Không xóa hoặc thay thế ảnh cũ trên đĩa.
CREATE TABLE IF NOT EXISTS user_avatars (
  user_id BIGINT UNSIGNED NOT NULL,
  image_bytes MEDIUMBLOB NOT NULL,
  PRIMARY KEY (user_id),
  CONSTRAINT fk_user_avatars_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
