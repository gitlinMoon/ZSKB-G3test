-- 候选迁移：须先备份，并核对旧分预览后才允许应用原库。
-- MySQL 5.7 的 ALTER TABLE 会隐式提交，不能靠事务回滚DDL。
-- 此脚本不重算旧年度结果、不修改扣分历史；扩大存储精度不恢复已经舍入的数据。
ALTER TABLE qc_it_item MODIFY COLUMN score DECIMAL(6,2) NOT NULL COMMENT '分值';
ALTER TABLE qc_it_review MODIFY COLUMN deduct_amount DECIMAL(6,2) NULL DEFAULT 0.00 COMMENT '扣分值';
ALTER TABLE qc_it_score_detail MODIFY COLUMN final_score DECIMAL(6,2) NOT NULL DEFAULT 0.00 COMMENT '最终得分';

-- 已确认总分口径：仅修改当前事项定义，旧结果由独立预览方案处理。
UPDATE qc_it_item SET score = 3.00 WHERE code = 'MMSQ' AND score = 1.00;

SELECT SUM(score) AS configured_full_score FROM qc_it_item WHERE status = '0';
SELECT table_name, column_name, numeric_scale FROM information_schema.columns
WHERE table_schema = DATABASE() AND
    ((table_name = 'qc_it_item' AND column_name = 'score')
     OR (table_name = 'qc_it_review' AND column_name = 'deduct_amount')
     OR (table_name = 'qc_it_score_detail' AND column_name = 'final_score'));
