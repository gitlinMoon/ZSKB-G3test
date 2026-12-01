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
    /** 提交（一任务一提交，重交走更新；photo/file 字段值=附件ID数组自动回填）；返回 {subId} */
    public Map<String, Object> submit(Long taskId, String valuesJson);
}
