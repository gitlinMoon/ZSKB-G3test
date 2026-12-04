-- Explicit annual expected inventory and immutable final score snapshots. MySQL 5.7.
-- Only the retained test database. Apply after annual workflow columns/material migrations.
-- No existing task, material, verdict or legacy score row is changed. No year is auto-adopted.
SET @qc_year_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_year_stop='SELECT * FROM information_schema.qc_year_wrong_database__STOP';
SET @qc_year_sql=IF(@qc_year_allowed,'DO 0',@qc_year_stop);
PREPARE qc_year_ddl FROM @qc_year_sql;
EXECUTE qc_year_ddl;
DEALLOCATE PREPARE qc_year_ddl;
SET SESSION time_zone='+08:00';

SET @qc_year_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ca_report_verify_20261202_closeout_v2' AND table_name='qc_it_workflow_year' AND column_name='manifest_sealed_at');
SET @qc_year_sql=IF(@qc_year_allowed,IF(@qc_year_exists=0,'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` ADD COLUMN `manifest_sealed_at` DATETIME(3) NULL','DO 0'),@qc_year_stop);
PREPARE qc_year_ddl FROM @qc_year_sql;
EXECUTE qc_year_ddl;
DEALLOCATE PREPARE qc_year_ddl;

SET @qc_year_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ca_report_verify_20261202_closeout_v2' AND table_name='qc_it_workflow_year' AND column_name='expected_count');
SET @qc_year_sql=IF(@qc_year_allowed,IF(@qc_year_exists=0,'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` ADD COLUMN `expected_count` INT NULL','DO 0'),@qc_year_stop);
PREPARE qc_year_ddl FROM @qc_year_sql;
EXECUTE qc_year_ddl;
DEALLOCATE PREPARE qc_year_ddl;

SET @qc_year_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ca_report_verify_20261202_closeout_v2' AND table_name='qc_it_workflow_year' AND column_name='manifest_hash');
SET @qc_year_sql=IF(@qc_year_allowed,IF(@qc_year_exists=0,'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` ADD COLUMN `manifest_hash` CHAR(64) NULL','DO 0'),@qc_year_stop);
PREPARE qc_year_ddl FROM @qc_year_sql;
EXECUTE qc_year_ddl;
DEALLOCATE PREPARE qc_year_ddl;

SET @qc_year_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ca_report_verify_20261202_closeout_v2' AND table_name='qc_it_workflow_year' AND column_name='last_end_at');
SET @qc_year_sql=IF(@qc_year_allowed,IF(@qc_year_exists=0,'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` ADD COLUMN `last_end_at` DATETIME(3) NULL','DO 0'),@qc_year_stop);
PREPARE qc_year_ddl FROM @qc_year_sql;
EXECUTE qc_year_ddl;
DEALLOCATE PREPARE qc_year_ddl;

SET @qc_year_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ca_report_verify_20261202_closeout_v2' AND table_name='qc_it_workflow_year' AND column_name='plan_json');
SET @qc_year_sql=IF(@qc_year_allowed,IF(@qc_year_exists=0,'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` ADD COLUMN `plan_json` JSON NULL','DO 0'),@qc_year_stop);
PREPARE qc_year_ddl FROM @qc_year_sql;
EXECUTE qc_year_ddl;
DEALLOCATE PREPARE qc_year_ddl;

SET @qc_year_sql=IF(@qc_year_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_year_expected_item` (
  `assessment_year` INT NOT NULL,
  `org_id` BIGINT NOT NULL,
  `item_id` BIGINT NOT NULL,
  `org_code` VARCHAR(64) NOT NULL,
  `org_name` VARCHAR(128) NOT NULL,
  `item_code` VARCHAR(64) NOT NULL,
  `item_name` VARCHAR(128) NOT NULL,
  `scoring_mode` VARCHAR(32) NOT NULL,
  `full_score` DECIMAL(6,2) NOT NULL,
  `required_scored_tasks` INT NOT NULL,
  `required_stage_tasks` INT NOT NULL,
  PRIMARY KEY (`assessment_year`,`org_id`,`item_id`),
  CONSTRAINT `fk_year_item_year` FOREIGN KEY (`assessment_year`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Explicit org-item cross-product, score and required batch counts''',@qc_year_stop);
PREPARE qc_year_ddl FROM @qc_year_sql;
EXECUTE qc_year_ddl;
DEALLOCATE PREPARE qc_year_ddl;

SET @qc_year_sql=IF(@qc_year_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_year_expected_task` (
  `assessment_year` INT NOT NULL,
  `task_id` BIGINT NOT NULL,
  `org_id` BIGINT NOT NULL,
  `item_id` BIGINT NOT NULL,
  `scoring_mode` VARCHAR(32) NOT NULL,
  `assessment_phase` VARCHAR(16) NOT NULL,
  `collection_task_id` BIGINT DEFAULT NULL,
  `final_end_at` DATETIME(3) NOT NULL,
  `config_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  PRIMARY KEY (`assessment_year`,`task_id`),
  UNIQUE KEY `uk_year_task_inventory` (`task_id`),
  KEY `idx_year_task_item` (`assessment_year`,`org_id`,`item_id`),
  CONSTRAINT `fk_year_task_year` FOREIGN KEY (`assessment_year`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` (`assessment_year`),
  CONSTRAINT `fk_year_task_workflow` FOREIGN KEY (`task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Immutable expected tasks, including provisional stages''',@qc_year_stop);
PREPARE qc_year_ddl FROM @qc_year_sql;
EXECUTE qc_year_ddl;
DEALLOCATE PREPARE qc_year_ddl;

SET @qc_year_sql=IF(@qc_year_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_year_result` (
  `assessment_year` INT NOT NULL,
  `org_id` BIGINT NOT NULL,
  `full_score` DECIMAL(10,2) NOT NULL,
  `total_deduct` DECIMAL(10,2) NOT NULL,
  `final_score` DECIMAL(10,2) NOT NULL,
  `result_json` JSON NOT NULL,
  `frozen_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`assessment_year`,`org_id`),
  CONSTRAINT `fk_year_result_year` FOREIGN KEY (`assessment_year`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Immutable final annual scores; preserves live legacy score tables''',@qc_year_stop);
PREPARE qc_year_ddl FROM @qc_year_sql;
EXECUTE qc_year_ddl;
DEALLOCATE PREPARE qc_year_ddl;

-- Manifest sealing is an explicit internal service operation requiring a verified per-item
-- plan and every enabled institution/item. Merely finding zero pending reviews never seals a year.
-- No manifest, final result, job or score_frozen_at is inserted/set by this migration.
