-- V2 dedicated review role; qc_admin key and existing user memberships are retained.
-- Apply only after a full backup of the retained verification database.
-- No original ca_report database changes, account creation, passwords or departments.
-- Do not use mysql --force. Each write has an additional allowed-database guard.
SET @qc_roles_v2_allowed = COALESCE(DATABASE() = 'ca_report_verify_20261202_closeout_v2', 0);
SET @qc_roles_v2_wrong_database = 'SELECT * FROM information_schema.qc_roles_v2_preflight_failed__STOP';
SET @qc_roles_v2_allowed = @qc_roles_v2_allowed
    AND (SELECT COUNT(*) FROM `ca_report_verify_20261202_closeout_v2`.`sys_role`
         WHERE role_key='qc_admin' AND status='0' AND del_flag='0') = 1
    AND (SELECT COUNT(*) FROM `ca_report_verify_20261202_closeout_v2`.`sys_role` WHERE role_key='qc_ops')<=1
    AND ((SELECT COUNT(*) FROM `ca_report_verify_20261202_closeout_v2`.`sys_role` WHERE role_key='qc_ops')=0
         OR (SELECT COUNT(*) FROM `ca_report_verify_20261202_closeout_v2`.`sys_role`
             WHERE role_key='qc_ops' AND status='0' AND del_flag='0')=1)
    AND (SELECT COUNT(*) FROM `ca_report_verify_20261202_closeout_v2`.`sys_menu`
         WHERE url='/qc/review' AND menu_type='C') = 1
    AND (SELECT COUNT(*) FROM `ca_report_verify_20261202_closeout_v2`.`sys_menu` p
         JOIN `ca_report_verify_20261202_closeout_v2`.`sys_menu` c ON c.parent_id=p.menu_id
         WHERE c.url='/qc/review' AND p.menu_type='M') = 1;
SET @qc_roles_v2_sql = IF(@qc_roles_v2_allowed, 'DO 0', @qc_roles_v2_wrong_database);
PREPARE qc_roles_v2_guard FROM @qc_roles_v2_sql;
EXECUTE qc_roles_v2_guard;
DEALLOCATE PREPARE qc_roles_v2_guard;

START TRANSACTION;
-- admin role_id=1 has no menu mappings: its wildcard is deliberately NOT copied.
-- A normal dedicated operations account gets explicit menu grants instead.
INSERT INTO `ca_report_verify_20261202_closeout_v2`.`sys_role`
    (role_name,role_key,role_sort,data_scope,status,del_flag,create_by,create_time,remark)
SELECT '系统运维管理员','qc_ops',103,'1','0','0','qc-v2',NOW(),
       '程序运行和机构配置维护；只读业务诊断，不参与机构填报、事项分配或抽样复核'
FROM DUAL WHERE @qc_roles_v2_allowed=1
  AND NOT EXISTS (SELECT 1 FROM `ca_report_verify_20261202_closeout_v2`.`sys_role` WHERE role_key='qc_ops');

UPDATE `ca_report_verify_20261202_closeout_v2`.`sys_role`
SET role_name='复核管理员', remark='专职复核：仅处理系统分派给本人的任务，保留qc_admin角色键'
WHERE @qc_roles_v2_allowed=1 AND role_key='qc_admin' AND status='0' AND del_flag='0'
  AND (role_name!='复核管理员' OR COALESCE(remark,'')!='专职复核：仅处理系统分派给本人的任务，保留qc_admin角色键');

-- Restrict this role to the QC parent, the assigned-review page and its action permissions.
-- Other roles and sys_user_role rows are preserved. Runtime authorization additionally
-- gives qc_admin precedence over mixed-role accounts, without deleting their memberships.
DELETE rm FROM `ca_report_verify_20261202_closeout_v2`.`sys_role_menu` rm
JOIN `ca_report_verify_20261202_closeout_v2`.`sys_role` r ON r.role_id=rm.role_id
LEFT JOIN `ca_report_verify_20261202_closeout_v2`.`sys_menu` m ON m.menu_id=rm.menu_id
WHERE @qc_roles_v2_allowed=1 AND r.role_key='qc_admin' AND r.status='0' AND r.del_flag='0'
  AND COALESCE(
      m.url='/qc/review'
      OR (m.menu_type='M' AND m.menu_id IN (
          SELECT parent_id FROM `ca_report_verify_20261202_closeout_v2`.`sys_menu` WHERE url='/qc/review'))
      OR (m.menu_type='F' AND m.parent_id IN (
          SELECT menu_id FROM `ca_report_verify_20261202_closeout_v2`.`sys_menu` WHERE url='/qc/review')
          AND m.perms LIKE 'qc:review:%'), 0)=0;

INSERT INTO `ca_report_verify_20261202_closeout_v2`.`sys_role_menu` (role_id,menu_id)
SELECT r.role_id,m.menu_id
FROM `ca_report_verify_20261202_closeout_v2`.`sys_role` r
JOIN `ca_report_verify_20261202_closeout_v2`.`sys_menu` m
  ON m.url='/qc/review'
     OR (m.menu_type='M' AND m.menu_id IN (
          SELECT parent_id FROM `ca_report_verify_20261202_closeout_v2`.`sys_menu` WHERE url='/qc/review'))
     OR (m.menu_type='F' AND m.parent_id IN (
          SELECT menu_id FROM `ca_report_verify_20261202_closeout_v2`.`sys_menu` WHERE url='/qc/review')
          AND m.perms LIKE 'qc:review:%')
LEFT JOIN `ca_report_verify_20261202_closeout_v2`.`sys_role_menu` existing
  ON existing.role_id=r.role_id AND existing.menu_id=m.menu_id
WHERE @qc_roles_v2_allowed=1 AND r.role_key='qc_admin' AND r.status='0' AND r.del_flag='0'
  AND existing.role_id IS NULL;
-- Existing RuoYi management/monitoring pages plus QC maintenance and diagnostic reads.
-- No System Tools, website links, wildcard permissions or QC business-action permissions.
SET SESSION group_concat_max_len=8192;
SET @qc_ops_v2_menu_ids=(
    SELECT GROUP_CONCAT(m.menu_id ORDER BY m.menu_id)
    FROM `ca_report_verify_20261202_closeout_v2`.`sys_menu` m
    WHERE m.menu_id IN (1,2,108,2000)
       OR m.url IN ('/system/user','/system/role','/system/menu','/system/dept','/system/post',
                    '/system/dict','/system/config','/system/notice','/monitor/online','/monitor/job',
                    '/monitor/data','/monitor/server','/monitor/cache','/monitor/operlog','/monitor/logininfor',
                    '/qc/task','/qc/zgzl','/qc/score','/qc/config/calendar','/qc/config/org','/qc/config/item','/qc/message')
       OR (m.menu_type='F' AND m.parent_id IN (
            SELECT menu_id FROM `ca_report_verify_20261202_closeout_v2`.`sys_menu`
            WHERE url IN ('/system/user','/system/role','/system/menu','/system/dept','/system/post',
                         '/system/dict','/system/config','/system/notice','/monitor/online','/monitor/job',
                         '/monitor/data','/monitor/server','/monitor/cache','/monitor/operlog','/monitor/logininfor'))
           AND COALESCE(m.perms,'') NOT LIKE '%*%')
       OR (m.menu_type='F' AND m.perms IN ('qc:score:refresh','qc:score:export'))
);
DELETE rm FROM `ca_report_verify_20261202_closeout_v2`.`sys_role_menu` rm
JOIN `ca_report_verify_20261202_closeout_v2`.`sys_role` r ON r.role_id=rm.role_id
WHERE @qc_roles_v2_allowed=1 AND r.role_key='qc_ops'
  AND COALESCE(FIND_IN_SET(rm.menu_id,@qc_ops_v2_menu_ids),0)=0;
INSERT INTO `ca_report_verify_20261202_closeout_v2`.`sys_role_menu` (role_id,menu_id)
SELECT r.role_id,m.menu_id FROM `ca_report_verify_20261202_closeout_v2`.`sys_role` r
JOIN `ca_report_verify_20261202_closeout_v2`.`sys_menu` m ON FIND_IN_SET(m.menu_id,@qc_ops_v2_menu_ids)>0
LEFT JOIN `ca_report_verify_20261202_closeout_v2`.`sys_role_menu` existing
  ON existing.role_id=r.role_id AND existing.menu_id=m.menu_id
WHERE @qc_roles_v2_allowed=1 AND r.role_key='qc_ops' AND r.status='0' AND r.del_flag='0'
  AND existing.role_id IS NULL;
COMMIT;

-- No sys_user_role account mapping is changed here. Root applies the explicitly confirmed
-- qc_local_admin -> qc_ops and separate reviewer account in its own guarded provisioning step.

-- Restart only the candidate application / re-login before verifying effective grants.
-- Existing running IDEA processes and original-db-compatible jars are not switched by SQL.
