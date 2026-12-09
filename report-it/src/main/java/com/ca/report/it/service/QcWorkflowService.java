package com.ca.report.it.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import com.alibaba.fastjson2.JSON;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcInitialScoring;
import com.ca.report.it.util.QcWorkflowWindow;
import com.ruoyi.common.exception.ServiceException;

/** V2 window, final material freeze and initial verdict. Existing tasks stay V1. */
@Service
public class QcWorkflowService
{
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(QcWorkflowService.class);
    @Autowired private QcWorkflowMapper workflowMapper;
    @Autowired private QcSamplingService samplingService;
    @Autowired private QcTaskMapper taskMapper;
    @Autowired private QcSubmissionMapper submissionMapper;
    @Autowired private QcFormDefMapper formMapper;
    @Autowired private QcItemMapper itemMapper;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private QcAnnualMaterialService annualMaterials;
    @Autowired private QcYearService yearService;
    @Autowired @org.springframework.context.annotation.Lazy private QcBfService bf;
    @Autowired @org.springframework.context.annotation.Lazy private QcSjxhService sjxh;
    @Autowired @org.springframework.context.annotation.Lazy private QcCorrectiveService corrective;
    @Autowired @org.springframework.context.annotation.Lazy private QcRbService rb;
    @Autowired @org.springframework.context.annotation.Lazy private QcRuleCatalogService catalog;
    @Autowired(required = false) private Clock clock = Clock.systemUTC();

    public QcWorkflowTask window(Long taskId)
    { return taskId == null ? null : workflowMapper.selectWorkflow(taskId); }

    /** Current read after the caller has locked the task, rather than a stale MVCC snapshot. */
    public QcWorkflowTask lockedWindow(Long taskId)
    { return workflowMapper.selectWorkflowForUpdate(taskId); }

    public LocalDate today()
    { return LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE)); }

    public Long previousFrozenTaskForInterval(Long taskId)
    {
        var prior = workflowMapper.selectPriorFrozenForInterval(taskId);
        if (prior.isEmpty()) return null;
        return ((Number)prior.get(prior.size() - 1).get("taskId")).longValue();
    }

    public QcTaskFreeze frozen(Long taskId)
    { return workflowMapper.selectFreeze(taskId); }

    public static LocalDate businessDate(Date date)
    {
        if (date == null) { return null; }
        return Instant.ofEpochMilli(date.getTime()).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();
    }

    public QcWorkflowWindow timeWindow(QcWorkflowTask workflow)
    {
        try
        {
            if (workflow == null || workflow.getGraceDays() == null || workflow.getLateEnabled() == null)
            { throw new IllegalArgumentException("任务窗口配置不完整"); }
            return QcWorkflowWindow.of(businessDate(workflow.getOpeningDate()),
                    businessDate(workflow.getNormalDueDate()), workflow.getLateEnabled(), workflow.getGraceDays());
        }
        catch (IllegalArgumentException e) { throw new ServiceException(e.getMessage()); }
    }

    /** Internal registration for new jobs/configuration services; no public controller endpoint. */
    @Transactional
    public void register(QcWorkflowTask workflow)
    { registerInternal(workflow, false); }

    /** Trusted adapter registration. The persisted task/item and official rule must match its channel. */
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void registerChannel(QcWorkflowTask workflow)
    {
        if(workflow==null || !java.util.Set.of("MAIL","EVENT").contains(java.util.Objects.toString(workflow.getSourceKind(),"")))
            throw new ServiceException("专用通道类型无效");
        var task=taskMapper.selectTaskById(workflow.getTaskId());var item=task==null?null:itemMapper.selectItemById(task.getItemId());
        String code="MAIL".equals(workflow.getSourceKind())?"BF":"SJXH";
        if(item==null || !code.equals(item.getCode()) || !(Objects.equals(task.getFormId(),"F_V3_2026_"+code)
                || code.equals("SJXH") && Objects.equals(task.getFormId(),"F_V3_2026_SJXH2")))
            throw new ServiceException("专用通道必须绑定对应正式事项和表单");
        registerInternal(workflow,false,false,true);
    }

    /** Only a persisted, source-linked corrective obligation may extend a sealed dynamic plan. */
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void registerDynamic(QcWorkflowTask workflow)
    { registerInternal(workflow, false, true); }

    /** A real first submission may append only its registered monthly EVENT task. */
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void registerMonthlyEvent(QcWorkflowTask workflow)
    {
        if(workflow==null || !JSON.parseObject(catalog.rule("SJXH","MONTHLY_LINK")).equals(JSON.parseObject(workflow.getInitialRuleJson())))
            throw new ServiceException("主动销毁月任务须使用已确认的正式规则");
        registerInternal(workflow,false,false,true,true);
    }

    /** Creates the continuous collection and its final check atomically; no implicit annual rules. */
    @Transactional
    public void registerAnnual(QcWorkflowTask workflow, int requiredCount, java.math.BigDecimal missingPer,
                               String recordRuleJson, String eventDateField)
    {
        if (workflow == null) { throw new ServiceException("年度任务配置不能为空"); }
        workflow.setScoringMode("ANNUAL_COUNT");
        workflow.setAssessmentPhase("FINAL");
        workflow.setCollectionTaskId(workflow.getTaskId());
        registerInternal(workflow, true);
        annualMaterials.registerCollection(workflow, requiredCount, missingPer, recordRuleJson, eventDateField);
    }

    private void registerInternal(QcWorkflowTask workflow, boolean annualFinal)
    { registerInternal(workflow, annualFinal, false); }

    private void registerInternal(QcWorkflowTask workflow, boolean annualFinal, boolean dynamic)
    { registerInternal(workflow,annualFinal,dynamic,false); }

    private void registerInternal(QcWorkflowTask workflow, boolean annualFinal, boolean dynamic, boolean channel)
    { registerInternal(workflow,annualFinal,dynamic,channel,false); }

    private void registerInternal(QcWorkflowTask workflow, boolean annualFinal, boolean dynamic, boolean channel, boolean eventDynamic)
    {
        if (workflow == null || workflow.getTaskId() == null || workflow.getTaskId() <= 0)
        { throw new ServiceException("请选择有效任务"); }
        if (workflow.getPolicyVersion() == null) { workflow.setPolicyVersion("V2"); }
        if (!"V2".equals(workflow.getPolicyVersion())) { throw new ServiceException("当前初判政策版本无效"); }
        if (workflow.getAssessmentYear() == null || workflow.getAssessmentYear() < 2000 || workflow.getAssessmentYear() > 9999)
        { throw new ServiceException("考核年度无效"); }
        if (eventDynamic) { yearService.lockForEventRegistration(workflow.getAssessmentYear()); }
        else if (dynamic) { yearService.lockForDynamicRegistration(workflow.getAssessmentYear(), workflow.getSourceId()); }
        else { yearService.lockForRegistration(workflow.getAssessmentYear()); }
        boolean annual = "ANNUAL_COUNT".equals(workflow.getScoringMode());
        if ((!annual && (!"BATCH".equals(workflow.getScoringMode()) || !"BATCH".equals(workflow.getAssessmentPhase())
                || workflow.getCollectionTaskId() != null))
                || (annual && (!java.util.Set.of("STAGE","FINAL").contains(workflow.getAssessmentPhase())
                || workflow.getCollectionTaskId() == null || ("FINAL".equals(workflow.getAssessmentPhase()) && !annualFinal))))
        { throw new ServiceException("计分模式或阶段配置不一致；年度收口请使用完整年度配置入口"); }
        QcWorkflowWindow dates = timeWindow(workflow);
        // Cohort first: registration and whole-pool sealing share this lock ordering.
        samplingService.lockForRegistration(workflow.getPolicyVersion(), Date.from(dates.getFinalEndExclusive()));
        QcTask anchor = null;
        if (annual && !annualFinal) { anchor = taskMapper.selectTaskForUpdate(workflow.getCollectionTaskId()); }
        QcTask task = taskMapper.selectTaskForUpdate(workflow.getTaskId());
        if (task == null) { throw new ServiceException("任务不存在"); }
        if (lockedWindow(task.getTaskId()) != null) { throw new ServiceException("任务已配置新流程，不能重复注册或静默修改"); }
        if (submissionMapper.selectLatestForUpdate(task.getTaskId()) != null)
        { throw new ServiceException("已有材料的旧任务不能直接切换流程，请先核对迁移范围"); }
        if (!"待填报".equals(task.getStatus())) { throw new ServiceException("仅新建待填报任务可配置新流程"); }
        // Other channels require their own input adapters; registering FORM must not fake their completion.
        if (workflow.getSourceKind() == null) { workflow.setSourceKind("FORM"); }
        if ((!dynamic && !channel && !"FORM".equals(workflow.getSourceKind()))
                || (dynamic && (!"ZGZL".equals(workflow.getSourceKind()) || annual)) || task.getFormId() == null)
        { throw new ServiceException("本批新流程仅支持普通表单任务"); }
        if (!dynamic && !eventDynamic && workflow.getSourceId() != null) { throw new ServiceException("普通表单任务不能指定特殊通道来源"); }
        if(eventDynamic && (!"EVENT".equals(workflow.getSourceKind()) || !Objects.equals(workflow.getTaskId(),workflow.getSourceId())
                || annual || !"F_V3_2026_SJXH2".equals(task.getFormId())))throw new ServiceException("月度销毁任务须有真实事件登记来源");
        if (!Objects.equals(businessDate(task.getDueDate()), businessDate(workflow.getNormalDueDate())))
        { throw new ServiceException("任务显示截止与窗口正常截止不一致"); }
        int year;
        try { year = Integer.parseInt(task.getPeriodKey().substring(0, 4)); }
        catch (RuntimeException e) { throw new ServiceException("任务考核年度无效"); }
        if (!Objects.equals(workflow.getAssessmentYear(), year)) { throw new ServiceException("任务考核年度不一致"); }
        if (annual && !annualFinal)
        {
            QcWorkflowTask finalWindow = workflowMapper.selectWorkflowForUpdate(workflow.getCollectionTaskId());
            if (anchor == null || finalWindow == null || !"ANNUAL_COUNT".equals(finalWindow.getScoringMode())
                    || !"FINAL".equals(finalWindow.getAssessmentPhase())
                    || !Objects.equals(task.getOrgId(),anchor.getOrgId()) || !Objects.equals(task.getItemId(),anchor.getItemId())
                    || !Objects.equals(workflow.getAssessmentYear(),finalWindow.getAssessmentYear())
                    || !Objects.equals(task.getFormId(),anchor.getFormId())
                    || !Date.from(dates.getFinalEndExclusive()).before(finalWindow.getFinalEndAt()))
            { throw new ServiceException("阶段任务须关联同机构同事项同年度收口，且阶段截止早于收口"); }
            if (!workflowMapper.selectFrozenAnnualChecksAtOrAfterForUpdate(workflow.getCollectionTaskId(),
                    Date.from(dates.getFinalEndExclusive())).isEmpty())
            { throw new ServiceException("同年度已有本阶段或更晚阶段冻结，不能事后补登记更早阶段"); }
        }
        if (workflow.getWorkflowVersion() != null && workflow.getWorkflowVersion() != 2)
        { throw new ServiceException("流程版本无效"); }
        QcInitialScoring.evaluate(workflow.getInitialRuleJson(), workflow.getFullScoreSnapshot(), null, false);
        QcItem item = itemMapper.selectItemById(task.getItemId());
        if (item == null || !"0".equals(item.getStatus())
                || item.getScore().compareTo(workflow.getFullScoreSnapshot()) != 0)
        { throw new ServiceException("初判满分与有效事项定义不一致"); }
        if (dynamic && !"ZGZL".equals(item.getCode())) { throw new ServiceException("动态整改任务须属于ZGZL事项"); }
        if(eventDynamic && !"SJXH".equals(item.getCode()))throw new ServiceException("月度事件任务仅用于SJXH");
        QcFormDef form = formMapper.selectFormById(task.getFormId());
        if (form == null || !"0".equals(form.getStatus())) { throw new ServiceException("任务表单不存在或已停用"); }
        var schema = JSON.parseObject(com.ca.report.it.util.QcFormUtils.filterForItem(form.getFormJson(), item.getNo()));
        var fields = new java.util.HashMap<String, String>();
        for (Object raw : schema.getJSONArray("fields"))
        {
            var field = (com.alibaba.fastjson2.JSONObject) raw;
            fields.put(field.getString("key"), field.getString("type"));
        }
        for (Object raw : JSON.parseObject(workflow.getInitialRuleJson()).getJSONArray("checks"))
        {
            var check = (com.alibaba.fastjson2.JSONObject) raw;
            if("natural_months_lt".equals(check.getString("op")) && workflowMapper.countLaterFrozenForIntervalRegistration(task.getTaskId(),workflow.getAssessmentYear(),Date.from(dates.getFinalEndExclusive()))>0)
            { throw new ServiceException("已有本批或后续间隔任务冻结，不能事后补登记更早批次"); }
            if(java.util.Set.of("all_attachments_missing","any_attachments_missing").contains(check.getString("op")))
            {
                for(Object key:check.getJSONArray("fields"))if(!java.util.Set.of("file","photo").contains(fields.get(String.valueOf(key))))
                    throw new ServiceException("附件缺漏规则必须关联有效附件字段");
                continue;
            }
            if ("rate".equals(check.getString("op")))
            {
                if (!"number".equals(fields.get(check.getString("num")))
                        || !"number".equals(fields.get(check.getString("den"))))
                { throw new ServiceException("覆盖率初判须关联两个有效的数量字段"); }
                continue;
            }
            String type = fields.get(check.getString("field"));
            boolean matches = switch (check.getString("op"))
            {
                case "bool_false" -> "boolean".equals(type);
                case "count_lt", "count_gt" -> "number".equals(type);
                case "row_count_lt" -> "table".equals(type);
                case "attachment_count_lt" -> "file".equals(type) || "photo".equals(type);
                case "natural_months_lt" -> "date".equals(type) && "_qc_previous_date".equals(check.getString("previousField"));
                default -> false;
            };
            if (!matches) { throw new ServiceException("初判规则字段不存在或与表单类型不一致"); }
        }
        workflow.setWorkflowVersion(2);
        workflow.setFinalEndAt(Date.from(dates.getFinalEndExclusive()));
        workflow.setCreatedAt(Date.from(clock.instant()));
        if (workflowMapper.insertWorkflow(workflow) != 1) { throw new ServiceException("新流程配置保存失败"); }
        samplingService.registerMember(task, workflow);
        if (dynamic) { yearService.registerDynamicTask(workflow.getAssessmentYear(), task.getTaskId(), workflow.getSourceId()); }
        if(eventDynamic){yearService.appendEventTask(workflow.getAssessmentYear(),task.getTaskId());}
    }

    public void checkSubmit(QcTask task, QcSubmission latest)
    {
        QcWorkflowTask workflow = lockedWindow(task.getTaskId());
        if (workflow == null) { throw new ServiceException("任务尚未配置新流程"); }
        if(java.util.Set.of("MAIL","EVENT").contains(workflow.getSourceKind()))
            throw new ServiceException("此事项由专用邮件或实时事件入口受理，不能重复手工提交");
        if ("ANNUAL_COUNT".equals(workflow.getScoringMode()))
        { throw new ServiceException("年度累计材料请从年度记录入口逐条登记，不能覆盖整项材料"); }
        checkWritable(task, workflow);
        if (latest != null && !java.util.Set.of("已提交", "已撤回").contains(latest.getStatus()))
        { throw new ServiceException("材料状态与新流程不一致，请联系维护人员"); }
    }

    public void checkWithdraw(QcTask task, QcSubmission latest)
    {
        QcWorkflowTask workflow = lockedWindow(task.getTaskId());
        if (workflow == null) { throw new ServiceException("任务尚未配置新流程"); }
        if(java.util.Set.of("MAIL","EVENT").contains(workflow.getSourceKind()))
            throw new ServiceException("专用通道材料不能从普通填报入口撤回");
        if ("ANNUAL_COUNT".equals(workflow.getScoringMode()))
        { throw new ServiceException("年度累计材料请逐条操作，不能整项撤回已归档记录"); }
        checkWritable(task, workflow);
        if (latest == null || !"已提交".equals(latest.getStatus())) { throw new ServiceException("没有可撤回的当前材料"); }
    }

    /** Internal ordinary-material acceptance time. The caller holds the task lock and has checked
     * its actor/latest-version authority. Persist the same business second checked against the
     * window, instead of the database machine's clock (which may differ during isolated QA). */
    public Date acceptedMaterialTime(QcTask task)
    {
        if (task == null) { throw new ServiceException("任务不存在"); }
        QcWorkflowTask workflow = lockedWindow(task.getTaskId());
        if (workflow == null || "ANNUAL_COUNT".equals(workflow.getScoringMode()))
        { throw new ServiceException("本受理时间入口仅用于新流程普通材料"); }
        Instant accepted = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        checkWritable(task, workflow, accepted);
        return Date.from(accepted);
    }

    private void checkWritable(QcTask task, QcWorkflowTask workflow)
    { checkWritable(task, workflow, clock.instant()); }

    private void checkWritable(QcTask task, QcWorkflowTask workflow, Instant accepted)
    {
        if (yearService.isDynamicTaskCancelled(task.getTaskId()))
        { throw new ServiceException("来源误判已更正，该整改任务已撤销，历史材料保留"); }
        QcWorkflowWindow.State state = timeWindow(workflow).stateAt(accepted);
        if (state == QcWorkflowWindow.State.NOT_OPEN) { throw new ServiceException("任务尚未开放填报"); }
        if (state == QcWorkflowWindow.State.CLOSED || frozen(task.getTaskId()) != null)
        { throw new ServiceException("已到最终截止，材料已锁定，不能提交或撤回"); }
        if (!java.util.Set.of("待填报", "已提交").contains(task.getStatus()))
        { throw new ServiceException("任务状态不允许修改材料，请刷新页面"); }
    }

    /** Same lock order as submit/withdraw: task, workflow, current material. */
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public QcTaskFreeze freeze(Long taskId)
    {
        QcWorkflowTask hint = window(taskId);
        if (hint != null)
        {
            yearService.lockForMaterialWrite(hint.getAssessmentYear());
            if ("ANNUAL_COUNT".equals(hint.getScoringMode()) && hint.getCollectionTaskId() != null
                    && !taskId.equals(hint.getCollectionTaskId()))
            { taskMapper.selectTaskForUpdate(hint.getCollectionTaskId()); }
        }
        QcTask task = taskMapper.selectTaskForUpdate(taskId);
        if (task == null) { throw new ServiceException("任务不存在"); }
        QcWorkflowTask workflow = lockedWindow(taskId);
        if (workflow == null) { throw new ServiceException("旧流程任务不参加新冻结处理"); }
        if (yearService.isDynamicTaskCancelled(taskId))
        { throw new ServiceException("整改义务已撤销，不再冻结计分"); }
        QcTaskFreeze existing = workflowMapper.selectFreezeForUpdate(taskId);
        if (existing != null) { return existing; }
        Instant now = clock.instant();
        if (timeWindow(workflow).stateAt(now) != QcWorkflowWindow.State.CLOSED)
        { throw new ServiceException("最终提交窗口尚未结束，不能提前冻结"); }
        if ("ANNUAL_COUNT".equals(workflow.getScoringMode()))
        {
            QcTaskFreeze result = annualMaterials.freezeAnnual(task,workflow);
            yearService.beginSource(workflow.getAssessmentYear(), taskId, "FREEZE", result.getFreezeId());
            if(yearService.sourceAutomationEnabled(workflow.getAssessmentYear()))corrective.processSource(workflow.getAssessmentYear(),taskId,"FREEZE",result.getFreezeId());
            return result;
        }
        if("MAIL".equals(workflow.getSourceKind()))bf.beforeFreeze(taskId);
        if("EVENT".equals(workflow.getSourceKind()))sjxh.prepare(taskId);
        QcSubmission latest = submissionMapper.selectLatestForUpdate(taskId);
        boolean present = latest != null && "已提交".equals(latest.getStatus());
        if (latest != null && !present && !"已撤回".equals(latest.getStatus()))
        { throw new ServiceException("材料状态异常，暂停冻结以免误计分"); }
        var values = present ? JSON.parseObject(latest.getValuesJson()) : null;
        var evaluationValues=values==null?null:JSON.parseObject(values.toJSONString());
        if(evaluationValues!=null)applyIntervalContext(taskId,workflow,evaluationValues);
        var initial = "EVENT".equals(workflow.getSourceKind()) ? sjxh.initial(taskId)
            : "F_V3_2026_RB2".equals(task.getFormId()) ? rb.evaluate(taskId,workflow,evaluationValues,present)
            : QcInitialScoring.evaluate(workflow.getInitialRuleJson(), workflow.getFullScoreSnapshot(), evaluationValues, present);
        QcTaskFreeze result = new QcTaskFreeze();
        result.setTaskId(taskId);
        result.setFrozenSubId(present ? latest.getSubId() : null);
        result.setFrozenAt(Date.from(now));
        boolean noEvents=!present && "EVENT".equals(workflow.getSourceKind());
        result.setFreezeReason(noEvents?"NO_EVENTS":present ? "SUBMITTED" : latest == null ? "MISSING" : "WITHDRAWN");
        result.setFormSnapshotJson(present ? latest.getFormSnapshotJson() : null);
        result.setRuleSnapshotJson(workflow.getInitialRuleJson());
        result.setValuesSnapshotJson(present ? latest.getValuesJson() : null);
        result.setInitialDeduct(initial.deductAmount());
        result.setInitialDetailJson(initial.detailJson());
        result.setProcessedAt(Date.from(now));
        if (workflowMapper.insertFreeze(result) != 1) { throw new ServiceException("冻结初判保存失败"); }
        if (present)
        {
            latest.setStatus("已冻结");
            submissionMapper.updateSubmissionStatus(latest);
        }
        task.setStatus(noEvents?"已冻结无事件":present ? "已冻结" : "已冻结缺报");
        taskMapper.updateTaskStatus(task);
        if (!"ZGZL".equals(workflow.getSourceKind()))
        {
            yearService.beginSource(workflow.getAssessmentYear(), taskId, "FREEZE", result.getFreezeId());
            if(yearService.sourceAutomationEnabled(workflow.getAssessmentYear()))corrective.processSource(workflow.getAssessmentYear(),taskId,"FREEZE",result.getFreezeId());
        }
        return result;
    }

    /** Frozen trusted history is the only source of interval context; unqualified short intervals do not reset it. */
    private void applyIntervalContext(Long taskId,QcWorkflowTask config,com.alibaba.fastjson2.JSONObject values)
    {
        for(Object raw:JSON.parseObject(config.getInitialRuleJson()).getJSONArray("checks"))
        {
            var check=(com.alibaba.fastjson2.JSONObject)raw;if(!"natural_months_lt".equals(check.getString("op")))continue;
            if(workflowMapper.countPriorUnfrozenForInterval(taskId)>0)throw new ServiceException("此前间隔批次尚未冻结，不能遗漏前次实际执行日期，请先完成前批冻结");
            String field=check.getString("field");java.time.LocalDate previous=null;
            for(var prior:workflowMapper.selectPriorFrozenForInterval(taskId))
            {
                var data=JSON.parseObject(String.valueOf(prior.get("valuesJson")));if(data==null || data.getString(field)==null)continue;
                var date=java.time.LocalDate.parse(data.getString(field));
                if(previous==null || !date.isBefore(previous.plusMonths(check.getIntValue("months"))))previous=date;
            }
            if(previous!=null)values.put(check.getString("previousField"),previous.toString());
        }
    }

    /** Per-task transactions allow a failed batch to retry without duplicating prior freezes. */
    public int runReady(int limit)
    {
        if (limit < 1 || limit > 1000) { throw new ServiceException("冻结批量大小须为1至1000"); }
        var ids = workflowMapper.selectReadyTaskIds(Date.from(clock.instant()), limit);
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        int processed = 0;
        for (Long id : ids)
        {
            if (yearService.isDynamicTaskCancelled(id)) { continue; }
            try { transaction.execute(status -> freeze(id)); processed++; }
            catch (RuntimeException e)
            { LOG.error("V2 freeze failed for task {}; other tasks will continue", id, e); }
        }
        return processed;
    }
}
