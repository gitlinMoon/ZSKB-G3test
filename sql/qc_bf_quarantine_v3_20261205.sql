-- Oversize messages preserve authenticated IMAP metadata only; no original body is falsely claimed.
-- Their UID can advance while only the affected task waits for a valid timely replacement.
SET @qc_bf_q_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_bf_q_stop='SELECT * FROM information_schema.qc_bf_quarantine_wrong_database__STOP';
SET @qc_bf_q_sql=IF(@qc_bf_q_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_bf_quarantine` (
 quarantine_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 task_id BIGINT NOT NULL,mailbox_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 uid_validity BIGINT NOT NULL,mail_uid BIGINT NOT NULL,subject VARCHAR(500) NOT NULL,
 received_at DATETIME(3) NOT NULL,declared_size BIGINT NOT NULL,
 processing_state VARCHAR(30) NOT NULL,state_reason VARCHAR(250) NOT NULL,created_at DATETIME(3) NOT NULL,
 UNIQUE KEY uk_bf_quarantine_uid(mailbox_key,uid_validity,mail_uid),KEY ix_bf_quarantine_task(task_id,received_at),
 CONSTRAINT fk_bf_quarantine_task FOREIGN KEY(task_id) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task`(task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Oversize IMAP metadata quarantine, never fabricated original evidence''',@qc_bf_q_stop);
PREPARE qc_bf_q_ddl FROM @qc_bf_q_sql;
EXECUTE qc_bf_q_ddl;
DEALLOCATE PREPARE qc_bf_q_ddl;
