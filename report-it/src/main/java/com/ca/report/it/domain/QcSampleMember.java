package com.ca.report.it.domain;

import java.io.Serializable;

/** OPEN task identity roster; freeze/selection is completed once at SEALED, including missing material. */
public class QcSampleMember implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long memberId;
    private Long batchId;
    private Long taskId;
    private Long freezeId;
    private Long orgId;
    private Long itemId;
    private Integer assessmentYear;
    private Boolean eligible;
    private Boolean selected;

    public Long getMemberId() { return memberId; }
    public void setMemberId(Long value) { memberId = value; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long value) { batchId = value; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long value) { taskId = value; }
    public Long getFreezeId() { return freezeId; }
    public void setFreezeId(Long value) { freezeId = value; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long value) { orgId = value; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long value) { itemId = value; }
    public Integer getAssessmentYear() { return assessmentYear; }
    public void setAssessmentYear(Integer value) { assessmentYear = value; }
    public Boolean getEligible() { return eligible; }
    public void setEligible(Boolean value) { eligible = value; }
    public Boolean getSelected() { return selected; }
    public void setSelected(Boolean value) { selected = value; }
}
