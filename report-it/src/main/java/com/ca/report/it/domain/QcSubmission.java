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
    /** 已提交/待复核/复核通过/复核扣分 */
    private String status;
    /** dingtalk/pc/email */
    private String submitSource;
    private Long submittedBy;
    private Date submittedTime;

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
