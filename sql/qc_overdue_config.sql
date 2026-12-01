-- 质控：逾期提交开关（true=允许逾期补交并冲销该期间缺口扣分；false=逾期后禁止提交）
INSERT INTO sys_config (config_name, config_key, config_value, config_type, create_by, create_time, remark)
SELECT '质控逾期是否允许提交', 'qc.overdue.allowSubmit', 'true', 'Y', 'admin', SYSDATE(), '逾期补交允许时自动冲销此前记的期间缺口扣分'
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'qc.overdue.allowSubmit');
