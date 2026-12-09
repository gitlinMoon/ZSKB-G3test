package com.ca.report.it.domain;

import java.util.Date;

/**
 * 事项分配（机构×事项→填写人） qc_it_assignment
 */
public class QcAssignment
{
    private Long assignId;
    private Long orgId;
    private Long itemId;
    private Long assigneeId;
    private Long assignerId;
    private Date updateTime;

    /** 联查展示字段 */
    private String itemCode; // 事项码
    private String itemName;
    private Integer itemNo;
    private String formName;
    private String assigneeName;

    public Long getAssignId() { return assignId; }
    public void setAssignId(Long assignId) { this.assignId = assignId; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public Long getAssigneeId() { return assigneeId; }
    public void setAssigneeId(Long assigneeId) { this.assigneeId = assigneeId; }
    public Long getAssignerId() { return assignerId; }
    public void setAssignerId(Long assignerId) { this.assignerId = assignerId; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public String getItemCode() { return itemCode; }
    public void setItemCode(String itemCode) { this.itemCode = itemCode; }
    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }
    public Integer getItemNo() { return itemNo; }
    public void setItemNo(Integer itemNo) { this.itemNo = itemNo; }
    public String getFormName() { return formName; }
    public void setFormName(String formName) { this.formName = formName; }
    public String getAssigneeName() { return assigneeName; }
    public void setAssigneeName(String assigneeName) { this.assigneeName = assigneeName; }
}
