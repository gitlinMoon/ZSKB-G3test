-- Candidate only. Back up and apply after qc_submission_versions_20261202.sql.
-- MySQL 5.7 DDL is not transactional; apply once. Do not apply to ca_report until authorized.
ALTER TABLE qc_it_review
  ADD return_for_correction tinyint(1) NOT NULL DEFAULT 0,
  ADD return_reason varchar(1000) NULL,
  ADD correction_requirement varchar(1000) NULL;

CREATE TABLE qc_it_task_message (
  message_id bigint NOT NULL AUTO_INCREMENT,
  task_id bigint NOT NULL,
  sub_id bigint NOT NULL,
  review_id bigint NOT NULL,
  recipient_at_issue bigint NULL COMMENT '原授派人，历史留痕；收件范围随当前任务权限变化',
  created_by bigint NOT NULL,
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(message_id), UNIQUE KEY uk_review(review_id),
  KEY idx_task(task_id,message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='打回站内提醒事件，不代替任务状态';

CREATE TABLE qc_it_task_message_read (
  message_id bigint NOT NULL,
  user_id bigint NOT NULL,
  read_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(message_id,user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='每人已读；已读不代表补正完成';

INSERT INTO sys_menu(menu_name,parent_id,order_num,url,target,menu_type,visible,perms,icon,create_by,create_time)
SELECT '填报提醒',menu_id,2,'/qc/message','menuItem','C','0','qc:message:view','fa fa-bell-o','qc-migration',now()
FROM sys_menu WHERE menu_id=2000
AND NOT EXISTS(SELECT 1 FROM (SELECT url FROM sys_menu) existing WHERE url='/qc/message');
INSERT IGNORE INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id,m.menu_id FROM sys_role r CROSS JOIN sys_menu m
WHERE r.role_key IN ('qc_admin','qc_leader','qc_filler') AND m.url='/qc/message';
