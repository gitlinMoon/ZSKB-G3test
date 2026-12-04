-- V2 workflow storage, first batch: window/policy plus immutable freeze/initial verdict.
-- MySQL 5.7. Back up the ENTIRE retained test database before applying DDL.
-- DDL implicitly commits; transaction rollback is not a structure recovery strategy.
-- Runner MUST assert SELECT DATABASE() equals ca_report_verify_20261202_closeout_v2
-- and stop on any SQL error; never invoke mysql --force.
-- Every DDL also has a database guard. Wrong DB causes an unknown-table error while
-- PREPAREing the deliberate information_schema sentinel, so normal runners abort.
-- Even if a client continues after errors, a false guard never selects DDL.
-- All DDL targets are explicitly test-database-qualified. No original database data,
-- task/submission/review/score row or existing workflow activation is rewritten.
-- MySQL 5.7 does not offer anonymous IF...SIGNAL. No helper routine is created.

SET @qc_workflow_v2_allowed = COALESCE(DATABASE() = 'ca_report_verify_20261202_closeout_v2', 0);
SET @qc_workflow_v2_wrong_database = 'SELECT * FROM information_schema.qc_workflow_v2_wrong_database__STOP';
SET @qc_workflow_v2_sql = IF(@qc_workflow_v2_allowed, 'DO 0', @qc_workflow_v2_wrong_database);
PREPARE qc_workflow_v2_ddl FROM @qc_workflow_v2_sql;
EXECUTE qc_workflow_v2_ddl;
DEALLOCATE PREPARE qc_workflow_v2_ddl;
SET SESSION time_zone = '+08:00';

-- BF has no ordinary form. Preserve current type, charset, collation and comment,
-- and change only form_id nullability/default when it is still NOT NULL.
SET @qc_workflow_v2_form_type = (
    SELECT COLUMN_TYPE FROM information_schema.columns
    WHERE table_schema = 'ca_report_verify_20261202_closeout_v2'
      AND table_name = 'qc_it_task' AND column_name = 'form_id');
SET @qc_workflow_v2_form_nullable = (
    SELECT IS_NULLABLE FROM information_schema.columns
    WHERE table_schema = 'ca_report_verify_20261202_closeout_v2'
      AND table_name = 'qc_it_task' AND column_name = 'form_id');
SET @qc_workflow_v2_form_character = (
    SELECT CONCAT(' CHARACTER SET ', CHARACTER_SET_NAME, ' COLLATE ', COLLATION_NAME)
    FROM information_schema.columns
    WHERE table_schema = 'ca_report_verify_20261202_closeout_v2'
      AND table_name = 'qc_it_task' AND column_name = 'form_id');
SET @qc_workflow_v2_form_comment = (
    SELECT QUOTE(COLUMN_COMMENT) FROM information_schema.columns
    WHERE table_schema = 'ca_report_verify_20261202_closeout_v2'
      AND table_name = 'qc_it_task' AND column_name = 'form_id');
SET @qc_workflow_v2_sql = CASE
    WHEN @qc_workflow_v2_allowed AND @qc_workflow_v2_form_nullable = 'NO' THEN
      CONCAT('ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_task` MODIFY COLUMN `form_id` ',
        @qc_workflow_v2_form_type, COALESCE(@qc_workflow_v2_form_character, ''),
        ' NULL DEFAULT NULL COMMENT ', @qc_workflow_v2_form_comment)
    WHEN @qc_workflow_v2_allowed AND @qc_workflow_v2_form_nullable = 'YES' THEN 'DO 0'
    ELSE @qc_workflow_v2_wrong_database
END;
PREPARE qc_workflow_v2_ddl FROM @qc_workflow_v2_sql;
EXECUTE qc_workflow_v2_ddl;
DEALLOCATE PREPARE qc_workflow_v2_ddl;

-- Nullable source_id is not a deduplication key for ordinary tasks. task_id is.
-- Services validate values and ranges; MySQL 5.7 CHECK would not enforce them.
SET @qc_workflow_v2_sql = IF(@qc_workflow_v2_allowed,
    'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (
  `task_id` BIGINT NOT NULL COMMENT ''Existing task; row presence opts this task into V2'',
  `workflow_version` INT NOT NULL DEFAULT 2,
  `assessment_year` INT NOT NULL,
  `opening_date` DATE DEFAULT NULL,
  `normal_due_date` DATE NOT NULL,
  `late_enabled` TINYINT(1) NOT NULL,
  `grace_days` INT NOT NULL COMMENT ''0 disables extension regardless of switch'',
  `final_end_at` DATETIME(3) NOT NULL COMMENT ''Exclusive boundary in Asia/Shanghai local time'',
  `source_kind` VARCHAR(32) NOT NULL DEFAULT ''FORM'',
  `source_id` BIGINT DEFAULT NULL,
  `policy_version` VARCHAR(32) NOT NULL DEFAULT ''V2'',
  `initial_rule_json` JSON NOT NULL COMMENT ''Explicit validated initial scoring policy; no implicit full score rule'',
  `full_score_snapshot` DECIMAL(6,2) NOT NULL,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`task_id`),
  UNIQUE KEY `uk_workflow_source` (`source_kind`, `source_id`),
  KEY `idx_workflow_ready` (`workflow_version`, `final_end_at`, `task_id`),
  KEY `idx_workflow_year` (`assessment_year`, `final_end_at`),
  CONSTRAINT `fk_qc_workflow_task` FOREIGN KEY (`task_id`)
    REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''V2 task window and initial scoring policy snapshot''',
    @qc_workflow_v2_wrong_database);
PREPARE qc_workflow_v2_ddl FROM @qc_workflow_v2_sql;
EXECUTE qc_workflow_v2_ddl;
DEALLOCATE PREPARE qc_workflow_v2_ddl;

SET @qc_workflow_v2_sql = IF(@qc_workflow_v2_allowed,
    'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_task_freeze` (
  `freeze_id` BIGINT NOT NULL AUTO_INCREMENT,
  `task_id` BIGINT NOT NULL,
  `frozen_sub_id` BIGINT DEFAULT NULL COMMENT ''NULL for missing or latest-withdrawn material'',
  `frozen_at` DATETIME(3) NOT NULL,
  `freeze_reason` VARCHAR(16) NOT NULL COMMENT ''SUBMITTED/MISSING/WITHDRAWN; validated by service'',
  `form_snapshot_json` JSON DEFAULT NULL,
  `rule_snapshot_json` JSON NOT NULL,
  `values_snapshot_json` JSON DEFAULT NULL,
  `initial_deduct` DECIMAL(6,2) NOT NULL,
  `initial_detail_json` JSON NOT NULL,
  `processed_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`freeze_id`),
  UNIQUE KEY `uk_freeze_task` (`task_id`),
  KEY `idx_freeze_submission` (`frozen_sub_id`),
  CONSTRAINT `fk_qc_freeze_workflow` FOREIGN KEY (`task_id`)
    REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (`task_id`),
  CONSTRAINT `fk_qc_freeze_submission` FOREIGN KEY (`frozen_sub_id`)
    REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_submission` (`sub_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Immutable V2 task material and initial verdict freeze''',
    @qc_workflow_v2_wrong_database);
PREPARE qc_workflow_v2_ddl FROM @qc_workflow_v2_sql;
EXECUTE qc_workflow_v2_ddl;
DEALLOCATE PREPARE qc_workflow_v2_ddl;

-- No jobs, sampling batches, review tasks or year locks are created in this batch.
-- A row must be explicitly registered in qc_it_workflow_task before a task uses V2.
-- Missing material is represented by a freeze row with nullable frozen_sub_id;
-- UNIQUE(task_id), not UNIQUE(frozen_sub_id), provides freeze deduplication.
-- Reruns are structurally idempotent; the runner must still verify expected columns,
-- keys and foreign keys after execution instead of trusting IF NOT EXISTS alone.
