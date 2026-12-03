package com.ca.report.it.domain;

import com.ruoyi.common.core.domain.BaseEntity;

/**
 * 机构扩展信息 qc_it_org
 */
public class QcOrg extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    private Long orgId;
    private Long deptId;
    private String orgCode;
    private String orgName;
    private Long leaderId;
    private String leaderName;
    private String leaderLoginName;
    public String getLeaderName() { return leaderName; }
    public void setLeaderName(String name) { leaderName=name; }
    public String getLeaderLoginName() { return leaderLoginName; }
    public void setLeaderLoginName(String name) { leaderLoginName=name; }
    private String status;

    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public Long getDeptId() { return deptId; }
    public void setDeptId(Long deptId) { this.deptId = deptId; }
    public String getOrgCode() { return orgCode; }
    public void setOrgCode(String orgCode) { this.orgCode = orgCode; }
    public String getOrgName() { return orgName; }
    public void setOrgName(String orgName) { this.orgName = orgName; }
    public Long getLeaderId() { return leaderId; }
    public void setLeaderId(Long leaderId) { this.leaderId = leaderId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
