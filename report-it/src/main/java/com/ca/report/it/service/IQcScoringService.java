package com.ca.report.it.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import com.ca.report.it.domain.QcSubmission;
import com.ca.report.it.domain.QcTask;

/**
 * 质控自动判分 Service
 */
public interface IQcScoringService
{
    /**
     * 提交后按 rule_json 判分。
     * 返回任务最终状态：已计分 / 待复核 / 已提交（无规则的 B/C 级）。
     */
    public String scoreOnSubmit(QcTask task, QcSubmission sub);
    public void scoreOnReview(QcTask task, QcSubmission sub, BigDecimal amount, String reason);

    /**
     * 追加一条扣分（人工复核 type=review / 逾期缺口 type=period），
     * 同 period+type 幂等替换，同步重算年度 final_score。
     */
    public void appendDeduct(Long orgId, Long itemId, Integer year, String period, String batch,
                             String reason, BigDecimal points, String source, String type);

    /** 冲销：移除该机构该事项指定 period+type 的扣分条目并重算年度 final_score（逾期补交撤销缺口扣分） */
    public void removePeriodDeduct(Long orgId, Long itemId, String period, String type);

    /** 读取扣分明细合计 */
    public BigDecimal sumDeducts(String deductJson);

    /**
     * 台账计分（ZGZL ledger 规则）：整体替换该机构该年度全部 type=ledger 条目并重算，
     * entries：[{period,batch,reason,points}]
     */
    public void upsertLedger(Long orgId, Integer year, List<Map<String, Object>> entries, String source);
}
