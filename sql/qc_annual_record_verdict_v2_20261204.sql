-- Apply AFTER annual material DDL. No legacy task, material or score rows are rewritten.
SET @qc_annual_line_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_annual_line_stop='SELECT * FROM information_schema.qc_annual_line_wrong_database__STOP';
SET @qc_annual_line_sql=IF(@qc_annual_line_allowed,'DO 0',@qc_annual_line_stop);
PREPARE qc_annual_line_ddl FROM @qc_annual_line_sql;
EXECUTE qc_annual_line_ddl;
DEALLOCATE PREPARE qc_annual_line_ddl;
SET @qc_annual_line_sql=IF(@qc_annual_line_allowed,
'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_record_verdict` (
  verdict_id BIGINT NOT NULL,
  record_id BIGINT NOT NULL,
  sub_id BIGINT NOT NULL,
  record_deduct DECIMAL(6,2) NOT NULL,
  reason VARCHAR(1000) DEFAULT NULL,
  PRIMARY KEY(verdict_id,record_id),
  KEY idx_annual_line_record(record_id,sub_id),
  CONSTRAINT fk_annual_line_verdict FOREIGN KEY(verdict_id) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_verdict`(verdict_id),
  CONSTRAINT fk_annual_line_record FOREIGN KEY(record_id) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_record`(record_id),
  CONSTRAINT fk_annual_line_submission FOREIGN KEY(sub_id) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_submission`(sub_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Immutable per-record quality decisions; count each record once''',@qc_annual_line_stop);
PREPARE qc_annual_line_ddl FROM @qc_annual_line_sql;
EXECUTE qc_annual_line_ddl;
DEALLOCATE PREPARE qc_annual_line_ddl;
