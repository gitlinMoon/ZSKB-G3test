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

    /**
     * 复核裁定：通过 / 扣分。
     * 扣分追加进 qc_it_score_detail 并重算年度分；任务置已计分。
     */
    public void confirm(Long subId, String conclusion, BigDecimal deductAmount, String deductReason, String comment);
}
