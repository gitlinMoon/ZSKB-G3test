-- Additive immutable RB calendar only. Does not enable a plan or modify old baselines/materials/scores.
CREATE TABLE IF NOT EXISTS qc_it_rb_calendar(
 task_id BIGINT NOT NULL PRIMARY KEY,assessment_year INT NOT NULL,quarter_no TINYINT NOT NULL,
 coverage_start DATE NOT NULL,coverage_end DATE NOT NULL,expected_reports INT NOT NULL,
 calendar_json JSON NOT NULL,calendar_hash CHAR(64) NOT NULL,created_at DATETIME(3) NOT NULL,
 KEY idx_rb_year_quarter(assessment_year,quarter_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
