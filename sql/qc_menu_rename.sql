-- 菜单更名：质控上报 → 信息部-日常检查上报（2026-11-30，与 report-it 模块拆分同批）
-- 仅改顶级菜单名；子菜单名/权限串/授权关系均不动。幂等：已是新名时无副作用。
update sys_menu set menu_name = '信息部-日常检查上报'
where menu_id = 2000 and menu_name = '质控上报';
