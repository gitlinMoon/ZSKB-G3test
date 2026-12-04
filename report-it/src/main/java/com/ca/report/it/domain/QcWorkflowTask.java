package com.ca.report.it.domain;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;

/** 新流程任务窗口与初判规则快照；仅存在该行的任务采用V2，旧任务不自动转换。 */
public class QcWorkflowTask implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long taskId;
    private Integer workflowVersion;
    private Integer assessmentYear;
    private Date openingDate;
    private Date normalDueDate;
    private Boolean lateEnabled;
    private Integer graceDays;
    private Date finalEndAt;
    private String sourceKind;
    private Long sourceId;
    private String policyVersion;
    private String initialRuleJson;
    private BigDecimal fullScoreSnapshot;
    private Date createdAt;
    private String scoringMode = "BATCH";
    private String assessmentPhase = "BATCH";
    private Long collectionTaskId;

    public Long getTaskId() { return taskId; }
    public void setTaskId(Long value) { this.taskId = value; }
    public Integer getWorkflowVersion() { return workflowVersion; }
    public void setWorkflowVersion(Integer value) { this.workflowVersion = value; }
    public Integer getAssessmentYear() { return assessmentYear; }
    public void setAssessmentYear(Integer value) { this.assessmentYear = value; }
    public Date getOpeningDate() { return openingDate; }
    public void setOpeningDate(Date value) { this.openingDate = value; }
    public Date getNormalDueDate() { return normalDueDate; }
    public void setNormalDueDate(Date value) { this.normalDueDate = value; }
    public Boolean getLateEnabled() { return lateEnabled; }
    public void setLateEnabled(Boolean value) { this.lateEnabled = value; }
    public Integer getGraceDays() { return graceDays; }
    public void setGraceDays(Integer value) { this.graceDays = value; }
    public Date getFinalEndAt() { return finalEndAt; }
    public void setFinalEndAt(Date value) { this.finalEndAt = value; }
    public String getSourceKind() { return sourceKind; }
    public void setSourceKind(String value) { this.sourceKind = value; }
    public Long getSourceId() { return sourceId; }
    public void setSourceId(Long value) { this.sourceId = value; }
    public String getPolicyVersion() { return policyVersion; }
    public void setPolicyVersion(String value) { this.policyVersion = value; }
    public String getInitialRuleJson() { return initialRuleJson; }
    public void setInitialRuleJson(String value) { this.initialRuleJson = value; }
    public BigDecimal getFullScoreSnapshot() { return fullScoreSnapshot; }
    public void setFullScoreSnapshot(BigDecimal value) { this.fullScoreSnapshot = value; }
    public Date getCreatedAt() { return createdAt; }
    public void setCreatedAt(Date value) { this.createdAt = value; }
    public String getScoringMode() { return scoringMode; }
    public void setScoringMode(String value) { scoringMode = value; }
    public String getAssessmentPhase() { return assessmentPhase; }
    public void setAssessmentPhase(String value) { assessmentPhase = value; }
    public Long getCollectionTaskId() { return collectionTaskId; }
    public void setCollectionTaskId(Long value) { collectionTaskId = value; }
}
