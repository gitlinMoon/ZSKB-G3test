-- Workflow modes; apply BEFORE annual collection/control DDL. Back up retained test DB first.
SET @qc_annual_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_annual_stop='SELECT * FROM information_schema.qc_annual_workflow_wrong_database__STOP';
SET @qc_annual_sql=IF(@qc_annual_allowed,'DO 0',@qc_annual_stop);
PREPARE qc_annual_ddl FROM @qc_annual_sql;
EXECUTE qc_annual_ddl;
DEALLOCATE PREPARE qc_annual_ddl;

SET @qc_annual_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ca_report_verify_20261202_closeout_v2' AND table_name='qc_it_workflow_task' AND column_name='scoring_mode');
SET @qc_annual_sql=IF(@qc_annual_allowed,IF(@qc_annual_exists=0,'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` ADD COLUMN scoring_mode VARCHAR(24) NOT NULL DEFAULT ''BATCH''','DO 0'),@qc_annual_stop);
PREPARE qc_annual_ddl FROM @qc_annual_sql;
EXECUTE qc_annual_ddl;
DEALLOCATE PREPARE qc_annual_ddl;

SET @qc_annual_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ca_report_verify_20261202_closeout_v2' AND table_name='qc_it_workflow_task' AND column_name='assessment_phase');
SET @qc_annual_sql=IF(@qc_annual_allowed,IF(@qc_annual_exists=0,'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` ADD COLUMN assessment_phase VARCHAR(16) NOT NULL DEFAULT ''BATCH''','DO 0'),@qc_annual_stop);
PREPARE qc_annual_ddl FROM @qc_annual_sql;
EXECUTE qc_annual_ddl;
DEALLOCATE PREPARE qc_annual_ddl;

SET @qc_annual_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ca_report_verify_20261202_closeout_v2' AND table_name='qc_it_workflow_task' AND column_name='collection_task_id');
SET @qc_annual_sql=IF(@qc_annual_allowed,IF(@qc_annual_exists=0,'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_workflow_task` ADD COLUMN collection_task_id BIGINT DEFAULT NULL','DO 0'),@qc_annual_stop);
PREPARE qc_annual_ddl FROM @qc_annual_sql;
EXECUTE qc_annual_ddl;
DEALLOCATE PREPARE qc_annual_ddl;
