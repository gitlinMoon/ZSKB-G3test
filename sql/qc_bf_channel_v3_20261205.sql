-- BF original EML/MIME receipts; no historical tasks converted, no mailbox mutation.
SET @qc_bf_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_bf_stop='SELECT * FROM information_schema.qc_bf_wrong_database__STOP';
SET @qc_bf_sql=IF(@qc_bf_allowed,'DO 0',@qc_bf_stop);
PREPARE qc_bf_ddl FROM @qc_bf_sql; EXECUTE qc_bf_ddl; DEALLOCATE PREPARE qc_bf_ddl;
SET @qc_bf_sql=IF(@qc_bf_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_bf_mailbox` (
 mailbox_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
 uid_validity BIGINT NULL,scanned_uid BIGINT NOT NULL DEFAULT 0,success_through DATETIME(3) NULL,
 lease_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,lease_until DATETIME(3) NULL,last_error VARCHAR(40) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4',@qc_bf_stop);
PREPARE qc_bf_ddl FROM @qc_bf_sql; EXECUTE qc_bf_ddl; DEALLOCATE PREPARE qc_bf_ddl;
SET @qc_bf_sql=IF(@qc_bf_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_bf_binding` (
 task_id BIGINT NOT NULL PRIMARY KEY,org_code VARCHAR(64) NOT NULL,business_month CHAR(6) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 mailbox_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 UNIQUE KEY uk_bf_org_month(org_code,business_month),
 CONSTRAINT fk_bf_binding_task FOREIGN KEY(task_id) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task`(task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4',@qc_bf_stop);
PREPARE qc_bf_ddl FROM @qc_bf_sql; EXECUTE qc_bf_ddl; DEALLOCATE PREPARE qc_bf_ddl;
SET @qc_bf_sql=IF(@qc_bf_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_bf_message` (
 mail_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,task_id BIGINT NOT NULL,mailbox_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 uid_validity BIGINT NOT NULL,mail_uid BIGINT NOT NULL,subject VARCHAR(500) NOT NULL,received_at DATETIME(3) NOT NULL,
 raw_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,message_id_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
 raw_eml LONGBLOB NOT NULL,plain_text MEDIUMTEXT NULL,processing_state VARCHAR(30) NOT NULL,state_reason VARCHAR(200) NULL,sub_id BIGINT NULL,created_at DATETIME(3) NOT NULL,
 UNIQUE KEY uk_bf_uid(mailbox_key,uid_validity,mail_uid),KEY ix_bf_task(task_id,received_at),KEY ix_bf_hash(task_id,raw_sha256),KEY ix_bf_mid(task_id,message_id_hash),
 CONSTRAINT fk_bf_message_task FOREIGN KEY(task_id) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task`(task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4',@qc_bf_stop);
PREPARE qc_bf_ddl FROM @qc_bf_sql; EXECUTE qc_bf_ddl; DEALLOCATE PREPARE qc_bf_ddl;
SET @qc_bf_sql=IF(@qc_bf_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_bf_part` (
 part_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,mail_id BIGINT NOT NULL,part_no INT NOT NULL,file_name VARCHAR(200) NOT NULL,mime_type VARCHAR(200) NOT NULL,
 byte_size BIGINT NOT NULL,sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,body_bytes LONGBLOB NOT NULL,
 UNIQUE KEY uk_bf_part(mail_id,part_no),CONSTRAINT fk_bf_part_mail FOREIGN KEY(mail_id) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_bf_message`(mail_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4',@qc_bf_stop);
PREPARE qc_bf_ddl FROM @qc_bf_sql; EXECUTE qc_bf_ddl; DEALLOCATE PREPARE qc_bf_ddl;
