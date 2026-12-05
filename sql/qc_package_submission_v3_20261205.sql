-- Ordinary package and annual P2 grouping only. No old task, material, assignment or score is converted.
SET @qc_package_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_package_stop='SELECT * FROM information_schema.qc_package_wrong_database__STOP';
SET @qc_package_sql=IF(@qc_package_allowed,'DO 0',@qc_package_stop);
PREPARE qc_package_ddl FROM @qc_package_sql;
EXECUTE qc_package_ddl;
DEALLOCATE PREPARE qc_package_ddl;
SET @qc_package_sql=IF(@qc_package_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_package` (
 `package_id` BIGINT NOT NULL AUTO_INCREMENT,
 `org_id` BIGINT NOT NULL,
 `assessment_year` INT NOT NULL,
 `period_key` VARCHAR(64) NOT NULL,
 `config_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `created_at` DATETIME(3) NOT NULL,
 PRIMARY KEY (`package_id`),
 UNIQUE KEY `uk_annual_package_identity` (`org_id`,`assessment_year`,`period_key`),
 CONSTRAINT `fk_annual_package_year` FOREIGN KEY (`assessment_year`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''P2 annual collections, never an additional case or score batch''',@qc_package_stop);
PREPARE qc_package_ddl FROM @qc_package_sql;
EXECUTE qc_package_ddl;
DEALLOCATE PREPARE qc_package_ddl;
SET @qc_package_sql=IF(@qc_package_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_package_member` (
 `package_id` BIGINT NOT NULL,
 `anchor_id` BIGINT NOT NULL,
 PRIMARY KEY (`package_id`,`anchor_id`),
 UNIQUE KEY `uk_annual_package_anchor` (`anchor_id`),
 CONSTRAINT `fk_annual_package_member_package` FOREIGN KEY (`package_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_package` (`package_id`),
 CONSTRAINT `fk_annual_package_member_anchor` FOREIGN KEY (`anchor_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_collection` (`collection_task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Trusted ZHLC and LZDG final anchors; current assignees split display''',@qc_package_stop);
PREPARE qc_package_ddl FROM @qc_package_sql;
EXECUTE qc_package_ddl;
DEALLOCATE PREPARE qc_package_ddl;
SET @qc_package_sql=IF(@qc_package_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_package_request` (
 `request_id` BIGINT NOT NULL AUTO_INCREMENT,
 `package_id` BIGINT NOT NULL,
 `actor_id` BIGINT NOT NULL,
 `request_key` VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `request_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `group_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `request_payload_json` JSON NOT NULL,
 `result_json` JSON NOT NULL,
 `created_at` DATETIME(3) NOT NULL,
 PRIMARY KEY (`request_id`),
 UNIQUE KEY `uk_annual_package_request` (`package_id`,`actor_id`,`request_key`),
 CONSTRAINT `fk_annual_package_request_package` FOREIGN KEY (`package_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_package` (`package_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Atomic changes to real annual records with stable operation keys''',@qc_package_stop);
PREPARE qc_package_ddl FROM @qc_package_sql;
EXECUTE qc_package_ddl;
DEALLOCATE PREPARE qc_package_ddl;
SET @qc_package_sql=IF(@qc_package_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_package_batch` (
 `batch_id` BIGINT NOT NULL AUTO_INCREMENT,
 `package_code` VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `package_name` VARCHAR(100) NOT NULL,
 `org_id` BIGINT NOT NULL,
 `assessment_year` INT NOT NULL,
 `period_key` VARCHAR(64) NOT NULL,
 `opening_date` DATE NOT NULL,
 `normal_due_date` DATE NOT NULL,
 `final_end_at` DATETIME(3) NOT NULL,
 `config_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `created_at` DATETIME(3) NOT NULL,
 PRIMARY KEY (`batch_id`),
 UNIQUE KEY `uk_package_identity` (`org_id`,`assessment_year`,`package_code`,`period_key`),
 CONSTRAINT `fk_package_year` FOREIGN KEY (`assessment_year`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Immutable ordinary package checking batch; assignee grouping is live''',@qc_package_stop);
PREPARE qc_package_ddl FROM @qc_package_sql;
EXECUTE qc_package_ddl;
DEALLOCATE PREPARE qc_package_ddl;
SET @qc_package_sql=IF(@qc_package_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_package_member` (
 `batch_id` BIGINT NOT NULL,
 `task_id` BIGINT NOT NULL,
 PRIMARY KEY (`batch_id`,`task_id`),
 UNIQUE KEY `uk_package_task` (`task_id`),
 CONSTRAINT `fk_package_member_batch` FOREIGN KEY (`batch_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_package_batch` (`batch_id`),
 CONSTRAINT `fk_package_member_task` FOREIGN KEY (`task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Server-generated task roster; no client-selected omission''',@qc_package_stop);
PREPARE qc_package_ddl FROM @qc_package_sql;
EXECUTE qc_package_ddl;
DEALLOCATE PREPARE qc_package_ddl;
SET @qc_package_sql=IF(@qc_package_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_package_request` (
 `request_id` BIGINT NOT NULL AUTO_INCREMENT,
 `batch_id` BIGINT NOT NULL,
 `actor_id` BIGINT NOT NULL,
 `request_key` VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `action` VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `request_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `group_hash` CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 `result_json` JSON NOT NULL,
 `created_at` DATETIME(3) NOT NULL,
 PRIMARY KEY (`request_id`),
 UNIQUE KEY `uk_package_request` (`batch_id`,`actor_id`,`request_key`),
 CONSTRAINT `fk_package_request_batch` FOREIGN KEY (`batch_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_package_batch` (`batch_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Atomic submit/withdraw receipts; exact replay never adds child versions''',@qc_package_stop);
PREPARE qc_package_ddl FROM @qc_package_sql;
EXECUTE qc_package_ddl;
DEALLOCATE PREPARE qc_package_ddl;
