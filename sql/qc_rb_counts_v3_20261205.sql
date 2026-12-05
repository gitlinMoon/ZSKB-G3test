-- Dormant RB candidate input/audit only. This migration does not enable RB tasks, scoring or rules.
CREATE TABLE IF NOT EXISTS qc_it_rb_baseline(
 task_id BIGINT NOT NULL PRIMARY KEY,expected_reports INT NOT NULL,row_revision BIGINT NOT NULL,
 updated_by BIGINT NOT NULL,updated_at DATETIME NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_rb_baseline_audit(
 task_id BIGINT NOT NULL,row_revision BIGINT NOT NULL,before_expected_reports INT NULL,
 after_expected_reports INT NOT NULL,actor_id BIGINT NOT NULL,accepted_at DATETIME NOT NULL,reason VARCHAR(1000) NOT NULL,
 PRIMARY KEY(task_id,row_revision)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
