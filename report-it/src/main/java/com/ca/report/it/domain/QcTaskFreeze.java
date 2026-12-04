package com.ca.report.it.domain;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;

/** 某任务的唯一冻结及初判记录；无有效材料时frozenSubId为空，仍保存缺报结果。 */
public class QcTaskFreeze implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long freezeId;
    private Long taskId;
    private Long frozenSubId;
    private Date frozenAt;
    private String freezeReason;
    private String formSnapshotJson;
    private String ruleSnapshotJson;
    private String valuesSnapshotJson;
    private BigDecimal initialDeduct;
    private String initialDetailJson;
    private Date processedAt;

    public Long getFreezeId() { return freezeId; }
    public void setFreezeId(Long value) { this.freezeId = value; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long value) { this.taskId = value; }
    public Long getFrozenSubId() { return frozenSubId; }
    public void setFrozenSubId(Long value) { this.frozenSubId = value; }
    public Date getFrozenAt() { return frozenAt; }
    public void setFrozenAt(Date value) { this.frozenAt = value; }
    public String getFreezeReason() { return freezeReason; }
    public void setFreezeReason(String value) { this.freezeReason = value; }
    public String getFormSnapshotJson() { return formSnapshotJson; }
    public void setFormSnapshotJson(String value) { this.formSnapshotJson = value; }
    public String getRuleSnapshotJson() { return ruleSnapshotJson; }
    public void setRuleSnapshotJson(String value) { this.ruleSnapshotJson = value; }
    public String getValuesSnapshotJson() { return valuesSnapshotJson; }
    public void setValuesSnapshotJson(String value) { this.valuesSnapshotJson = value; }
    public BigDecimal getInitialDeduct() { return initialDeduct; }
    public void setInitialDeduct(BigDecimal value) { this.initialDeduct = value; }
    public String getInitialDetailJson() { return initialDetailJson; }
    public void setInitialDetailJson(String value) { this.initialDetailJson = value; }
    public Date getProcessedAt() { return processedAt; }
    public void setProcessedAt(Date value) { this.processedAt = value; }
}
