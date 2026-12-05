-- Explicit 2026 schedule activation. Back up the test database before applying.
-- These three tables do not replace, update, or convert any historical task or material.
-- persist() creates the 33 ordinary-item schedule only; four paused/special adapters remain blockers.
CREATE TABLE IF NOT EXISTS qc_it_schedule_plan (
    assessment_year SMALLINT NOT NULL,
    revision VARCHAR(40) NOT NULL,
    config_hash CHAR(64) NOT NULL,
    org_scope_hash CHAR(64) NOT NULL,
    org_scope_json LONGTEXT NOT NULL,
    expected_task_count INT NOT NULL,
    blockers_json LONGTEXT NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    activated_at DATETIME(3) NULL,
    PRIMARY KEY (assessment_year)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Explicit schedule immutable activation fence';

CREATE TABLE IF NOT EXISTS qc_it_schedule_registration (
    registration_id BIGINT NOT NULL AUTO_INCREMENT,
    assessment_year SMALLINT NOT NULL,
    org_id BIGINT NOT NULL,
    batch_key VARCHAR(100) NOT NULL,
    task_id BIGINT NOT NULL,
    item_code VARCHAR(32) NOT NULL,
    variant VARCHAR(40) NOT NULL,
    phase VARCHAR(16) NOT NULL,
    config_hash CHAR(64) NOT NULL,
    snapshot_json LONGTEXT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (registration_id),
    UNIQUE KEY uk_schedule_org_batch (assessment_year,org_id,batch_key),
    UNIQUE KEY uk_schedule_task (task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='New task registration, never an old task migration';

CREATE TABLE IF NOT EXISTS qc_it_schedule_reminder (
    reminder_id BIGINT NOT NULL AUTO_INCREMENT,
    task_id BIGINT NOT NULL,
    remind_date DATE NOT NULL,
    ready_at DATETIME(3) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PLANNED',
    released_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (reminder_id),
    UNIQUE KEY uk_schedule_reminder (task_id,remind_date),
    KEY ix_schedule_reminder_due (status,ready_at,reminder_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Internal schedule reminders; no external message delivery';
