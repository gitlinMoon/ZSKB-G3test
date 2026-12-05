-- V3 component verdicts; preserves V2/legacy rows and does not activate any tasks or job.
SET @qc_v3_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_v3_stop='SELECT * FROM information_schema.qc_component_wrong_database__STOP';
SET @qc_v3_sql=IF(@qc_v3_allowed,'DO 0',@qc_v3_stop);
PREPARE qc_v3_ddl FROM @qc_v3_sql;
EXECUTE qc_v3_ddl;
DEALLOCATE PREPARE qc_v3_ddl;
SET @qc_v3_sql=IF(@qc_v3_allowed AND NOT EXISTS(
 SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='qc_it_annual_collection' AND column_name='declaration_json'),
 'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_collection` ADD COLUMN `declaration_json` JSON NULL COMMENT ''Append-only non-counting annual declarations; frozen by cutoff''',
 IF(@qc_v3_allowed,'DO 0',@qc_v3_stop));
PREPARE qc_v3_ddl FROM @qc_v3_sql;
EXECUTE qc_v3_ddl;
DEALLOCATE PREPARE qc_v3_ddl;
SET @qc_v3_sql=IF(@qc_v3_allowed AND NOT EXISTS(
 SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='qc_it_sample_verdict' AND column_name='component_detail_json'),
 'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_sample_verdict` ADD COLUMN `component_detail_json` JSON NULL COMMENT ''V3 immutable complete final component facts; V2 NULL''',
 IF(@qc_v3_allowed,'DO 0',@qc_v3_stop));
PREPARE qc_v3_ddl FROM @qc_v3_sql;
EXECUTE qc_v3_ddl;
DEALLOCATE PREPARE qc_v3_ddl;
SET @qc_v3_sql=IF(@qc_v3_allowed AND NOT EXISTS(
 SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='qc_it_annual_record_verdict' AND column_name='component_detail_json'),
 'ALTER TABLE `ca_report_verify_20261202_closeout_v2`.`qc_it_annual_record_verdict` ADD COLUMN `component_detail_json` JSON NULL COMMENT ''V3 complete final facts for this exact record/sub version''',
 IF(@qc_v3_allowed,'DO 0',@qc_v3_stop));
PREPARE qc_v3_ddl FROM @qc_v3_sql;
EXECUTE qc_v3_ddl;
DEALLOCATE PREPARE qc_v3_ddl;
