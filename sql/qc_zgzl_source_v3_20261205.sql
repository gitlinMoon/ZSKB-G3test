-- Source events, obligations and history reuse the guarded dynamic V2 tables. Only a local reminder is added.
SET @qc_corrective_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_corrective_sql=IF(@qc_corrective_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_corrective_reminder` (
 `obligation_id` BIGINT NOT NULL,
 `task_id` BIGINT NOT NULL,
 `remind_date` DATE NOT NULL,
 `created_at` DATETIME(3) NOT NULL,
 PRIMARY KEY (`obligation_id`), UNIQUE KEY `uk_corrective_reminder_task` (`task_id`),
 CONSTRAINT `fk_corrective_reminder_obligation` FOREIGN KEY (`obligation_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_dynamic_obligation` (`obligation_id`),
 CONSTRAINT `fk_corrective_reminder_task` FOREIGN KEY (`task_id`) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''Source-generated corrective obligation due-minus-three internal reminder''','SELECT * FROM information_schema.qc_corrective_wrong_database__STOP');
PREPARE qc_corrective_ddl FROM @qc_corrective_sql;
EXECUTE qc_corrective_ddl;
DEALLOCATE PREPARE qc_corrective_ddl;
