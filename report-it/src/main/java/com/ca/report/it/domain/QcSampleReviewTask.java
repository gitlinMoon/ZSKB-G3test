package com.ca.report.it.domain;

import java.io.Serializable;
import java.util.Date;
import java.math.BigDecimal;

/** System-assigned review of one immutable freeze; no claimant or free-form submission identifier. */
public class QcSampleReviewTask implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long reviewTaskId;
    private Long batchId;
    private Long freezeId;
    private Long reviewerId;
    private String status;
    private Long rowRevision;
    private BigDecimal effectiveDeduct;
    private Long effectiveVerdictId;
    private Date createdAt;
    private Date assignedAt;
    private Date completedAt;

    public Long getReviewTaskId() { return reviewTaskId; }
    public void setReviewTaskId(Long value) { reviewTaskId = value; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long value) { batchId = value; }
    public Long getFreezeId() { return freezeId; }
    public void setFreezeId(Long value) { freezeId = value; }
    public Long getReviewerId() { return reviewerId; }
    public void setReviewerId(Long value) { reviewerId = value; }
    public String getStatus() { return status; }
    public void setStatus(String value) { status = value; }
    public Long getRowRevision() { return rowRevision; }
    public void setRowRevision(Long value) { rowRevision = value; }
    public BigDecimal getEffectiveDeduct() { return effectiveDeduct; }
    public void setEffectiveDeduct(BigDecimal value) { effectiveDeduct = value; }
    public Long getEffectiveVerdictId() { return effectiveVerdictId; }
    public void setEffectiveVerdictId(Long value) { effectiveVerdictId = value; }
    public Date getCreatedAt() { return createdAt; }
    public void setCreatedAt(Date value) { createdAt = value; }
    public Date getAssignedAt() { return assignedAt; }
    public void setAssignedAt(Date value) { assignedAt = value; }
    public Date getCompletedAt() { return completedAt; }
    public void setCompletedAt(Date value) { completedAt = value; }
}
