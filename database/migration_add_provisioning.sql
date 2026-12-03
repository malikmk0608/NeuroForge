CREATE TABLE IF NOT EXISTS provisioning_job (
  request_id BIGINT PRIMARY KEY,
  active_employee_code VARCHAR(16) UNIQUE,
  requested_by VARCHAR(80) NOT NULL,
  state ENUM('QUEUED','FAILED','COMPLETED') NOT NULL DEFAULT 'QUEUED',
  last_error VARCHAR(255),
  FOREIGN KEY(request_id) REFERENCES access_request(request_id),
  FOREIGN KEY(active_employee_code) REFERENCES employee(employee_code),
  FOREIGN KEY(requested_by) REFERENCES app_user(username),
  INDEX(state, request_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS provisioning_operation (
  request_id BIGINT NOT NULL,
  sequence_number INT NOT NULL,
  operation JSON NOT NULL,
  verified_at TIMESTAMP(6),
  attempts INT NOT NULL DEFAULT 0,
  PRIMARY KEY(request_id, sequence_number),
  FOREIGN KEY(request_id) REFERENCES provisioning_job(request_id)
) ENGINE=InnoDB;
