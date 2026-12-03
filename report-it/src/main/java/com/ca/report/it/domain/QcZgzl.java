package com.ca.report.it.domain;

import java.util.Date;

/**
 * 整改台账 qc_it_zgzl
 */
public class QcZgzl
{
    private java.util.List<Long> managedOrgIds;
    public java.util.List<Long> getManagedOrgIds() { return managedOrgIds; }
    public void setManagedOrgIds(java.util.List<Long> ids) { this.managedOrgIds=ids; }
    private Long zgzlId;
    private Long orgId;
    private String source;
    private String problem;
    private String measure;
    private Long ownerId;
    private Date dueDate;
    private String verify;
    private Date closedAt;
    private String status;
    private Date createTime;
    private Date updateTime;

    /** 联查/查询字段 */
    private String orgCode;
    private String orgName;
    private String ownerName;

    public Long getZgzlId() { return zgzlId; }
    public void setZgzlId(Long zgzlId) { this.zgzlId = zgzlId; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getProblem() { return problem; }
    public void setProblem(String problem) { this.problem = problem; }
    public String getMeasure() { return measure; }
    public void setMeasure(String measure) { this.measure = measure; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public Date getDueDate() { return dueDate; }
    public void setDueDate(Date dueDate) { this.dueDate = dueDate; }
    public String getVerify() { return verify; }
    public void setVerify(String verify) { this.verify = verify; }
    public Date getClosedAt() { return closedAt; }
    public void setClosedAt(Date closedAt) { this.closedAt = closedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public String getOrgCode() { return orgCode; }
    public void setOrgCode(String orgCode) { this.orgCode = orgCode; }
    public String getOrgName() { return orgName; }
    public void setOrgName(String orgName) { this.orgName = orgName; }
    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
}
