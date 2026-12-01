package com.ca.report.it.domain;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 事项年度得分明细 qc_it_score_detail
 */
public class QcScoreDetail implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long scoreId;
    private Long orgId;
    private Long itemId;
    private Integer year;
    /** 满分 = item.score */
    private BigDecimal finalScore;
    /** 扣分明细 [{period,batch,reason,points}] */
    private String deductJson;
    /** 进行中/待复核/已确认 */
    private String status;
    /** auto自动/email邮件解析/review人工抽验 */
    private String source;
    private Date updateTime;

    public Long getScoreId() { return scoreId; }
    public void setScoreId(Long scoreId) { this.scoreId = scoreId; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public Integer getYear() { return year; }
    public void setYear(Integer year) { this.year = year; }
    public BigDecimal getFinalScore() { return finalScore; }
    public void setFinalScore(BigDecimal finalScore) { this.finalScore = finalScore; }
    public String getDeductJson() { return deductJson; }
    public void setDeductJson(String deductJson) { this.deductJson = deductJson; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
}
