-- V2 assigned-review verdict history and annual write fence. MySQL 5.7.
-- Apply AFTER qc_sampling_v2_20261204.sql, only to the retained test database.
-- Back up first; no original score/submission/review row is updated.
SET @qc_v2_verdict_allowed = COALESCE(DATABASE() = 'ca_report_verify_20261202_closeout_v2',0);
SET @qc_v2_verdict_stop = 'SELECT * FROM information_schema.qc_v2_verdict_wrong_database__STOP';
SET @qc_v2_verdict_sql = IF(@qc_v2_verdict_allowed,'DO 0',@qc_v2_verdict_stop);
PREPARE qc_v2_verdict_ddl FROM @qc_v2_verdict_sql;
EXECUTE qc_v2_verdict_ddl;
DEALLOCATE PREPARE qc_v2_verdict_ddl;
SET SESSION time_zone='+08:00';

SET @qc_v2_verdict_sql = IF(@qc_v2_verdict_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` (
  `assessment_year` INT NOT NULL,
  `score_frozen_at` DATETIME(3) DEFAULT NULL COMMENT ''Only the annual completeness worker may set after all conditions pass'',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''V2 annual verdict write fence; automatic completeness sealing follows in next batch''',@qc_v2_verdict_stop);
PREPARE qc_v2_verdict_ddl FROM @qc_v2_verdict_sql;
EXECUTE qc_v2_verdict_ddl;
DEALLOCATE PREPARE qc_v2_verdict_ddl;

SET @qc_v2_verdict_sql = IF(@qc_v2_verdict_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_verdict` (
  `verdict_id` BIGINT NOT NULL AUTO_INCREMENT,
  `review_task_id` BIGINT NOT NULL,
  `reviewer_id` BIGINT NOT NULL,
  `revision_no` BIGINT NOT NULL,
  `conclusion` VARCHAR(16) NOT NULL,
  `total_deduct` DECIMAL(6,2) NOT NULL COMMENT ''Final total for this check task; replaces initial, never adds it twice'',
  `deduct_reason` VARCHAR(1000) DEFAULT NULL,
  `comment` VARCHAR(1000) DEFAULT NULL,
  `correction_reason` VARCHAR(1000) DEFAULT NULL,
  `request_key` VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `request_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `previous_verdict_id` BIGINT DEFAULT NULL,
  `created_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`verdict_id`),
  UNIQUE KEY `uk_sample_verdict_request` (`review_task_id`,`request_key`),
  UNIQUE KEY `uk_sample_verdict_revision` (`review_task_id`,`revision_no`),
  KEY `idx_sample_verdict_actor` (`reviewer_id`,`created_at`),
  CONSTRAINT `fk_sample_verdict_task` FOREIGN KEY (`review_task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_review_task` (`review_task_id`),
  CONSTRAINT `fk_sample_verdict_previous` FOREIGN KEY (`previous_verdict_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_verdict` (`verdict_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''V2 append-only assigned-review decisions''',@qc_v2_verdict_stop);
PREPARE qc_v2_verdict_ddl FROM @qc_v2_verdict_sql;
EXECUTE qc_v2_verdict_ddl;
DEALLOCATE PREPARE qc_v2_verdict_ddl;
