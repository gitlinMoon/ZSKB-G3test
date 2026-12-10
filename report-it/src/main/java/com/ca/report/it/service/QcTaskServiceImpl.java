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
    @Autowired private com.ca.report.it.mapper.QcProgressScoreMapper scoreMapper;
    @Autowired private QcAnnualResultResolver annualResults;
    @Autowired private QcYearService yearService;
    @Autowired(required = false) private java.time.Clock clock = java.time.Clock.systemUTC();

    private java.time.LocalDate businessDate()
    {
        return java.time.LocalDate.now(clock.withZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE));
    }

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
        if (tasks == null || tasks.isEmpty()) { return tasks; }
        var taskIds = tasks.stream().map(QcTask::getTaskId).toList();
        var metadata=schedules.taskMetadata(taskIds);
        var scoreViews=new java.util.HashMap<Long,java.util.Map<String,Object>>();
        for(var row:scoreMapper.statesByTaskIds(taskIds))scoreViews.put(((Number)row.get("taskId")).longValue(),row);
        for (QcTask task : tasks)
        {
            if(metadata.containsKey(task.getTaskId()))task.getParams().putAll(metadata.get(task.getTaskId()));
            var workflow=workflows.window(task.getTaskId());
            if(workflow!=null)
            {
                task.getParams().put("workflowVersion",workflow.getWorkflowVersion());
                task.getParams().put("assessmentPhase",workflow.getAssessmentPhase());
                task.getParams().put("sourceKind",workflow.getSourceKind());
                if ("ZGZL".equals(workflow.getSourceKind()) && yearService.isDynamicTaskCancelled(task.getTaskId()))
                {
                    task.setStatus("已撤销");
                    task.setCanSubmit(false);
                    task.setCanWithdraw(false);
                    continue;
                }
                var opens = QcWorkflowService.businessDate(workflow.getOpeningDate());
                var normalDue = QcWorkflowService.businessDate(workflow.getNormalDueDate());
                var finalDue = workflows.timeWindow(workflow).getFinalEndExclusive()
                    .atZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toLocalDate().minusDays(1);
                var today = businessDate();
                task.getParams().put("openDate", opens.toString());
                String displayStatus = null;
                if ("待填报".equals(task.getStatus()))
                {
                    if (opens.isAfter(today)) { displayStatus = "未开启"; }
                    else if (today.isAfter(finalDue)) { displayStatus = "已逾期（待冻结）"; }
                    else if (normalDue != null && today.isAfter(normalDue)) { displayStatus = "补交期未交"; }
                }
                var score=scoreViews.get(task.getTaskId());
                if(score!=null && score.get("freezeId")!=null && !"STAGE".equals(workflow.getAssessmentPhase()))
                    task.getParams().put("taskEffectiveDeduct","ANNUAL_COUNT".equals(workflow.getScoringMode())?
                        annualResults.resolve(workflows.frozen(task.getTaskId()),workflow).get("effectiveDeduct"):
                        "COMPLETED".equals(score.get("reviewStatus"))?score.get("effectiveDeduct"):score.get("initialDeduct"));
                task.getParams().put("finalDue", finalDue.toString());
                if(java.util.Set.of("MAIL","EVENT").contains(workflow.getSourceKind()))
                {
                    if (displayStatus != null) { task.setStatus(displayStatus); }
                    task.setCanSubmit(false);task.setCanWithdraw(false);task.getParams().put("channelTask",true);continue;
                }
                if("ANNUAL_COUNT".equals(workflow.getScoringMode()))
                {
                    task.setCanSubmit(false);task.setCanWithdraw(false);
                    if("FINAL".equals(workflow.getAssessmentPhase()))
                    {
                        try{annualMaterials.checkCollectionWrite(task.getTaskId());task.setCanSubmit(true);}
                        catch(com.ruoyi.common.exception.ServiceException e){task.setCanSubmit(false);}
                    }
                    if (displayStatus != null) { task.setStatus(displayStatus); }
                    continue;
                }
                var latest = task.getSubId() == null ? null : new com.ca.report.it.domain.QcSubmission();
                if (latest != null) { latest.setStatus(task.getSubStatus()); }
                try { scopeService.checkTaskWriteAccess(task); submissionPolicy.checkSubmit(task, latest); task.setCanSubmit(true); }
                catch (com.ruoyi.common.exception.ServiceException e) { task.setCanSubmit(false); }
                try { scopeService.checkTaskWriteAccess(task); submissionPolicy.checkWithdraw(task, latest); task.setCanWithdraw(true); }
                catch (com.ruoyi.common.exception.ServiceException e) { task.setCanWithdraw(false); }
                if (displayStatus != null) { task.setStatus(displayStatus); }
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
        var today = businessDate();
        query.getParams().put("businessDate", today.toString());
        query.getParams().put("businessDayStart", java.util.Date.from(today.atStartOfDay(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toInstant()));
        query.getParams().put("hideFutureAnnualClose", scopeService.hasRole(QcScopeService.ROLE_FILLER) && !scopeService.hasRole(QcScopeService.ROLE_LEADER) && !scopeService.isGroupAdmin());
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
