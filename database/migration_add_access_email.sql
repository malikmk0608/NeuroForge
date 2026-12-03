-- Run as a database administrator after selecting the existing NeuroForge schema.
SET @email_exists = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_user' AND COLUMN_NAME = 'email'
);
SET @email_migration = IF(@email_exists = 0,
  'ALTER TABLE app_user ADD COLUMN email VARCHAR(254) DEFAULT NULL', 'DO 0');
PREPARE email_migration FROM @email_migration;
EXECUTE email_migration;
DEALLOCATE PREPARE email_migration;

CREATE TABLE IF NOT EXISTS access_email (
  request_id BIGINT PRIMARY KEY,
  actor VARCHAR(80) NOT NULL,
  recipient VARCHAR(254),
  include_jira_invitation BOOLEAN NOT NULL,
  status ENUM('EMAIL_REQUIRED','QUEUED','SENDING','SENT','FAILED','DELIVERY_UNKNOWN','SKIPPED') NOT NULL,
  last_error VARCHAR(255),
  sent_at TIMESTAMP(6),
  FOREIGN KEY(request_id) REFERENCES access_request(request_id),
  FOREIGN KEY(actor) REFERENCES app_user(username),
  INDEX(status, request_id)
) ENGINE=InnoDB;
