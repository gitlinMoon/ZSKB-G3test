-- Run once, after backup. MySQL 5.7 DDL commits implicitly.
-- Existing IDs/material/reviews are preserved. Legacy snapshots stay NULL.
ALTER TABLE qc_it_task ADD COLUMN row_revision BIGINT NOT NULL DEFAULT 0;
ALTER TABLE qc_it_submission
    DROP INDEX uk_task,
    ADD COLUMN version_no INT NOT NULL DEFAULT 1,
    ADD COLUMN request_key VARCHAR(64) NULL,
    ADD COLUMN request_hash CHAR(64) NULL,
    ADD COLUMN form_snapshot_json MEDIUMTEXT NULL,
    ADD COLUMN rule_snapshot_json MEDIUMTEXT NULL,
    ADD COLUMN withdrawn_by BIGINT NULL,
    ADD COLUMN withdrawn_time DATETIME NULL,
    ADD UNIQUE KEY uk_task_version(task_id, version_no),
    ADD UNIQUE KEY uk_task_request(task_id, request_key);
ALTER TABLE qc_it_attachment ADD COLUMN task_id BIGINT NULL;
UPDATE qc_it_attachment a JOIN qc_it_submission s ON a.biz_type='submission' AND a.biz_id=s.sub_id
SET a.task_id=s.task_id WHERE a.task_id IS NULL;
CREATE TABLE qc_it_submission_attachment (
    sub_id BIGINT NOT NULL,
    att_id BIGINT NOT NULL,
    field_key VARCHAR(32) NOT NULL,
    PRIMARY KEY(sub_id, att_id),
    KEY idx_attachment(att_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable material-version attachment references';
INSERT INTO qc_it_submission_attachment(sub_id,att_id,field_key)
SELECT s.sub_id,a.att_id,a.field_key FROM qc_it_attachment a
JOIN qc_it_submission s ON a.biz_type='submission' AND a.biz_id=s.sub_id;
