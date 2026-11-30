-- Migration 038 (số cũ 036 trên nhánh, đổi khi gộp main 01/12/2026). Chạy một lần sau 037 trên DB hiện có, sau khi sao lưu. DB mới dùng 01_schema.sql không chạy lại.
CREATE TABLE task_report_attachments (
  report_id    BIGINT UNSIGNED NOT NULL,
  file_name    VARCHAR(255) NOT NULL,
  content_type VARCHAR(100) NOT NULL,
  size_bytes   INT UNSIGNED NOT NULL,
  content      MEDIUMBLOB NOT NULL,
  PRIMARY KEY (report_id),
  CONSTRAINT ck_tra_size CHECK (size_bytes > 0 AND size_bytes <= 5242880),
  CONSTRAINT fk_tra_report FOREIGN KEY (report_id) REFERENCES task_reports(id) ON DELETE CASCADE ON UPDATE RESTRICT
) ENGINE=InnoDB;
