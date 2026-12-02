package com.ca.report.it.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 集团抽验复核 Service
 */
public interface IQcReviewService
{
    public com.ca.report.it.domain.QcReviewPageData getReviewPageData();

    public List<Map<String, Object>> selectReviewList(Map<String, Object> params);
    public List<Map<String, Object>> selectReviewPage(Map<String, Object> params);
    public Map<String,Object> getReviewMaterial(Long subId);
    public void correct(Long subId, String conclusion, BigDecimal deductAmount, String deductReason, String comment,
                        boolean returnForCorrection, String returnReason, String correctionRequirement,
                        String correctionReason, Long rowRevision, String requestKey);

    /**
     * 复核裁定：通过 / 扣分。
     * 替换该期间有效结果并重算年度分，旧轮裁定保留；任务置已计分。
     */
    public void confirm(Long subId, String conclusion, BigDecimal deductAmount, String deductReason, String comment);

    /** 打回也作出本轮裁定，旧材料和分数历史保留。 */
    public void confirm(Long subId, String conclusion, BigDecimal deductAmount, String deductReason, String comment,
                        boolean returnForCorrection, String returnReason, String correctionRequirement);
}
