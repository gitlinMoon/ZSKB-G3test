package com.ca.report.it.domain;

import java.io.Serializable;
import java.util.Date;

/**
 * 提交记录 qc_it_submission
 */
public class QcSubmission implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long subId;
    private Long taskId;
    private Integer formVersion;
    private String valuesJson;
    /** 已提交（旧版）/待复核/自动计分/复核通过/复核扣分/已撤回 */
    private String status;
    /** dingtalk/pc/email */
    private String submitSource;
    private Long submittedBy;
    private Date submittedTime;
    private Integer versionNo;
    private String requestKey;
    private String requestHash;
    private String formSnapshotJson;
    private String ruleSnapshotJson;
    private Long withdrawnBy;
    private Date withdrawnTime;
    private String submittedByName;
    private String withdrawnByName;
    public String getSubmittedByName() { return submittedByName; }
    public void setSubmittedByName(String value) { submittedByName = value; }
    public String getWithdrawnByName() { return withdrawnByName; }
    public void setWithdrawnByName(String value) { withdrawnByName = value; }

    public Integer getVersionNo() { return versionNo; }
    public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
    public String getRequestKey() { return requestKey; }
    public void setRequestKey(String requestKey) { this.requestKey = requestKey; }
    public String getRequestHash() { return requestHash; }
    public void setRequestHash(String requestHash) { this.requestHash = requestHash; }
    public String getFormSnapshotJson() { return formSnapshotJson; }
    public void setFormSnapshotJson(String formSnapshotJson) { this.formSnapshotJson = formSnapshotJson; }
    public String getRuleSnapshotJson() { return ruleSnapshotJson; }
    public void setRuleSnapshotJson(String ruleSnapshotJson) { this.ruleSnapshotJson = ruleSnapshotJson; }
    public Long getWithdrawnBy() { return withdrawnBy; }
    public void setWithdrawnBy(Long withdrawnBy) { this.withdrawnBy = withdrawnBy; }
    public Date getWithdrawnTime() { return withdrawnTime; }
    public void setWithdrawnTime(Date withdrawnTime) { this.withdrawnTime = withdrawnTime; }

    public Long getSubId() { return subId; }
    public void setSubId(Long subId) { this.subId = subId; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public Integer getFormVersion() { return formVersion; }
    public void setFormVersion(Integer formVersion) { this.formVersion = formVersion; }
    public String getValuesJson() { return valuesJson; }
    public void setValuesJson(String valuesJson) { this.valuesJson = valuesJson; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSubmitSource() { return submitSource; }
    public void setSubmitSource(String submitSource) { this.submitSource = submitSource; }
    public Long getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(Long submittedBy) { this.submittedBy = submittedBy; }
    public Date getSubmittedTime() { return submittedTime; }
    public void setSubmittedTime(Date submittedTime) { this.submittedTime = submittedTime; }
}
