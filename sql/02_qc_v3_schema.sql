SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_assignment` (
  `assign_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `org_id` bigint(20) NOT NULL,
  `item_id` bigint(20) NOT NULL COMMENT '到事项级；包内事项分配后仍按事项推给各自填写人',
  `assignee_id` bigint(20) NOT NULL COMMENT '填写人 sys_user.user_id',
  `assigner_id` bigint(20) NOT NULL COMMENT '分配人（机构负责人）',
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`assign_id`),
  UNIQUE KEY `uk_org_item` (`org_id`,`item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='事项分配';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_attachment` (
  `att_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `biz_type` varchar(16) NOT NULL COMMENT 'submission/zgzl',
  `biz_id` bigint(20) NOT NULL COMMENT 'sub_id 或 zgzl_id',
  `field_key` varchar(32) NOT NULL COMMENT '对应表单字段key',
  `file_name` varchar(255) NOT NULL,
  `file_path` varchar(500) NOT NULL COMMENT '磁盘相对路径，按 org/年月 归档',
  `file_size` bigint(20) DEFAULT NULL,
  `mime` varchar(255) DEFAULT NULL,
  `sha1` char(40) DEFAULT NULL,
  `upload_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `org_id` bigint(20) DEFAULT NULL COMMENT '上传所属机构；旧记录读取时由业务关系核实',
  `uploaded_by` bigint(20) DEFAULT NULL COMMENT '上传人；未提交附件仅上传人可使用',
  `task_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`att_id`),
  KEY `idx_biz` (`biz_type`,`biz_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='附件';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_form_def` (
  `form_id` varchar(16) NOT NULL COMMENT '表单ID，如 F_P1/F_MMSQ/F_SJXH',
  `name` varchar(64) NOT NULL,
  `type` varchar(16) NOT NULL COMMENT 'package合并包/standalone单项/ledger在线台账',
  `always_on` char(1) NOT NULL DEFAULT '0' COMMENT '1=常驻入口（数据销毁/整改台账），不按日历生成任务',
  `form_json` mediumtext NOT NULL COMMENT '字段定义：{fields:[{key,label,type,required,options,columns,tip}]}',
  `version` int(11) NOT NULL DEFAULT '1' COMMENT '版本号，改字段+1，旧提交按version渲染',
  `status` char(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`form_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='表单定义';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_item` (
  `item_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `no` int(11) NOT NULL COMMENT '检查项序号1-37',
  `code` varchar(16) NOT NULL COMMENT '事项代码，如 MMSQ/BF',
  `name` varchar(128) NOT NULL,
  `category` varchar(32) NOT NULL COMMENT '账号与权限/变更控制/运维备份/数据安全隐私/应急灾备/机房物理/日常专项',
  `channel` varchar(16) NOT NULL COMMENT '钉钉-填报/钉钉-拍照/OA+钉钉/邮件',
  `auto_level` char(1) NOT NULL COMMENT 'A全自动判分/B自动记录+抽验/C现场',
  `score` decimal(6,2) NOT NULL COMMENT '分值',
  `freq_text` varchar(128) NOT NULL COMMENT '频次描述（展示用）',
  `form_id` varchar(16) DEFAULT NULL COMMENT '对应 qc_it_form_def.form_id；BF邮件通道为空',
  `scoring_full` varchar(512) DEFAULT NULL COMMENT '满分条件',
  `scoring_deduct` varchar(512) DEFAULT NULL COMMENT '扣分规则',
  `rule_json` text COMMENT '机器判分规则JSON（A级；NULL=无规则落待复核）',
  `dashboard_metric` varchar(128) DEFAULT NULL COMMENT '看板实时指标',
  `status` char(1) NOT NULL DEFAULT '0' COMMENT '0启用 1停用',
  PRIMARY KEY (`item_id`),
  UNIQUE KEY `uk_code` (`code`),
  UNIQUE KEY `uk_no` (`no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='检查事项定义（37项）';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_org` (
  `org_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '机构ID',
  `dept_id` bigint(20) NOT NULL COMMENT '对应 sys_dept.dept_id',
  `org_code` varchar(16) NOT NULL COMMENT '机构编号，如 CA011',
  `org_name` varchar(64) NOT NULL COMMENT '机构全称',
  `leader_id` bigint(20) DEFAULT NULL COMMENT '总填写负责人 sys_user.user_id',
  `status` char(1) NOT NULL DEFAULT '0' COMMENT '0正常 1停用',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`org_id`),
  UNIQUE KEY `uk_org_code` (`org_code`),
  KEY `idx_dept` (`dept_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='机构扩展信息';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_submission` (
  `sub_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `task_id` bigint(20) NOT NULL,
  `form_version` int(11) NOT NULL COMMENT '提交时表单版本',
  `values_json` mediumtext NOT NULL COMMENT '填报值 {field_key: value}；photo/file 字段存附件ID数组',
  `status` varchar(16) NOT NULL DEFAULT '已提交' COMMENT '已提交/待复核/复核通过/复核扣分',
  `submit_source` varchar(16) NOT NULL DEFAULT 'dingtalk' COMMENT 'dingtalk H5/pc/email',
  `submitted_by` bigint(20) NOT NULL,
  `submitted_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `version_no` int(11) NOT NULL DEFAULT '1',
  `request_key` varchar(64) DEFAULT NULL,
  `request_hash` char(64) DEFAULT NULL,
  `form_snapshot_json` mediumtext,
  `rule_snapshot_json` mediumtext,
  `withdrawn_by` bigint(20) DEFAULT NULL,
  `withdrawn_time` datetime DEFAULT NULL,
  PRIMARY KEY (`sub_id`),
  UNIQUE KEY `uk_task_version` (`task_id`,`version_no`),
  UNIQUE KEY `uk_task_request` (`task_id`,`request_key`),
  KEY `idx_submitter` (`submitted_by`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='提交记录';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_submission_attachment` (
  `sub_id` bigint(20) NOT NULL,
  `att_id` bigint(20) NOT NULL,
  `field_key` varchar(32) NOT NULL,
  PRIMARY KEY (`sub_id`,`att_id`),
  KEY `idx_attachment` (`att_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable material-version attachment references';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_task` (
  `task_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `org_id` bigint(20) NOT NULL,
  `item_id` bigint(20) NOT NULL,
  `form_id` varchar(16) DEFAULT NULL,
  `period_key` varchar(32) NOT NULL COMMENT '期间标识：2026 / 2026-Q1 / 2026-10 / 2026-MM-特权10月',
  `batch` varchar(32) DEFAULT NULL COMMENT '历史批次名',
  `due_date` date NOT NULL COMMENT '截止日',
  `remind_at` datetime DEFAULT NULL COMMENT '计划提醒时间',
  `status` varchar(16) NOT NULL DEFAULT '待填报' COMMENT '待填报/已提交/待复核/已计分/已逾期',
  `assignee_id` bigint(20) DEFAULT NULL COMMENT '冗余提交时点填写人，快照',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  `row_revision` bigint(20) NOT NULL DEFAULT '0',
  PRIMARY KEY (`task_id`),
  UNIQUE KEY `uk_org_item_period` (`org_id`,`item_id`,`period_key`),
  KEY `idx_due` (`due_date`,`status`),
  KEY `idx_org_status` (`org_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='填报任务实例';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_task_freeze` (
  `freeze_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `task_id` bigint(20) NOT NULL,
  `frozen_sub_id` bigint(20) DEFAULT NULL COMMENT 'NULL for missing or latest-withdrawn material',
  `frozen_at` datetime(3) NOT NULL,
  `freeze_reason` varchar(16) NOT NULL COMMENT 'SUBMITTED/MISSING/WITHDRAWN; validated by service',
  `form_snapshot_json` json DEFAULT NULL,
  `rule_snapshot_json` json NOT NULL,
  `values_snapshot_json` json DEFAULT NULL,
  `initial_deduct` decimal(6,2) NOT NULL,
  `initial_detail_json` json NOT NULL,
  `processed_at` datetime(3) NOT NULL,
  PRIMARY KEY (`freeze_id`),
  UNIQUE KEY `uk_freeze_task` (`task_id`),
  KEY `idx_freeze_submission` (`frozen_sub_id`),
  CONSTRAINT `fk_qc_freeze_submission` FOREIGN KEY (`frozen_sub_id`) REFERENCES `qc_it_submission` (`sub_id`),
  CONSTRAINT `fk_qc_freeze_workflow` FOREIGN KEY (`task_id`) REFERENCES `qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable V2 task material and initial verdict freeze';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_workflow_task` (
  `task_id` bigint(20) NOT NULL COMMENT 'Existing task; row presence opts this task into V2',
  `workflow_version` int(11) NOT NULL DEFAULT '2',
  `assessment_year` int(11) NOT NULL,
  `opening_date` date DEFAULT NULL,
  `normal_due_date` date NOT NULL,
  `late_enabled` tinyint(1) NOT NULL,
  `grace_days` int(11) NOT NULL COMMENT '0 disables extension regardless of switch',
  `final_end_at` datetime(3) NOT NULL COMMENT 'Exclusive boundary in Asia/Shanghai local time',
  `source_kind` varchar(32) NOT NULL DEFAULT 'FORM',
  `source_id` bigint(20) DEFAULT NULL,
  `policy_version` varchar(32) NOT NULL DEFAULT 'V2',
  `initial_rule_json` json NOT NULL COMMENT 'Explicit validated initial scoring policy; no implicit full score rule',
  `full_score_snapshot` decimal(6,2) NOT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `scoring_mode` varchar(24) NOT NULL DEFAULT 'BATCH',
  `assessment_phase` varchar(16) NOT NULL DEFAULT 'BATCH',
  `collection_task_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`task_id`),
  UNIQUE KEY `uk_workflow_source` (`source_kind`,`source_id`),
  KEY `idx_workflow_ready` (`workflow_version`,`final_end_at`,`task_id`),
  KEY `idx_workflow_year` (`assessment_year`,`final_end_at`),
  CONSTRAINT `fk_qc_workflow_task` FOREIGN KEY (`task_id`) REFERENCES `qc_it_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='V2 task window and initial scoring policy snapshot';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sample_batch` (
  `batch_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `policy_version` varchar(32) NOT NULL,
  `final_end_at` datetime(3) NOT NULL COMMENT 'Exact exclusive cutoff, Asia/Shanghai',
  `status` varchar(16) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/SEALED; batch lock guards workflow registration',
  `registered_size` int(11) DEFAULT NULL COMMENT 'All registered tasks including missing material',
  `population_size` int(11) DEFAULT NULL COMMENT 'Eligible freezes with material',
  `sample_size` int(11) DEFAULT NULL,
  `seed` bigint(20) DEFAULT NULL,
  `algorithm` varchar(64) DEFAULT NULL,
  `population_hash` char(64) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL,
  `sealed_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`batch_id`),
  UNIQUE KEY `uk_sample_cutoff` (`policy_version`,`final_end_at`),
  KEY `idx_sample_ready` (`status`,`final_end_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Persistent global same-final-cutoff cohort, draw exactly once';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sample_member` (
  `member_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `batch_id` bigint(20) NOT NULL,
  `task_id` bigint(20) NOT NULL,
  `freeze_id` bigint(20) DEFAULT NULL COMMENT 'NULL while OPEN cohort awaits freezing',
  `org_id` bigint(20) NOT NULL,
  `item_id` bigint(20) NOT NULL,
  `assessment_year` int(11) NOT NULL,
  `eligible` tinyint(1) DEFAULT NULL,
  `selected` tinyint(1) DEFAULT NULL,
  PRIMARY KEY (`member_id`),
  UNIQUE KEY `uk_sample_member_task` (`task_id`),
  UNIQUE KEY `uk_sample_member_freeze` (`freeze_id`),
  KEY `idx_sample_member_batch` (`batch_id`,`selected`,`task_id`),
  CONSTRAINT `fk_sample_member_batch` FOREIGN KEY (`batch_id`) REFERENCES `qc_it_sample_batch` (`batch_id`),
  CONSTRAINT `fk_sample_member_freeze` FOREIGN KEY (`freeze_id`) REFERENCES `qc_it_task_freeze` (`freeze_id`),
  CONSTRAINT `fk_sample_member_workflow` FOREIGN KEY (`task_id`) REFERENCES `qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable full sampling audit roster, missing tasks included';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sample_review_task` (
  `review_task_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `batch_id` bigint(20) NOT NULL,
  `freeze_id` bigint(20) NOT NULL,
  `reviewer_id` bigint(20) DEFAULT NULL COMMENT 'NULL means waiting for an eligible reviewer, never complete',
  `status` varchar(24) NOT NULL COMMENT 'PENDING_ASSIGNMENT/PENDING/COMPLETED',
  `row_revision` bigint(20) NOT NULL DEFAULT '0',
  `effective_deduct` decimal(6,2) DEFAULT NULL,
  `effective_verdict_id` bigint(20) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL,
  `assigned_at` datetime(3) DEFAULT NULL,
  `completed_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`review_task_id`),
  UNIQUE KEY `uk_sample_review_freeze` (`freeze_id`),
  KEY `idx_sample_review_batch` (`batch_id`,`review_task_id`),
  KEY `idx_sample_review_queue` (`reviewer_id`,`status`,`review_task_id`),
  KEY `idx_sample_review_unassigned` (`status`,`reviewer_id`,`review_task_id`),
  CONSTRAINT `fk_sample_review_batch` FOREIGN KEY (`batch_id`) REFERENCES `qc_it_sample_batch` (`batch_id`),
  CONSTRAINT `fk_sample_review_member` FOREIGN KEY (`freeze_id`) REFERENCES `qc_it_sample_member` (`freeze_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='One review per selected immutable freeze, assigned by the system';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sample_verdict` (
  `verdict_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `review_task_id` bigint(20) NOT NULL,
  `reviewer_id` bigint(20) NOT NULL,
  `revision_no` bigint(20) NOT NULL,
  `conclusion` varchar(16) NOT NULL,
  `total_deduct` decimal(6,2) NOT NULL COMMENT 'Final total for this check task; replaces initial, never adds it twice',
  `deduct_reason` varchar(1000) DEFAULT NULL,
  `comment` varchar(1000) DEFAULT NULL,
  `correction_reason` varchar(1000) DEFAULT NULL,
  `request_key` varchar(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `request_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `previous_verdict_id` bigint(20) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL,
  `component_detail_json` json DEFAULT NULL COMMENT 'V3 immutable complete final component facts; V2 NULL',
  PRIMARY KEY (`verdict_id`),
  UNIQUE KEY `uk_sample_verdict_request` (`review_task_id`,`request_key`),
  UNIQUE KEY `uk_sample_verdict_revision` (`review_task_id`,`revision_no`),
  KEY `idx_sample_verdict_actor` (`reviewer_id`,`created_at`),
  KEY `fk_sample_verdict_previous` (`previous_verdict_id`),
  CONSTRAINT `fk_sample_verdict_previous` FOREIGN KEY (`previous_verdict_id`) REFERENCES `qc_it_sample_verdict` (`verdict_id`),
  CONSTRAINT `fk_sample_verdict_task` FOREIGN KEY (`review_task_id`) REFERENCES `qc_it_sample_review_task` (`review_task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='V2 append-only assigned-review decisions';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_workflow_year` (
  `assessment_year` int(11) NOT NULL,
  `score_frozen_at` datetime(3) DEFAULT NULL COMMENT 'Only the annual completeness worker may set after all conditions pass',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `manifest_sealed_at` datetime(3) DEFAULT NULL,
  `expected_count` int(11) DEFAULT NULL,
  `manifest_hash` char(64) DEFAULT NULL,
  `last_end_at` datetime(3) DEFAULT NULL,
  `plan_json` json DEFAULT NULL,
  `dynamic_source_enabled` tinyint(4) NOT NULL DEFAULT '0',
  PRIMARY KEY (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='V2 annual verdict write fence; automatic completeness sealing follows in next batch';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_annual_collection` (
  `collection_task_id` bigint(20) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `item_id` bigint(20) NOT NULL,
  `assessment_year` int(11) NOT NULL,
  `required_count` int(11) NOT NULL,
  `missing_per_record` decimal(6,2) NOT NULL,
  `record_rule_json` json NOT NULL,
  `event_date_field` varchar(64) DEFAULT NULL,
  `declaration_json` json DEFAULT NULL COMMENT 'Append-only non-counting annual declarations; frozen by cutoff',
  PRIMARY KEY (`collection_task_id`),
  UNIQUE KEY `uk_annual_collection_identity` (`org_id`,`item_id`,`assessment_year`),
  CONSTRAINT `fk_annual_collection_workflow` FOREIGN KEY (`collection_task_id`) REFERENCES `qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Annual quota and per-record scoring snapshot';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_annual_record` (
  `record_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `collection_task_id` bigint(20) NOT NULL,
  `latest_sub_id` bigint(20) NOT NULL,
  `withdrawn` tinyint(1) NOT NULL DEFAULT '0',
  `record_revision` bigint(20) NOT NULL DEFAULT '0',
  `locked_sub_id` bigint(20) DEFAULT NULL,
  `locked_review_task_id` bigint(20) DEFAULT NULL,
  `locked_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`record_id`),
  KEY `idx_annual_record_collection` (`collection_task_id`,`record_id`),
  KEY `fk_annual_record_latest` (`latest_sub_id`),
  KEY `fk_annual_record_locked_sub` (`locked_sub_id`),
  KEY `fk_annual_record_locked_review` (`locked_review_task_id`),
  CONSTRAINT `fk_annual_record_collection` FOREIGN KEY (`collection_task_id`) REFERENCES `qc_it_annual_collection` (`collection_task_id`),
  CONSTRAINT `fk_annual_record_latest` FOREIGN KEY (`latest_sub_id`) REFERENCES `qc_it_submission` (`sub_id`),
  CONSTRAINT `fk_annual_record_locked_review` FOREIGN KEY (`locked_review_task_id`) REFERENCES `qc_it_sample_review_task` (`review_task_id`),
  CONSTRAINT `fk_annual_record_locked_sub` FOREIGN KEY (`locked_sub_id`) REFERENCES `qc_it_submission` (`sub_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='One real annual session or case with immutable submitted versions';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_annual_record_event` (
  `event_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `record_id` bigint(20) NOT NULL,
  `record_revision` bigint(20) NOT NULL,
  `sub_id` bigint(20) NOT NULL,
  `action` varchar(16) NOT NULL,
  `effective_at` datetime(3) NOT NULL,
  `actor_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`event_id`),
  UNIQUE KEY `uk_annual_record_revision` (`record_id`,`record_revision`),
  KEY `idx_annual_event_cutoff` (`record_id`,`effective_at`,`record_revision`),
  KEY `idx_annual_event_submission` (`sub_id`,`action`),
  CONSTRAINT `fk_annual_event_record` FOREIGN KEY (`record_id`) REFERENCES `qc_it_annual_record` (`record_id`),
  CONSTRAINT `fk_annual_event_submission` FOREIGN KEY (`sub_id`) REFERENCES `qc_it_submission` (`sub_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Append-only record actions for delayed-job as-of cutoff reconstruction';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_annual_record_verdict` (
  `verdict_id` bigint(20) NOT NULL,
  `record_id` bigint(20) NOT NULL,
  `sub_id` bigint(20) NOT NULL,
  `record_deduct` decimal(6,2) NOT NULL,
  `reason` varchar(1000) DEFAULT NULL,
  `component_detail_json` json DEFAULT NULL COMMENT 'V3 complete final facts for this exact record/sub version',
  PRIMARY KEY (`verdict_id`,`record_id`),
  KEY `idx_annual_line_record` (`record_id`,`sub_id`),
  KEY `fk_annual_line_submission` (`sub_id`),
  CONSTRAINT `fk_annual_line_record` FOREIGN KEY (`record_id`) REFERENCES `qc_it_annual_record` (`record_id`),
  CONSTRAINT `fk_annual_line_submission` FOREIGN KEY (`sub_id`) REFERENCES `qc_it_submission` (`sub_id`),
  CONSTRAINT `fk_annual_line_verdict` FOREIGN KEY (`verdict_id`) REFERENCES `qc_it_sample_verdict` (`verdict_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable per-record quality decisions; count each record once';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_annual_snapshot_record` (
  `freeze_id` bigint(20) NOT NULL,
  `record_id` bigint(20) NOT NULL,
  `sub_id` bigint(20) NOT NULL,
  `initial_deduct` decimal(6,2) NOT NULL,
  PRIMARY KEY (`freeze_id`,`record_id`),
  KEY `idx_annual_snapshot_record_version` (`record_id`,`sub_id`,`freeze_id`),
  KEY `fk_annual_snapshot_submission` (`sub_id`),
  CONSTRAINT `fk_annual_snapshot_freeze` FOREIGN KEY (`freeze_id`) REFERENCES `qc_it_task_freeze` (`freeze_id`),
  CONSTRAINT `fk_annual_snapshot_record` FOREIGN KEY (`record_id`) REFERENCES `qc_it_annual_record` (`record_id`),
  CONSTRAINT `fk_annual_snapshot_submission` FOREIGN KEY (`sub_id`) REFERENCES `qc_it_submission` (`sub_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable per-stage or final references to exact annual record versions';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_year_expected_item` (
  `assessment_year` int(11) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `item_id` bigint(20) NOT NULL,
  `org_code` varchar(64) NOT NULL,
  `org_name` varchar(128) NOT NULL,
  `item_code` varchar(64) NOT NULL,
  `item_name` varchar(128) NOT NULL,
  `scoring_mode` varchar(32) NOT NULL,
  `full_score` decimal(6,2) NOT NULL,
  `required_scored_tasks` int(11) NOT NULL,
  `required_stage_tasks` int(11) NOT NULL,
  PRIMARY KEY (`assessment_year`,`org_id`,`item_id`),
  CONSTRAINT `fk_year_item_year` FOREIGN KEY (`assessment_year`) REFERENCES `qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Explicit org-item cross-product, score and required batch counts';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_year_expected_task` (
  `assessment_year` int(11) NOT NULL,
  `task_id` bigint(20) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `item_id` bigint(20) NOT NULL,
  `scoring_mode` varchar(32) NOT NULL,
  `assessment_phase` varchar(16) NOT NULL,
  `collection_task_id` bigint(20) DEFAULT NULL,
  `final_end_at` datetime(3) NOT NULL,
  `config_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  PRIMARY KEY (`assessment_year`,`task_id`),
  UNIQUE KEY `uk_year_task_inventory` (`task_id`),
  KEY `idx_year_task_item` (`assessment_year`,`org_id`,`item_id`),
  CONSTRAINT `fk_year_task_workflow` FOREIGN KEY (`task_id`) REFERENCES `qc_it_workflow_task` (`task_id`),
  CONSTRAINT `fk_year_task_year` FOREIGN KEY (`assessment_year`) REFERENCES `qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable expected tasks, including provisional stages';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_year_result` (
  `assessment_year` int(11) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `full_score` decimal(10,2) NOT NULL,
  `total_deduct` decimal(10,2) NOT NULL,
  `final_score` decimal(10,2) NOT NULL,
  `result_json` json NOT NULL,
  `frozen_at` datetime(3) NOT NULL,
  PRIMARY KEY (`assessment_year`,`org_id`),
  CONSTRAINT `fk_year_result_year` FOREIGN KEY (`assessment_year`) REFERENCES `qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable final annual scores; preserves live legacy score tables';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_corrective_reminder` (
  `obligation_id` bigint(20) NOT NULL,
  `task_id` bigint(20) NOT NULL,
  `remind_date` date NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`obligation_id`),
  UNIQUE KEY `uk_corrective_reminder_task` (`task_id`),
  CONSTRAINT `fk_corrective_reminder_obligation` FOREIGN KEY (`obligation_id`) REFERENCES `qc_it_dynamic_obligation` (`obligation_id`),
  CONSTRAINT `fk_corrective_reminder_task` FOREIGN KEY (`task_id`) REFERENCES `qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Source-generated corrective obligation due-minus-three internal reminder';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_dynamic_obligation` (
  `obligation_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `org_id` bigint(20) NOT NULL,
  `source_item_id` bigint(20) NOT NULL,
  `source_task_id` bigint(20) NOT NULL,
  `issue_key` varchar(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `target_item_id` bigint(20) NOT NULL,
  `target_year` int(11) NOT NULL,
  `latest_source_event_id` bigint(20) NOT NULL,
  `status` varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `issued_at` datetime(3) DEFAULT NULL,
  `due_date` date NOT NULL,
  `task_id` bigint(20) DEFAULT NULL,
  `details_json` json NOT NULL,
  `created_at` datetime(3) NOT NULL,
  `updated_at` datetime(3) NOT NULL,
  PRIMARY KEY (`obligation_id`),
  UNIQUE KEY `uk_dynamic_issue_identity` (`org_id`,`source_item_id`,`issue_key`),
  UNIQUE KEY `uk_dynamic_obligation_task` (`task_id`),
  KEY `idx_dynamic_target_year` (`target_year`,`status`),
  KEY `fk_dynamic_obligation_source` (`source_task_id`),
  KEY `fk_dynamic_obligation_event` (`latest_source_event_id`),
  CONSTRAINT `fk_dynamic_obligation_event` FOREIGN KEY (`latest_source_event_id`) REFERENCES `qc_it_dynamic_source_event` (`event_id`),
  CONSTRAINT `fk_dynamic_obligation_source` FOREIGN KEY (`source_task_id`) REFERENCES `qc_it_workflow_task` (`task_id`),
  CONSTRAINT `fk_dynamic_obligation_task` FOREIGN KEY (`task_id`) REFERENCES `qc_it_workflow_task` (`task_id`),
  CONSTRAINT `fk_dynamic_obligation_year` FOREIGN KEY (`target_year`) REFERENCES `qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Stable concrete issue; cancellation preserves task/material/audit history';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_dynamic_obligation_event` (
  `log_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `source_event_id` bigint(20) NOT NULL,
  `obligation_id` bigint(20) NOT NULL,
  `action` varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `details_json` json NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`log_id`),
  UNIQUE KEY `uk_dynamic_obligation_action` (`source_event_id`,`obligation_id`,`action`),
  KEY `fk_dynamic_history_obligation` (`obligation_id`),
  CONSTRAINT `fk_dynamic_history_obligation` FOREIGN KEY (`obligation_id`) REFERENCES `qc_it_dynamic_obligation` (`obligation_id`),
  CONSTRAINT `fk_dynamic_history_source` FOREIGN KEY (`source_event_id`) REFERENCES `qc_it_dynamic_source_event` (`event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Append-only creation/correction/cancellation/registration receipts';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_dynamic_source_event` (
  `event_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `assessment_year` int(11) NOT NULL,
  `source_task_id` bigint(20) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `source_item_id` bigint(20) NOT NULL,
  `source_kind` varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `source_version_id` bigint(20) NOT NULL,
  `source_deduct` decimal(6,2) NOT NULL,
  `status` varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
  `outcome_json` json DEFAULT NULL,
  `outcome_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `created_at` datetime(3) NOT NULL,
  `resolved_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`event_id`),
  UNIQUE KEY `uk_dynamic_source_version` (`source_kind`,`source_version_id`),
  KEY `idx_dynamic_source_year` (`assessment_year`,`status`),
  KEY `fk_dynamic_source_task` (`source_task_id`),
  CONSTRAINT `fk_dynamic_source_task` FOREIGN KEY (`source_task_id`) REFERENCES `qc_it_workflow_task` (`task_id`),
  CONSTRAINT `fk_dynamic_source_year` FOREIGN KEY (`assessment_year`) REFERENCES `qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Actual freeze/effective-verdict source receipt; unresolved blocks annual sealing';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_channel_plan` (
  `assessment_year` int(11) NOT NULL,
  `plan_hash` char(64) NOT NULL,
  `config_json` json NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_channel_plan_task` (
  `assessment_year` int(11) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `item_code` varchar(16) NOT NULL,
  `period_code` varchar(16) NOT NULL,
  `task_id` bigint(20) NOT NULL,
  PRIMARY KEY (`assessment_year`,`org_id`,`item_code`,`period_code`),
  UNIQUE KEY `uk_channel_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_schedule_plan` (
  `assessment_year` smallint(6) NOT NULL,
  `revision` varchar(40) NOT NULL,
  `config_hash` char(64) NOT NULL,
  `org_scope_hash` char(64) NOT NULL,
  `org_scope_json` longtext NOT NULL,
  `expected_task_count` int(11) NOT NULL,
  `blockers_json` longtext NOT NULL,
  `status` varchar(16) NOT NULL,
  `created_by` bigint(20) NOT NULL,
  `created_at` datetime(3) NOT NULL,
  `activated_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Explicit schedule immutable activation fence';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_schedule_registration` (
  `registration_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `assessment_year` smallint(6) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `batch_key` varchar(100) NOT NULL,
  `task_id` bigint(20) NOT NULL,
  `item_code` varchar(32) NOT NULL,
  `variant` varchar(40) NOT NULL,
  `phase` varchar(16) NOT NULL,
  `config_hash` char(64) NOT NULL,
  `snapshot_json` longtext NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`registration_id`),
  UNIQUE KEY `uk_schedule_org_batch` (`assessment_year`,`org_id`,`batch_key`),
  UNIQUE KEY `uk_schedule_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='New task registration, never an old task migration';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_schedule_reminder` (
  `reminder_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `task_id` bigint(20) NOT NULL,
  `remind_date` date NOT NULL,
  `ready_at` datetime(3) NOT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'PLANNED',
  `released_at` datetime(3) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`reminder_id`),
  UNIQUE KEY `uk_schedule_reminder` (`task_id`,`remind_date`),
  KEY `ix_schedule_reminder_due` (`status`,`ready_at`,`reminder_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Internal schedule reminders; no external message delivery';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_annual_package` (
  `package_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `org_id` bigint(20) NOT NULL,
  `assessment_year` int(11) NOT NULL,
  `period_key` varchar(64) NOT NULL,
  `config_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`package_id`),
  UNIQUE KEY `uk_annual_package_identity` (`org_id`,`assessment_year`,`period_key`),
  KEY `fk_annual_package_year` (`assessment_year`),
  CONSTRAINT `fk_annual_package_year` FOREIGN KEY (`assessment_year`) REFERENCES `qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='P2 annual collections, never an additional case or score batch';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_annual_package_member` (
  `package_id` bigint(20) NOT NULL,
  `anchor_id` bigint(20) NOT NULL,
  PRIMARY KEY (`package_id`,`anchor_id`),
  UNIQUE KEY `uk_annual_package_anchor` (`anchor_id`),
  CONSTRAINT `fk_annual_package_member_anchor` FOREIGN KEY (`anchor_id`) REFERENCES `qc_it_annual_collection` (`collection_task_id`),
  CONSTRAINT `fk_annual_package_member_package` FOREIGN KEY (`package_id`) REFERENCES `qc_it_annual_package` (`package_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Trusted ZHLC and LZDG final anchors; current assignees split display';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_annual_package_request` (
  `request_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `package_id` bigint(20) NOT NULL,
  `actor_id` bigint(20) NOT NULL,
  `request_key` varchar(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `request_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `group_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `request_payload_json` json NOT NULL,
  `result_json` json NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`request_id`),
  UNIQUE KEY `uk_annual_package_request` (`package_id`,`actor_id`,`request_key`),
  CONSTRAINT `fk_annual_package_request_package` FOREIGN KEY (`package_id`) REFERENCES `qc_it_annual_package` (`package_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Atomic changes to real annual records with stable operation keys';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_package_batch` (
  `batch_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `package_code` varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `package_name` varchar(100) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `assessment_year` int(11) NOT NULL,
  `period_key` varchar(64) NOT NULL,
  `opening_date` date NOT NULL,
  `normal_due_date` date NOT NULL,
  `final_end_at` datetime(3) NOT NULL,
  `config_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`batch_id`),
  UNIQUE KEY `uk_package_identity` (`org_id`,`assessment_year`,`package_code`,`period_key`),
  KEY `fk_package_year` (`assessment_year`),
  CONSTRAINT `fk_package_year` FOREIGN KEY (`assessment_year`) REFERENCES `qc_it_workflow_year` (`assessment_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable ordinary package checking batch; assignee grouping is live';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_package_member` (
  `batch_id` bigint(20) NOT NULL,
  `task_id` bigint(20) NOT NULL,
  PRIMARY KEY (`batch_id`,`task_id`),
  UNIQUE KEY `uk_package_task` (`task_id`),
  CONSTRAINT `fk_package_member_batch` FOREIGN KEY (`batch_id`) REFERENCES `qc_it_package_batch` (`batch_id`),
  CONSTRAINT `fk_package_member_task` FOREIGN KEY (`task_id`) REFERENCES `qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Server-generated task roster; no client-selected omission';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_package_request` (
  `request_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `batch_id` bigint(20) NOT NULL,
  `actor_id` bigint(20) NOT NULL,
  `request_key` varchar(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `action` varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `request_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `group_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `result_json` json NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`request_id`),
  UNIQUE KEY `uk_package_request` (`batch_id`,`actor_id`,`request_key`),
  CONSTRAINT `fk_package_request_batch` FOREIGN KEY (`batch_id`) REFERENCES `qc_it_package_batch` (`batch_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Atomic submit/withdraw receipts; exact replay never adds child versions';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_bf_binding` (
  `task_id` bigint(20) NOT NULL,
  `org_code` varchar(64) NOT NULL,
  `business_month` char(6) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `mailbox_key` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  PRIMARY KEY (`task_id`),
  UNIQUE KEY `uk_bf_org_month` (`org_code`,`business_month`),
  CONSTRAINT `fk_bf_binding_task` FOREIGN KEY (`task_id`) REFERENCES `qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_bf_blob_chunk` (
  `mail_id` bigint(20) NOT NULL,
  `content_key` varchar(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `chunk_no` smallint(5) unsigned NOT NULL,
  `byte_count` int(10) unsigned NOT NULL,
  `chunk_count` smallint(5) unsigned NOT NULL,
  `whole_sha256` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `chunk_sha256` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `body_bytes` mediumblob NOT NULL,
  PRIMARY KEY (`mail_id`,`content_key`,`chunk_no`),
  CONSTRAINT `fk_bf_chunk_mail` FOREIGN KEY (`mail_id`) REFERENCES `qc_it_bf_message` (`mail_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='BF bounded 256KiB chunks; zero is whole-object manifest';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_bf_mailbox` (
  `mailbox_key` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `uid_validity` bigint(20) DEFAULT NULL,
  `scanned_uid` bigint(20) NOT NULL DEFAULT '0',
  `success_through` datetime(3) DEFAULT NULL,
  `lease_token` char(36) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `lease_until` datetime(3) DEFAULT NULL,
  `last_error` varchar(40) DEFAULT NULL,
  PRIMARY KEY (`mailbox_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_bf_message` (
  `mail_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `task_id` bigint(20) NOT NULL,
  `mailbox_key` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `uid_validity` bigint(20) NOT NULL,
  `mail_uid` bigint(20) NOT NULL,
  `subject` varchar(500) NOT NULL,
  `received_at` datetime(3) NOT NULL,
  `raw_sha256` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `message_id_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `raw_eml` longblob NOT NULL,
  `plain_text` mediumtext,
  `processing_state` varchar(30) NOT NULL,
  `state_reason` varchar(200) DEFAULT NULL,
  `sub_id` bigint(20) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`mail_id`),
  UNIQUE KEY `uk_bf_uid` (`mailbox_key`,`uid_validity`,`mail_uid`),
  KEY `ix_bf_task` (`task_id`,`received_at`),
  KEY `ix_bf_hash` (`task_id`,`raw_sha256`),
  KEY `ix_bf_mid` (`task_id`,`message_id_hash`),
  CONSTRAINT `fk_bf_message_task` FOREIGN KEY (`task_id`) REFERENCES `qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_bf_part` (
  `part_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `mail_id` bigint(20) NOT NULL,
  `part_no` int(11) NOT NULL,
  `file_name` varchar(200) NOT NULL,
  `mime_type` varchar(200) NOT NULL,
  `byte_size` bigint(20) NOT NULL,
  `sha256` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `body_bytes` longblob NOT NULL,
  PRIMARY KEY (`part_id`),
  UNIQUE KEY `uk_bf_part` (`mail_id`,`part_no`),
  CONSTRAINT `fk_bf_part_mail` FOREIGN KEY (`mail_id`) REFERENCES `qc_it_bf_message` (`mail_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_bf_quarantine` (
  `quarantine_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `task_id` bigint(20) NOT NULL,
  `mailbox_key` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `uid_validity` bigint(20) NOT NULL,
  `mail_uid` bigint(20) NOT NULL,
  `subject` varchar(500) NOT NULL,
  `received_at` datetime(3) NOT NULL,
  `declared_size` bigint(20) NOT NULL,
  `processing_state` varchar(30) NOT NULL,
  `state_reason` varchar(250) NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`quarantine_id`),
  UNIQUE KEY `uk_bf_quarantine_uid` (`mailbox_key`,`uid_validity`,`mail_uid`),
  KEY `ix_bf_quarantine_task` (`task_id`,`received_at`),
  CONSTRAINT `fk_bf_quarantine_task` FOREIGN KEY (`task_id`) REFERENCES `qc_it_workflow_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Oversize IMAP metadata quarantine, never fabricated original evidence';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_rb_calendar` (
  `task_id` bigint(20) NOT NULL,
  `assessment_year` int(11) NOT NULL,
  `quarter_no` tinyint(4) NOT NULL,
  `coverage_start` date NOT NULL,
  `coverage_end` date NOT NULL,
  `expected_reports` int(11) NOT NULL,
  `calendar_json` json NOT NULL,
  `calendar_hash` char(64) NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`task_id`),
  KEY `idx_rb_year_quarter` (`assessment_year`,`quarter_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_attachment` (
  `attachment_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `org_id` bigint(20) NOT NULL,
  `uploaded_by` bigint(20) NOT NULL,
  `file_name` varchar(255) NOT NULL,
  `file_path` varchar(500) NOT NULL,
  `file_size` bigint(20) NOT NULL,
  `sha256` char(64) NOT NULL,
  `created_at` datetime NOT NULL,
  PRIMARY KEY (`attachment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_check` (
  `task_id` bigint(20) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `coverage_start` date NOT NULL,
  `coverage_end` date NOT NULL,
  `final_end_at` datetime(3) NOT NULL,
  `prepared_at` datetime(3) DEFAULT NULL,
  `summary_sub_id` bigint(20) DEFAULT NULL,
  `record_rule_json` json NOT NULL,
  `link_rule_json` json NOT NULL,
  PRIMARY KEY (`task_id`),
  KEY `ix_sjxh_check_org` (`org_id`,`final_end_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_event` (
  `event_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `org_id` bigint(20) NOT NULL,
  `occurred_on` date NOT NULL,
  `latest_version_id` bigint(20) DEFAULT NULL,
  `row_revision` bigint(20) NOT NULL,
  `withdrawn` tinyint(4) NOT NULL DEFAULT '0',
  `created_by` bigint(20) NOT NULL,
  `late_after_archive` tinyint(4) NOT NULL DEFAULT '0',
  PRIMARY KEY (`event_id`),
  KEY `ix_sjxh_org_day` (`org_id`,`occurred_on`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_month` (
  `task_id` bigint(20) NOT NULL,
  `assessment_year` int(11) NOT NULL,
  `org_id` bigint(20) NOT NULL,
  `submission_month` char(7) NOT NULL,
  `opening_date` date NOT NULL,
  `normal_due_date` date NOT NULL,
  `final_end_at` datetime(3) NOT NULL,
  `created_at` datetime(3) NOT NULL,
  PRIMARY KEY (`task_id`),
  KEY `idx_sjxh_org_month` (`assessment_year`,`org_id`,`submission_month`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_month_event` (
  `event_id` bigint(20) NOT NULL,
  `task_id` bigint(20) NOT NULL,
  `first_submitted_at` datetime(3) NOT NULL,
  PRIMARY KEY (`event_id`),
  KEY `idx_sjxh_month_event_task` (`task_id`,`event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_org` (
  `org_id` bigint(20) NOT NULL,
  PRIMARY KEY (`org_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_request` (
  `org_id` bigint(20) NOT NULL,
  `actor_id` bigint(20) NOT NULL,
  `request_key` varchar(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `request_hash` char(64) NOT NULL,
  `result_json` json NOT NULL,
  PRIMARY KEY (`org_id`,`actor_id`,`request_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_snapshot` (
  `task_id` bigint(20) NOT NULL,
  `event_id` bigint(20) NOT NULL,
  `version_id` bigint(20) NOT NULL,
  `initial_detail_json` json NOT NULL,
  PRIMARY KEY (`task_id`,`event_id`),
  UNIQUE KEY `uk_sjxh_event_once` (`event_id`),
  KEY `ix_sjxh_snapshot_version` (`version_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_version` (
  `version_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `event_id` bigint(20) NOT NULL,
  `revision_no` bigint(20) NOT NULL,
  `action` varchar(16) NOT NULL,
  `values_json` json NOT NULL,
  `form_json` json NOT NULL,
  `accepted_at` datetime NOT NULL,
  `actor_id` bigint(20) NOT NULL,
  PRIMARY KEY (`version_id`),
  UNIQUE KEY `uk_sjxh_version` (`event_id`,`revision_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE IF NOT EXISTS `qc_it_sjxh_version_attachment` (
  `version_id` bigint(20) NOT NULL,
  `attachment_id` bigint(20) NOT NULL,
  PRIMARY KEY (`version_id`,`attachment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

SET FOREIGN_KEY_CHECKS = 1;
