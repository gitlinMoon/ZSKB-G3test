-- Apply only to the backed-up retained test DB. No old score/task is rewritten.
SET @qc_channel_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_channel_stop='SELECT * FROM information_schema.qc_channel_wrong_database__STOP';
SET @qc_channel_exists=(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='qc_it_workflow_year' AND column_name='dynamic_source_enabled');
SET @qc_channel_sql=IF(@qc_channel_allowed,IF(@qc_channel_exists=0,'ALTER TABLE qc_it_workflow_year ADD COLUMN dynamic_source_enabled TINYINT NOT NULL DEFAULT 0','DO 0'),@qc_channel_stop);
PREPARE qc_channel_ddl FROM @qc_channel_sql;
EXECUTE qc_channel_ddl;
DEALLOCATE PREPARE qc_channel_ddl;
