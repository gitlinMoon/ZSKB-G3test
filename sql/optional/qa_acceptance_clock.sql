-- Local QA only for @Profile("qc-acceptance"), never execute in production.
SET NAMES utf8mb4;

-- Local QA only. This profile is disabled in normal installations.
CREATE TABLE IF NOT EXISTS qc_it_acceptance_clock (
  clock_id TINYINT NOT NULL PRIMARY KEY,
  business_at DATETIME NOT NULL,
  CONSTRAINT ck_qc_acceptance_singleton CHECK (clock_id=1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
