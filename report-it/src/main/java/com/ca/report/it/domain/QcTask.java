package com.ca.report.it.domain;

import com.ruoyi.common.core.domain.BaseEntity;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 质控填报任务实例 qc_it_task
 */
public class QcTask extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    private Long taskId;
    private Long orgId;
    private Long itemId;
    private String formId;
    private String periodKey;
    private String batch;
    private Date dueDate;
    private Date remindAt;
    private String status;
    private Long assigneeId;
    private Long rowRevision;
    private boolean canSubmit;
    private boolean canWithdraw;
    public boolean isCanSubmit() { return canSubmit; }
    public void setCanSubmit(boolean canSubmit) { this.canSubmit = canSubmit; }
    public boolean isCanWithdraw() { return canWithdraw; }
    public void setCanWithdraw(boolean canWithdraw) { this.canWithdraw = canWithdraw; }

    /** 联查展示字段 */
    private String orgCode;
    private String orgName;
    private String itemCode;
    private String itemName;
    /** 事项序号（联查 qc_it_item.no，用于合并包表单按节过滤） */
    private Integer itemNo;
    private String autoLevel;
    private BigDecimal itemScore;
    private String formName;
    private String formType;
    private String assigneeName;
    /** 提交时间（联查） */
    private Date submittedTime;
    /** 是否已有提交 */
    private Long subId;
    /** Latest material status is independent of task workflow status. */
    private String subStatus;
    public String getSubStatus() { return subStatus; }
    public void setSubStatus(String value) { this.subStatus = value; }

    public Long getTaskId() { return taskId; }
    public Long getRowRevision() { return rowRevision; }
    public void setRowRevision(Long rowRevision) { this.rowRevision = rowRevision; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public String getFormId() { return formId; }
    public void setFormId(String formId) { this.formId = formId; }
    public String getPeriodKey() { return periodKey; }
    public String getPeriodLabel() {
        Object scheduled=getParams().get("periodLabel");
        return scheduled instanceof String label && !label.isBlank() ? label : com.ca.report.it.util.QcPeriodLabels.label(periodKey);
    }
    public void setPeriodKey(String periodKey) { this.periodKey = periodKey; }
    public String getBatch() { return batch; }
    public void setBatch(String batch) { this.batch = batch; }
    public Date getDueDate() { return dueDate; }
    public void setDueDate(Date dueDate) { this.dueDate = dueDate; }
    public Date getRemindAt() { return remindAt; }
    public void setRemindAt(Date remindAt) { this.remindAt = remindAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getAssigneeId() { return assigneeId; }
    public void setAssigneeId(Long assigneeId) { this.assigneeId = assigneeId; }
    public String getOrgCode() { return orgCode; }
    public void setOrgCode(String orgCode) { this.orgCode = orgCode; }
    public String getOrgName() { return orgName; }
    public void setOrgName(String orgName) { this.orgName = orgName; }
    public String getItemCode() { return itemCode; }
    public void setItemCode(String itemCode) { this.itemCode = itemCode; }
    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }
    public Integer getItemNo() { return itemNo; }
    public void setItemNo(Integer itemNo) { this.itemNo = itemNo; }
    public String getAutoLevel() { return autoLevel; }
    public void setAutoLevel(String autoLevel) { this.autoLevel = autoLevel; }
    public BigDecimal getItemScore() { return itemScore; }
    public void setItemScore(BigDecimal itemScore) { this.itemScore = itemScore; }
    public String getFormName() { return formName; }
    public void setFormName(String formName) { this.formName = formName; }
    public String getFormType() { return formType; }
    public void setFormType(String formType) { this.formType = formType; }
    public String getAssigneeName() { return assigneeName; }
    public void setAssigneeName(String assigneeName) { this.assigneeName = assigneeName; }
    public Date getSubmittedTime() { return submittedTime; }
    public void setSubmittedTime(Date submittedTime) { this.submittedTime = submittedTime; }
    public Long getSubId() { return subId; }
    public void setSubId(Long subId) { this.subId = subId; }
}
