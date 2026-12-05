package com.ca.report.it.service;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.mapper.QcTaskMapper;

/**
 * 填报任务 Service 实现
 */
@Service
public class QcTaskServiceImpl implements IQcTaskService
{
    @Autowired
    private QcTaskMapper taskMapper;

    @Autowired
    private QcScopeService scopeService;
    @Autowired private QcSubmissionPolicy submissionPolicy;
    @Autowired private QcWorkflowService workflows;
    @Autowired private QcAnnualMaterialService annualMaterials;
    @Autowired private QcScheduleService schedules;

    @Override
    public List<QcTask> selectTaskList(QcTask query)
    {
        applyScope(query);
        return decorate(taskMapper.selectTaskList(query));
    }

    @Override
    public List<QcTask> selectTaskPage(QcTask query)
    {
        applyScope(query);
        // PageHelper applies to the next query: permission lookups must finish first.
        com.ruoyi.common.utils.PageUtils.startPage();
        return decorate(taskMapper.selectTaskList(query));
    }

    private List<QcTask> decorate(List<QcTask> tasks)
    {
        var metadata=schedules.taskMetadata(tasks.stream().map(QcTask::getTaskId).toList());
        for (QcTask task : tasks)
        {
            if(metadata.containsKey(task.getTaskId()))task.getParams().putAll(metadata.get(task.getTaskId()));
            var workflow=workflows.window(task.getTaskId());
            if(workflow!=null)
            {
                task.getParams().put("workflowVersion",workflow.getWorkflowVersion());
                task.getParams().put("assessmentPhase",workflow.getAssessmentPhase());
                task.getParams().put("finalDue",workflows.timeWindow(workflow).getFinalEndExclusive()
                    .atZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toLocalDate().minusDays(1).toString());
            }
            if(workflow!=null && "ANNUAL_COUNT".equals(workflow.getScoringMode()))
            {
                task.setCanSubmit(false);task.setCanWithdraw(false);
                if("FINAL".equals(workflow.getAssessmentPhase()))
                {
                    try{annualMaterials.checkCollectionWrite(task.getTaskId());task.setCanSubmit(true);}
                    catch(com.ruoyi.common.exception.ServiceException e){task.setCanSubmit(false);}
                }
                continue;
            }
            var latest = task.getSubId() == null ? null : new com.ca.report.it.domain.QcSubmission();
            if (latest != null) { latest.setStatus(task.getSubStatus()); }
            try { scopeService.checkTaskWriteAccess(task); submissionPolicy.checkSubmit(task, latest); task.setCanSubmit(true); }
            catch (com.ruoyi.common.exception.ServiceException e) { task.setCanSubmit(false); }
            try { scopeService.checkTaskWriteAccess(task); submissionPolicy.checkWithdraw(task, latest); task.setCanWithdraw(true); }
            catch (com.ruoyi.common.exception.ServiceException e) { task.setCanWithdraw(false); }
        }
        return tasks;
    }

    @Override
    public QcTask selectTaskById(Long taskId)
    {
        QcTask task = taskMapper.selectTaskById(taskId);
        scopeService.checkTaskAccess(task);
        return task;
    }

    /** 按登录人身份收敛查询范围 */
    private void applyScope(QcTask query)
    {
        scopeService.checkNonReviewAccess();
        Object workflowMode=query.getParams().get("workflowMode");
        if(workflowMode!=null && !java.util.Set.of("","FORMAL","LEGACY").contains(String.valueOf(workflowMode)))
            throw new com.ruoyi.common.exception.ServiceException("请选择有效的任务流程");
        query.getParams().remove("managedOrgIds");
        if (!scopeService.isGroupAdmin())
        {
            if(scopeService.hasRole(QcScopeService.ROLE_LEADER))
            {
                query.getParams().put("managedOrgIds",scopeService.managedOrgIds());
                return;
            }
            com.ca.report.it.domain.QcOrg org = scopeService.currentOrg();
            if (org == null)
            {
                query.setOrgId(-1L);
            }
            else
            {
                query.setOrgId(org.getOrgId());
            }
            if (!scopeService.hasRole(QcScopeService.ROLE_LEADER))
            {
                query.setAssigneeId(com.ruoyi.common.utils.ShiroUtils.getUserId());
                if (!scopeService.hasRole(QcScopeService.ROLE_FILLER)) { query.setOrgId(-1L); }
            }
        }
    }
}
