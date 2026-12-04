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
        for (QcTask task : tasks)
        {
            var workflow=workflows.window(task.getTaskId());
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
