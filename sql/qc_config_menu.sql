-- 质控配置维护菜单：上报日历 / 机构管理 / 事项管理（授权 qc_admin role_id=100）
insert into sys_menu (menu_id, menu_name, parent_id, order_num, url, target, menu_type, visible, is_refresh, perms, icon, create_by, create_time, remark)
select 2007, '上报日历', 2000, 6, '/qc/config/calendar', '', 'C', '0', '1', 'qc:config:calendar:view', 'fa fa-calendar', 'admin', now(), '质控上报日历维护'
from dual where not exists (select 1 from sys_menu where menu_id = 2007);
insert into sys_menu (menu_id, menu_name, parent_id, order_num, url, target, menu_type, visible, is_refresh, perms, icon, create_by, create_time, remark)
select 2008, '机构管理', 2000, 7, '/qc/config/org', '', 'C', '0', '1', 'qc:config:org:view', 'fa fa-hospital-o', 'admin', now(), '质控机构维护'
from dual where not exists (select 1 from sys_menu where menu_id = 2008);
insert into sys_menu (menu_id, menu_name, parent_id, order_num, url, target, menu_type, visible, is_refresh, perms, icon, create_by, create_time, remark)
select 2009, '事项管理', 2000, 8, '/qc/config/item', '', 'C', '0', '1', 'qc:config:item:view', 'fa fa-list-ul', 'admin', now(), '质控事项维护'
from dual where not exists (select 1 from sys_menu where menu_id = 2009);

-- 授权 qc_admin
insert into sys_role_menu (role_id, menu_id)
select 100, m.menu_id from sys_menu m
where m.menu_id in (2007, 2008, 2009)
  and not exists (select 1 from sys_role_menu rm where rm.role_id = 100 and rm.menu_id = m.menu_id);
