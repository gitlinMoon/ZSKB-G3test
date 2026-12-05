-- New isolated real-time event records. Historical task/submission rows are not converted.
CREATE TABLE IF NOT EXISTS qc_it_sjxh_org(org_id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_sjxh_event(
 event_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,org_id BIGINT NOT NULL,occurred_on DATE NOT NULL,
 latest_version_id BIGINT NULL,row_revision BIGINT NOT NULL,withdrawn TINYINT NOT NULL DEFAULT 0,
 created_by BIGINT NOT NULL,late_after_archive TINYINT NOT NULL DEFAULT 0,KEY ix_sjxh_org_day(org_id,occurred_on)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_sjxh_version(
 version_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,event_id BIGINT NOT NULL,revision_no BIGINT NOT NULL,
 action VARCHAR(16) NOT NULL,values_json JSON NOT NULL,form_json JSON NOT NULL,accepted_at DATETIME NOT NULL,actor_id BIGINT NOT NULL,
 UNIQUE KEY uk_sjxh_version(event_id,revision_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_sjxh_request(
 org_id BIGINT NOT NULL,actor_id BIGINT NOT NULL,request_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) NOT NULL,result_json JSON NOT NULL,PRIMARY KEY(org_id,actor_id,request_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_sjxh_check(
 task_id BIGINT NOT NULL PRIMARY KEY,org_id BIGINT NOT NULL,coverage_start DATE NOT NULL,coverage_end DATE NOT NULL,
 final_end_at DATETIME(3) NOT NULL,prepared_at DATETIME(3) NULL,summary_sub_id BIGINT NULL,
 record_rule_json JSON NOT NULL,link_rule_json JSON NOT NULL,KEY ix_sjxh_check_org(org_id,final_end_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_sjxh_snapshot(
 task_id BIGINT NOT NULL,event_id BIGINT NOT NULL,version_id BIGINT NOT NULL,initial_detail_json JSON NOT NULL,
 PRIMARY KEY(task_id,event_id),UNIQUE KEY uk_sjxh_event_once(event_id),KEY ix_sjxh_snapshot_version(version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_sjxh_attachment(
 attachment_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,org_id BIGINT NOT NULL,uploaded_by BIGINT NOT NULL,
 file_name VARCHAR(255) NOT NULL,file_path VARCHAR(500) NOT NULL,file_size BIGINT NOT NULL,sha256 CHAR(64) NOT NULL,created_at DATETIME NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS qc_it_sjxh_version_attachment(
 version_id BIGINT NOT NULL,attachment_id BIGINT NOT NULL,PRIMARY KEY(version_id,attachment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
