-- Persistent global-cutoff sampling and dedicated system-assigned review tasks.
-- MySQL 5.7. Back up the retained test DB first. No --force; DDL implicitly commits.
-- Only this named test database is eligible; no original tables or materials are rewritten.
SET @qc_sampling_allowed = COALESCE(DATABASE() = 'ca_report_verify_20261202_closeout_v2', 0);
SET @qc_sampling_wrong_database = 'SELECT * FROM information_schema.qc_sampling_v2_wrong_database__STOP';
SET @qc_sampling_sql = IF(@qc_sampling_allowed, 'DO 0', @qc_sampling_wrong_database);
PREPARE qc_sampling_ddl FROM @qc_sampling_sql;
EXECUTE qc_sampling_ddl;
DEALLOCATE PREPARE qc_sampling_ddl;
SET SESSION time_zone = '+08:00';

SET @qc_sampling_sql = IF(@qc_sampling_allowed,
    'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_batch` (
  `batch_id` BIGINT NOT NULL AUTO_INCREMENT,
  `policy_version` VARCHAR(32) NOT NULL,
  `final_end_at` DATETIME(3) NOT NULL COMMENT ''Exact exclusive cutoff, Asia/Shanghai'',
  `status` VARCHAR(16) NOT NULL DEFAULT ''OPEN'' COMMENT ''OPEN/SEALED; batch lock guards workflow registration'',
  `registered_size` INT DEFAULT NULL COMMENT ''All registered tasks including missing material'',
  `population_size` INT DEFAULT NULL COMMENT ''Eligible freezes with material'',
  `sample_size` INT DEFAULT NULL,
  `seed` BIGINT DEFAULT NULL,
  `algorithm` VARCHAR(64) DEFAULT NULL,
  `population_hash` CHAR(64) DEFAULT NULL,
  `created_at` DATETIME(3) NOT NULL,
  `sealed_at` DATETIME(3) DEFAULT NULL,
  PRIMARY KEY (`batch_id`),
  UNIQUE KEY `uk_sample_cutoff` (`policy_version`,`final_end_at`),
  KEY `idx_sample_ready` (`status`,`final_end_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Persistent global same-final-cutoff cohort, draw exactly once''',
    @qc_sampling_wrong_database);
PREPARE qc_sampling_ddl FROM @qc_sampling_sql;
EXECUTE qc_sampling_ddl;
DEALLOCATE PREPARE qc_sampling_ddl;

SET @qc_sampling_sql = IF(@qc_sampling_allowed,
    'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_member` (
  `member_id` BIGINT NOT NULL AUTO_INCREMENT,
  `batch_id` BIGINT NOT NULL,
  `task_id` BIGINT NOT NULL,
  `freeze_id` BIGINT DEFAULT NULL COMMENT ''NULL while OPEN cohort awaits freezing'',
  `org_id` BIGINT NOT NULL,
  `item_id` BIGINT NOT NULL,
  `assessment_year` INT NOT NULL,
  `eligible` TINYINT(1) DEFAULT NULL,
  `selected` TINYINT(1) DEFAULT NULL,
  PRIMARY KEY (`member_id`),
  UNIQUE KEY `uk_sample_member_freeze` (`freeze_id`),
  UNIQUE KEY `uk_sample_member_task` (`task_id`),
  KEY `idx_sample_member_batch` (`batch_id`,`selected`,`task_id`),
  CONSTRAINT `fk_sample_member_batch` FOREIGN KEY (`batch_id`)
    REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_batch` (`batch_id`),
  CONSTRAINT `fk_sample_member_freeze` FOREIGN KEY (`freeze_id`)
    REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_task_freeze` (`freeze_id`),
  CONSTRAINT `fk_sample_member_workflow` FOREIGN KEY (`task_id`)
    REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Immutable full sampling audit roster, missing tasks included''',
    @qc_sampling_wrong_database);
PREPARE qc_sampling_ddl FROM @qc_sampling_sql;
EXECUTE qc_sampling_ddl;
DEALLOCATE PREPARE qc_sampling_ddl;

SET @qc_sampling_sql = IF(@qc_sampling_allowed,
    'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_review_task` (
  `review_task_id` BIGINT NOT NULL AUTO_INCREMENT,
  `batch_id` BIGINT NOT NULL,
  `freeze_id` BIGINT NOT NULL,
  `reviewer_id` BIGINT DEFAULT NULL COMMENT ''NULL means waiting for an eligible reviewer, never complete'',
  `status` VARCHAR(24) NOT NULL COMMENT ''PENDING_ASSIGNMENT/PENDING/COMPLETED'',
  `row_revision` BIGINT NOT NULL DEFAULT 0,
  `effective_deduct` DECIMAL(6,2) DEFAULT NULL,
  `effective_verdict_id` BIGINT DEFAULT NULL,
  `created_at` DATETIME(3) NOT NULL,
  `assigned_at` DATETIME(3) DEFAULT NULL,
  `completed_at` DATETIME(3) DEFAULT NULL,
  PRIMARY KEY (`review_task_id`),
  UNIQUE KEY `uk_sample_review_freeze` (`freeze_id`),
  KEY `idx_sample_review_batch` (`batch_id`,`review_task_id`),
  KEY `idx_sample_review_queue` (`reviewer_id`,`status`,`review_task_id`),
  KEY `idx_sample_review_unassigned` (`status`,`reviewer_id`,`review_task_id`),
  CONSTRAINT `fk_sample_review_batch` FOREIGN KEY (`batch_id`)
    REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_batch` (`batch_id`),
  CONSTRAINT `fk_sample_review_member` FOREIGN KEY (`freeze_id`)
    REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_member` (`freeze_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''One review per selected immutable freeze, assigned by the system''',
    @qc_sampling_wrong_database);
PREPARE qc_sampling_ddl FROM @qc_sampling_sql;
EXECUTE qc_sampling_ddl;
DEALLOCATE PREPARE qc_sampling_ddl;

-- Recover registrations made with the previous candidate before the cohort guard existed.
-- Only new sampling tables are populated; no workflow or task is changed and no draw occurs.
SET @qc_sampling_sql = IF(@qc_sampling_allowed,
    'INSERT INTO `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_batch`
      (policy_version,final_end_at,status,created_at)
     SELECT DISTINCT w.policy_version,w.final_end_at,''OPEN'',CURRENT_TIMESTAMP(3)
     FROM `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` w
     WHERE w.workflow_version=2
     ON DUPLICATE KEY UPDATE batch_id=batch_id', @qc_sampling_wrong_database);
PREPARE qc_sampling_ddl FROM @qc_sampling_sql;
EXECUTE qc_sampling_ddl;
DEALLOCATE PREPARE qc_sampling_ddl;

SET @qc_sampling_sql = IF(@qc_sampling_allowed,
    'INSERT INTO `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_member`
      (batch_id,task_id,org_id,item_id,assessment_year)
     SELECT b.batch_id,w.task_id,t.org_id,t.item_id,w.assessment_year
     FROM `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` w
     JOIN `ca_report_verify_20261202_closeout_v2`.`qc_it_task` t ON t.task_id=w.task_id
     JOIN `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_batch` b
       ON b.policy_version=w.policy_version AND b.final_end_at=w.final_end_at
     LEFT JOIN `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_member` m ON m.task_id=w.task_id
     WHERE w.workflow_version=2 AND b.status=''OPEN'' AND m.task_id IS NULL', @qc_sampling_wrong_database);
PREPARE qc_sampling_ddl FROM @qc_sampling_sql;
EXECUTE qc_sampling_ddl;
DEALLOCATE PREPARE qc_sampling_ddl;

-- A sealed cohort is never backfilled or redrawn; an inconsistent sealed pool requires diagnosis.
-- No tasks are activated, user roles changed, reviews drawn, or jobs enabled by this DDL.
-- Root-managed verdict/year migrations follow after these tables.
