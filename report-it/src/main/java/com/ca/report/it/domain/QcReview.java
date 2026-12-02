package com.ca.report.it.domain;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 集团抽验复核记录 qc_it_review
 */
public class QcReview implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long reviewId;
    private Long subId;
    private Long reviewerId;
    /** 通过/扣分 */
    private String conclusion;
    private BigDecimal deductAmount;
    private String deductReason;
    private String comment;
    private Date reviewTime;
    private boolean returnForCorrection;
    private String returnReason;
    private String correctionRequirement;

    public boolean isReturnForCorrection() { return returnForCorrection; }
    public void setReturnForCorrection(boolean value) { returnForCorrection = value; }
    public String getReturnReason() { return returnReason; }
    public void setReturnReason(String value) { returnReason = value; }
    public String getCorrectionRequirement() { return correctionRequirement; }
    public void setCorrectionRequirement(String value) { correctionRequirement = value; }

    public Long getReviewId() { return reviewId; }
    public void setReviewId(Long reviewId) { this.reviewId = reviewId; }
    public Long getSubId() { return subId; }
    public void setSubId(Long subId) { this.subId = subId; }
    public Long getReviewerId() { return reviewerId; }
    public void setReviewerId(Long reviewerId) { this.reviewerId = reviewerId; }
    public String getConclusion() { return conclusion; }
    public void setConclusion(String conclusion) { this.conclusion = conclusion; }
    public BigDecimal getDeductAmount() { return deductAmount; }
    public void setDeductAmount(BigDecimal deductAmount) { this.deductAmount = deductAmount; }
    public String getDeductReason() { return deductReason; }
    public void setDeductReason(String deductReason) { this.deductReason = deductReason; }
    public String getComment() { return comment; }
    public void setComment(String comment) { this.comment = comment; }
    public Date getReviewTime() { return reviewTime; }
    public void setReviewTime(Date reviewTime) { this.reviewTime = reviewTime; }
}
