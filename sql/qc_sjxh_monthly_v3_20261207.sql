-- Additive monthly active-reporting channel. No existing event, task or score is converted.
CREATE TABLE IF NOT EXISTS qc_it_sjxh_month (
 task_id BIGINT NOT NULL PRIMARY KEY,assessment_year INT NOT NULL,org_id BIGINT NOT NULL,
 submission_month CHAR(7) NOT NULL,opening_date DATE NOT NULL,normal_due_date DATE NOT NULL,
 final_end_at DATETIME(3) NOT NULL,created_at DATETIME(3) NOT NULL,
 UNIQUE KEY uk_sjxh_org_month(assessment_year,org_id,submission_month)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_sjxh_month_event (
 event_id BIGINT NOT NULL PRIMARY KEY,task_id BIGINT NOT NULL,first_submitted_at DATETIME(3) NOT NULL,
 KEY idx_sjxh_month_event_task(task_id,event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
