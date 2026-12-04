-- Dynamic annual obligations. MySQL 5.7; apply AFTER qc_annual_control_v2_20261204.sql.
-- Back up retained test database first. No source/task/score row is adopted or changed.
-- DYNAMIC is an explicit annual plan declaration, not an inferred empty fixed plan.
SET @qc_dynamic_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_dynamic_stop='SELECT * FROM information_schema.qc_dynamic_wrong_database__STOP';
SET @qc_dynamic_sql=IF(@qc_dynamic_allowed,'DO 0',@qc_dynamic_stop);
PREPARE qc_dynamic_ddl FROM @qc_dynamic_sql;
EXECUTE qc_dynamic_ddl;
DEALLOCATE PREPARE qc_dynamic_ddl;
SET SESSION time_zone='+08:00';

SET @qc_dynamic_sql=IF(@qc_dynamic_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_dynamic_source_event` (
  `event_id` BIGINT NOT NULL AUTO_INCREMENT,
  `assessment_year` INT NOT NULL,
  `source_task_id` BIGINT NOT NULL,
  `org_id` BIGINT NOT NULL,
  `source_item_id` BIGINT NOT NULL,
  `source_kind` VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `source_version_id` BIGINT NOT NULL,
  `source_deduct` DECIMAL(6,2) NOT NULL,
  `status` VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT ''PENDING'',
  `outcome_json` JSON DEFAULT NULL,
  `outcome_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `created_at` DATETIME(3) NOT NULL,
  `resolved_at` DATETIME(3) DEFAULT NULL,
  PRIMARY KEY (`event_id`),
  UNIQUE KEY `uk_dynamic_source_version` (`source_kind`,`source_version_id`),
  KEY `idx_dynamic_source_year` (`assessment_year`,`status`),
  CONSTRAINT `fk_dynamic_source_year` FOREIGN KEY (`assessment_year`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` (`assessment_year`),
  CONSTRAINT `fk_dynamic_source_task` FOREIGN KEY (`source_task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Actual freeze/effective-verdict source receipt; unresolved blocks annual sealing''',@qc_dynamic_stop);
PREPARE qc_dynamic_ddl FROM @qc_dynamic_sql;
EXECUTE qc_dynamic_ddl;
DEALLOCATE PREPARE qc_dynamic_ddl;

SET @qc_dynamic_sql=IF(@qc_dynamic_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_dynamic_obligation` (
  `obligation_id` BIGINT NOT NULL AUTO_INCREMENT,
  `org_id` BIGINT NOT NULL,
  `source_item_id` BIGINT NOT NULL,
  `source_task_id` BIGINT NOT NULL,
  `issue_key` VARCHAR(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `target_item_id` BIGINT NOT NULL,
  `target_year` INT NOT NULL,
  `latest_source_event_id` BIGINT NOT NULL,
  `status` VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `issued_at` DATETIME(3) DEFAULT NULL,
  `due_date` DATE NOT NULL,
  `task_id` BIGINT DEFAULT NULL,
  `details_json` JSON NOT NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`obligation_id`),
  UNIQUE KEY `uk_dynamic_issue_identity` (`org_id`,`source_item_id`,`issue_key`),
  UNIQUE KEY `uk_dynamic_obligation_task` (`task_id`),
  KEY `idx_dynamic_target_year` (`target_year`,`status`),
  CONSTRAINT `fk_dynamic_obligation_year` FOREIGN KEY (`target_year`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` (`assessment_year`),
  CONSTRAINT `fk_dynamic_obligation_source` FOREIGN KEY (`source_task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (`task_id`),
  CONSTRAINT `fk_dynamic_obligation_event` FOREIGN KEY (`latest_source_event_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_dynamic_source_event` (`event_id`),
  CONSTRAINT `fk_dynamic_obligation_task` FOREIGN KEY (`task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Stable concrete issue; cancellation preserves task/material/audit history''',@qc_dynamic_stop);
PREPARE qc_dynamic_ddl FROM @qc_dynamic_sql;
EXECUTE qc_dynamic_ddl;
DEALLOCATE PREPARE qc_dynamic_ddl;

SET @qc_dynamic_sql=IF(@qc_dynamic_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_dynamic_obligation_event` (
  `log_id` BIGINT NOT NULL AUTO_INCREMENT,
  `source_event_id` BIGINT NOT NULL,
  `obligation_id` BIGINT NOT NULL,
  `action` VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `details_json` JSON NOT NULL,
  `created_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`log_id`),
  UNIQUE KEY `uk_dynamic_obligation_action` (`source_event_id`,`obligation_id`,`action`),
  CONSTRAINT `fk_dynamic_history_source` FOREIGN KEY (`source_event_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_dynamic_source_event` (`event_id`),
  CONSTRAINT `fk_dynamic_history_obligation` FOREIGN KEY (`obligation_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_dynamic_obligation` (`obligation_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Append-only creation/correction/cancellation/registration receipts''',@qc_dynamic_stop);
PREPARE qc_dynamic_ddl FROM @qc_dynamic_sql;
EXECUTE qc_dynamic_ddl;
DEALLOCATE PREPARE qc_dynamic_ddl;

-- This DDL creates three empty tables only. It does not enable jobs, declare a DYNAMIC
-- item, register a task, mark a source processed, issue an obligation, or seal a year.
