-- Additive only, original task/material tables remain intact.
CREATE TABLE IF NOT EXISTS qc_it_channel_plan (
 assessment_year INT NOT NULL PRIMARY KEY,plan_hash CHAR(64) NOT NULL,config_json JSON NOT NULL,created_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_channel_plan_task (
 assessment_year INT NOT NULL,org_id BIGINT NOT NULL,item_code VARCHAR(16) NOT NULL,period_code VARCHAR(16) NOT NULL,task_id BIGINT NOT NULL,
 PRIMARY KEY(assessment_year,org_id,item_code,period_code),UNIQUE KEY uk_channel_task(task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
