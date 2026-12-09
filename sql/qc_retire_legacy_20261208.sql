-- Apply after the V2 menu migrations when replacing the legacy QC application.
START TRANSACTION;
DELETE FROM sys_job WHERE invoke_target IN ('qcTaskJob.generateTasks', 'qcTaskJob.overdueScan');
UPDATE sys_menu SET url = '/qc/schedule', menu_name = '上报排程', perms = NULL
WHERE url = '/qc/config/calendar';
UPDATE sys_menu SET url = '/qc/corrective' WHERE url = '/qc/zgzl';
DELETE rm FROM sys_role_menu rm JOIN sys_menu m ON m.menu_id = rm.menu_id
WHERE m.url = '/qc/message' OR m.perms LIKE 'qc:config:calendar:%' OR m.perms LIKE 'qc:message:%';
DELETE FROM sys_menu
WHERE url = '/qc/message' OR perms LIKE 'qc:config:calendar:%' OR perms LIKE 'qc:message:%';
COMMIT;
