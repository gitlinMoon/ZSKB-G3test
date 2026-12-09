-- 质控实时看板菜单及四角色授权（2026-12-09，幂等）
-- 说明：仅追加菜单 2010 (/qc/dashboard) 并授权给 qc_ops / qc_leader / qc_filler / qc_admin，不改动任何已有菜单或业务表。

INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, url, target, menu_type, visible, is_refresh, perms, icon, create_by, create_time, remark)
SELECT 2010, '质控看板', 2000, 0, '/qc/dashboard', '', 'C', '0', '1', 'qc:dashboard:view', 'fa fa-dashboard', 'admin', NOW(), '质控实时监控看板'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id = 2010);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, 2010
FROM sys_role r
WHERE r.role_key IN ('qc_ops', 'qc_leader', 'qc_filler', 'qc_admin')
  AND NOT EXISTS (
      SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.role_id AND rm.menu_id = 2010
  );
