-- Continuous annual records and immutable stage/final reference snapshots.
-- MySQL 5.7; only retained test DB is allowed, after workflow-mode columns exist.
-- No original database changes, business task conversion, scoring changes or jobs.
-- Back up first. DDL implicitly commits. Never run mysql --force.
SET @qc_annual_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_annual_stop='SELECT * FROM information_schema.qc_annual_material_wrong_database__STOP';
SET @qc_annual_sql=IF(@qc_annual_allowed,'DO 0',@qc_annual_stop);
PREPARE qc_annual_ddl FROM @qc_annual_sql;
EXECUTE qc_annual_ddl;
DEALLOCATE PREPARE qc_annual_ddl;
SET SESSION time_zone='+08:00';

SET @qc_annual_sql=IF(@qc_annual_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_collection` (
 `collection_task_id` BIGINT NOT NULL,
 `org_id` BIGINT NOT NULL,
 `item_id` BIGINT NOT NULL,
 `assessment_year` INT NOT NULL,
 `required_count` INT NOT NULL,
 `missing_per_record` DECIMAL(6,2) NOT NULL,
 `record_rule_json` JSON NOT NULL,
 `event_date_field` VARCHAR(64) DEFAULT NULL,
 PRIMARY KEY (`collection_task_id`),
 UNIQUE KEY `uk_annual_collection_identity` (`org_id`,`item_id`,`assessment_year`),
 CONSTRAINT `fk_annual_collection_workflow` FOREIGN KEY (`collection_task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Annual quota and per-record scoring snapshot''',@qc_annual_stop);
PREPARE qc_annual_ddl FROM @qc_annual_sql;
EXECUTE qc_annual_ddl;
DEALLOCATE PREPARE qc_annual_ddl;

SET @qc_annual_sql=IF(@qc_annual_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_record` (
 `record_id` BIGINT NOT NULL AUTO_INCREMENT,
 `collection_task_id` BIGINT NOT NULL,
 `latest_sub_id` BIGINT NOT NULL,
 `withdrawn` TINYINT(1) NOT NULL DEFAULT 0,
 `record_revision` BIGINT NOT NULL DEFAULT 0,
 `locked_sub_id` BIGINT DEFAULT NULL,
 `locked_review_task_id` BIGINT DEFAULT NULL,
 `locked_at` DATETIME(3) DEFAULT NULL,
 PRIMARY KEY (`record_id`),
 KEY `idx_annual_record_collection` (`collection_task_id`,`record_id`),
 CONSTRAINT `fk_annual_record_collection` FOREIGN KEY (`collection_task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_collection` (`collection_task_id`),
 CONSTRAINT `fk_annual_record_latest` FOREIGN KEY (`latest_sub_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_submission` (`sub_id`),
 CONSTRAINT `fk_annual_record_locked_sub` FOREIGN KEY (`locked_sub_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_submission` (`sub_id`),
 CONSTRAINT `fk_annual_record_locked_review` FOREIGN KEY (`locked_review_task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_review_task` (`review_task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''One real annual session or case with immutable submitted versions''',@qc_annual_stop);
PREPARE qc_annual_ddl FROM @qc_annual_sql;
EXECUTE qc_annual_ddl;
DEALLOCATE PREPARE qc_annual_ddl;

SET @qc_annual_sql=IF(@qc_annual_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_record_event` (
 `event_id` BIGINT NOT NULL AUTO_INCREMENT,
 `record_id` BIGINT NOT NULL,
 `record_revision` BIGINT NOT NULL,
 `sub_id` BIGINT NOT NULL,
 `action` VARCHAR(16) NOT NULL,
 `effective_at` DATETIME(3) NOT NULL,
 `actor_id` BIGINT DEFAULT NULL,
 PRIMARY KEY (`event_id`),
 UNIQUE KEY `uk_annual_record_revision` (`record_id`,`record_revision`),
 KEY `idx_annual_event_cutoff` (`record_id`,`effective_at`,`record_revision`),
 KEY `idx_annual_event_submission` (`sub_id`,`action`),
 CONSTRAINT `fk_annual_event_record` FOREIGN KEY (`record_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_record` (`record_id`),
 CONSTRAINT `fk_annual_event_submission` FOREIGN KEY (`sub_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_submission` (`sub_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Append-only record actions for delayed-job as-of cutoff reconstruction''',@qc_annual_stop);
PREPARE qc_annual_ddl FROM @qc_annual_sql;
EXECUTE qc_annual_ddl;
DEALLOCATE PREPARE qc_annual_ddl;

SET @qc_annual_sql=IF(@qc_annual_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_snapshot_record` (
 `freeze_id` BIGINT NOT NULL,
 `record_id` BIGINT NOT NULL,
 `sub_id` BIGINT NOT NULL,
 `initial_deduct` DECIMAL(6,2) NOT NULL,
 PRIMARY KEY (`freeze_id`,`record_id`),
 KEY `idx_annual_snapshot_record_version` (`record_id`,`sub_id`,`freeze_id`),
 CONSTRAINT `fk_annual_snapshot_freeze` FOREIGN KEY (`freeze_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_task_freeze` (`freeze_id`),
 CONSTRAINT `fk_annual_snapshot_record` FOREIGN KEY (`record_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_record` (`record_id`),
 CONSTRAINT `fk_annual_snapshot_submission` FOREIGN KEY (`sub_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_submission` (`sub_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Immutable per-stage or final references to exact annual record versions''',@qc_annual_stop);
PREPARE qc_annual_ddl FROM @qc_annual_sql;
EXECUTE qc_annual_ddl;
DEALLOCATE PREPARE qc_annual_ddl;
