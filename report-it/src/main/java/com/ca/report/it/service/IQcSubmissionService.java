package com.ca.report.it.service;

import java.util.List;
import java.util.Map;

/**
 * 填报与提交 Service
 */
public interface IQcSubmissionService
{
    /** 填报页数据：task/form(解析后)/submission/attachments(按fieldKey分组) */
    public Map<String, Object> getFillData(Long taskId);
    public Map<String, Object> getFillData(Long taskId, Long subId, boolean editing);
    public List<com.ca.report.it.domain.QcSubmission> history(Long taskId);
    /** Internal compatibility entry; HTTP callers must provide request key and revision. */
    public Map<String, Object> submit(Long taskId, String valuesJson);
    public Map<String, Object> submit(Long taskId, String valuesJson, String requestKey, Long expectedRevision);
    public void withdraw(Long taskId, Long subId, Long expectedRevision);
}
