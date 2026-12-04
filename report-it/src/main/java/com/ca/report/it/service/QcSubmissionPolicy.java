package com.ca.report.it.service;

import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.ca.report.it.domain.QcSubmission;
import com.ca.report.it.domain.QcTask;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.service.ISysConfigService;

/** Shared server-side guards; due_date includes the whole natural day in China. */
@Service
public class QcSubmissionPolicy
{
    @Autowired private ISysConfigService config;
    @Autowired private QcWorkflowService workflow;

    public static boolean pending(QcSubmission sub)
    {
        return sub != null && ("已提交".equals(sub.getStatus()) || "待复核".equals(sub.getStatus()));
    }

    public boolean pastDue(QcTask task)
    {
        return task.getDueDate() != null && LocalDate.now(ZoneId.of("Asia/Shanghai")).isAfter(
            java.time.Instant.ofEpochMilli(task.getDueDate().getTime()).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate());
    }

    public void checkAnnualDeadline(QcTask task)
    {
        String year = task.getPeriodKey().substring(0, 4);
        String value = config.selectConfigByKey("qc.annual.submitDeadline." + year);
        if (value == null || value.isBlank()) { return; } // Not configured yet: tracked as an acceptance prerequisite.
        LocalDate end;
        try { end = LocalDate.parse(value.trim()); }
        catch (RuntimeException e) { throw new ServiceException("年度填报截止日期配置无效，请联系管理员"); }
        if (LocalDate.now(ZoneId.of("Asia/Shanghai")).isAfter(end))
        { throw new ServiceException("已超过年度填报截止日期"); }
    }

    public void checkSubmit(QcTask task, QcSubmission latest)
    {
        if (workflow.lockedWindow(task.getTaskId()) != null)
        { workflow.checkSubmit(task, latest); return; }
        checkAnnualDeadline(task);
        if (pending(latest)) { throw new ServiceException("本轮材料待复核，请先撤回后再提交"); }
        if (pastDue(task))
        {
            if (latest != null) { throw new ServiceException("已过事项截止日期，不能再次提交"); }
            if ("false".equalsIgnoreCase(config.selectConfigByKey("qc.overdue.allowSubmit")))
            { throw new ServiceException("任务已逾期且不允许首次补交"); }
        }
        if (!java.util.Set.of("待填报", "已逾期", "已计分", "待重报").contains(task.getStatus()))
        { throw new ServiceException("任务当前状态不允许提交，请刷新后重试"); }
    }

    public void checkWithdraw(QcTask task, QcSubmission latest)
    {
        if (workflow.lockedWindow(task.getTaskId()) != null)
        { workflow.checkWithdraw(task, latest); return; }
        checkAnnualDeadline(task);
        if (pastDue(task)) { throw new ServiceException("已过事项截止日期，不能撤回"); }
        if (!pending(latest)) { throw new ServiceException("仅待复核材料可以撤回"); }
    }

    public void checkReturn(QcTask task)
    {
        if (task.getTaskId() != null && workflow.window(task.getTaskId()) != null)
        { throw new ServiceException("新流程不允许打回材料"); }
        checkAnnualDeadline(task);
        if (pastDue(task)) { throw new ServiceException("已过事项截止日期，不能打回；请直接完成本轮复核裁定"); }
    }
}
