package com.ca.report.it.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import com.ca.report.it.domain.QcSampleBatch;
import com.ca.report.it.domain.QcSampleMember;
import com.ca.report.it.domain.QcSampleReviewTask;
import com.ca.report.it.domain.QcWorkflowTask;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.mapper.QcWorkflowMapper;
import com.ca.report.it.mapper.QcSamplingMapper;
import com.ca.report.it.util.QcSamplingPolicy;
import com.ruoyi.common.exception.ServiceException;

/** Persistent whole-group sampling. No public endpoint and no reviewer self-claim operation. */
@Service
public class QcSamplingService
{
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(QcSamplingService.class);
    private static final String ALGORITHM = "SORTED_JAVA_SHUFFLE_60_CEIL_V1";
    @Autowired private QcSamplingMapper samplingMapper;
    @Autowired private QcWorkflowMapper workflowMapper;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired(required = false) private Clock clock = Clock.systemUTC();
    private final SecureRandom random = new SecureRandom();

    /** Caller locks this batch BEFORE task/workflow locks; held until its registration commits. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForRegistration(String policyVersion, Date finalEndAt)
    {
        QcSampleBatch batch = lockBatch(policyVersion, finalEndAt);
        if (!"OPEN".equals(batch.getStatus()))
        { throw new ServiceException("该最终截止批次已抽样封存，不能追加任务；请核对任务排程"); }
    }

    /** Persist institution/item/year identity while register() still holds batch then task locks. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registerMember(QcTask task, QcWorkflowTask workflow)
    {
        QcSampleBatch batch = lockBatch(workflow.getPolicyVersion(), workflow.getFinalEndAt());
        if (!"OPEN".equals(batch.getStatus())) { throw new ServiceException("该抽样批次已封存，不能追加任务"); }
        QcSampleMember member = new QcSampleMember();
        member.setBatchId(batch.getBatchId());
        member.setTaskId(task.getTaskId());
        member.setOrgId(task.getOrgId());
        member.setItemId(task.getItemId());
        member.setAssessmentYear(workflow.getAssessmentYear());
        // Freeze/eligible/selected remain NULL until the whole cutoff cohort is ready.
        if (samplingMapper.insertMember(member) != 1) { throw new ServiceException("抽样应报清单保存失败"); }
    }

    private QcSampleBatch lockBatch(String policyVersion, Date finalEndAt)
    {
        if (!"V2".equals(policyVersion) || finalEndAt == null)
        { throw new ServiceException("抽样政策或最终截止配置无效"); }
        QcSampleBatch proposed = new QcSampleBatch();
        proposed.setPolicyVersion(policyVersion);
        proposed.setFinalEndAt(finalEndAt);
        proposed.setCreatedAt(Date.from(clock.instant()));
        samplingMapper.insertOpenBatch(proposed);
        QcSampleBatch batch = samplingMapper.selectBatchByKeyForUpdate(policyVersion, finalEndAt);
        if (batch == null) { throw new ServiceException("无法锁定抽样批次"); }
        return batch;
    }

    /** Entire registered cohort must have immutable initial results before a single draw is sealed. */
    @Transactional
    public QcSampleBatch sampleCohort(String policyVersion, Date finalEndAt)
    {
        if (finalEndAt == null || finalEndAt.getTime() > clock.millis())
        { throw new ServiceException("最终提交窗口尚未结束，不能提前抽样"); }
        // Reviewer/user locks precede cohort locks. Annual work holds year before cohort,
        // while a reviewer holds user before year; taking user after cohort would close a cycle.
        List<Long> reviewers = samplingMapper.selectActiveReviewerIdsForUpdate();
        QcSampleBatch batch = lockBatch(policyVersion, finalEndAt);
        if ("SEALED".equals(batch.getStatus())) { return batch; }
        if (!"OPEN".equals(batch.getStatus())) { throw new ServiceException("抽样批次状态异常"); }
        if (samplingMapper.countUnsealedPriorAnnualCohorts(policyVersion, finalEndAt) > 0)
        { throw new ServiceException("此前年度阶段尚未完成抽样，请先补齐前次抽样；无需等待前次复核完成"); }
        // Workflow-only current read checks every registered task without ever locking a task row.
        // No task lock is requested below, so a concurrent freeze(task -> workflow -> freeze) cannot cycle.
        List<Map<String,Object>> registered = samplingMapper.selectCohortForUpdate(policyVersion, finalEndAt);
        if (registered.isEmpty()) { throw new ServiceException("该最终截止批次尚无已注册任务，不能建立空抽样批次"); }
        List<QcSampleMember> members = samplingMapper.selectMembersForUpdate(batch.getBatchId());
        Map<Long,QcSampleMember> rosterByTask = new HashMap<>();
        for (QcSampleMember member : members)
        {
            if (member.getTaskId() == null || member.getOrgId() == null || member.getItemId() == null
                    || member.getAssessmentYear() == null || member.getFreezeId() != null
                    || member.getEligible() != null || member.getSelected() != null)
            { throw new ServiceException("未封存抽样清单已存在结果，暂停抽样以便核对"); }
            rosterByTask.put(member.getTaskId(), member);
        }
        if (rosterByTask.size() != registered.size())
        { throw new ServiceException("抽样清单与已注册任务不一致，请联系运维核对应报任务"); }
        List<Long> eligible = new ArrayList<>();
        StringBuilder roster = new StringBuilder();
        for (var row : registered)
        {
            Long taskId = number(row, "taskId");
            QcSampleMember member = rosterByTask.get(taskId);
            if (member == null || !number(row, "assessmentYear").equals(member.getAssessmentYear().longValue()))
            { throw new ServiceException("抽样清单与已注册任务不一致，请联系运维核对"); }
            // Only the freeze row is locked here; latest submissions can never substitute for it.
            var freeze = workflowMapper.selectFreezeForUpdate(taskId);
            if ("ZGZL".equals(row.get("sourceKind")) && row.get("sourceId") instanceof Number source
                    && samplingMapper.selectCancelledObligationForUpdate(source.longValue()) != null)
            {
                // Preserve the original roster/audit identity while excluding a cancelled obligation.
                // An unfrozen cancelled task must never hold back other valid tasks sharing its cutoff.
                member.setFreezeId(freeze == null ? null : freeze.getFreezeId());
                member.setEligible(false);
                roster.append(taskId).append(":CANCELLED:").append(member.getOrgId()).append(':')
                        .append(member.getItemId()).append(':').append(member.getAssessmentYear()).append('\n');
                continue;
            }
            if (freeze == null)
            { throw new ServiceException("该批次仍有任务未完成冻结初判，暂不抽样，完成后重试"); }
            Long frozenSubId = freeze.getFrozenSubId();
            member.setFreezeId(freeze.getFreezeId());
            member.setEligible(frozenSubId != null);
            if (frozenSubId != null) { eligible.add(taskId); }
            roster.append(taskId).append(':').append(freeze.getFreezeId()).append(':')
                    .append(frozenSubId == null ? 0L : frozenSubId).append(':')
                    .append(member.getOrgId()).append(':').append(member.getItemId()).append(':')
                    .append(member.getAssessmentYear()).append('\n');
        }
        long seed = random.nextLong();
        Set<Long> selected = new HashSet<>(QcSamplingPolicy.selectTaskIds(eligible, seed));
        Date now = Date.from(clock.instant());
        batch.setRegisteredSize(registered.size());
        batch.setPopulationSize(eligible.size());
        batch.setSampleSize(selected.size());
        batch.setSeed(seed);
        batch.setAlgorithm(ALGORITHM);
        batch.setPopulationHash(sha256(roster.toString()));
        batch.setSealedAt(now);

        // Same ordered user locks as retry assignment; pending load is read after obtaining them.
        Map<Long,Integer> loads = pendingLoads(reviewers);
        for (QcSampleMember member : members)
        {
            member.setSelected(selected.contains(member.getTaskId()));
            if (samplingMapper.completeMember(member) != 1) { throw new ServiceException("抽样总体结果保存失败"); }
            if (!member.getSelected()) { continue; }
            QcSampleReviewTask review = new QcSampleReviewTask();
            review.setBatchId(batch.getBatchId());
            review.setFreezeId(member.getFreezeId());
            review.setCreatedAt(now);
            review.setRowRevision(0L);
            Long reviewer = leastLoaded(reviewers, loads);
            review.setReviewerId(reviewer);
            review.setStatus(reviewer == null ? "PENDING_ASSIGNMENT" : "PENDING");
            review.setAssignedAt(reviewer == null ? null : now);
            if (samplingMapper.insertReviewTask(review) != 1) { throw new ServiceException("系统复核任务生成失败"); }
            if (reviewer != null) { loads.merge(reviewer, 1, Integer::sum); }
        }
        if (samplingMapper.sealBatch(batch) != 1) { throw new ServiceException("抽样批次封存失败"); }
        batch.setStatus("SEALED");
        return batch;
    }

    /** Retry tasks that have never been assigned; never silently steals already-assigned work. */
    @Transactional
    public int assignPending()
    {
        List<Long> reviewers = samplingMapper.selectActiveReviewerIdsForUpdate();
        if (reviewers.isEmpty()) { return 0; }
        Map<Long,Integer> loads = pendingLoads(reviewers);
        List<QcSampleReviewTask> tasks = samplingMapper.selectUnassignedForUpdate();
        int assigned = 0;
        Date now = Date.from(clock.instant());
        for (QcSampleReviewTask task : tasks)
        {
            Long reviewer = leastLoaded(reviewers, loads);
            if (samplingMapper.assignReviewTask(task.getReviewTaskId(), reviewer, now) != 1)
            { throw new ServiceException("复核任务分派状态已变化，请重试"); }
            loads.merge(reviewer, 1, Integer::sum);
            assigned++;
        }
        return assigned;
    }

    private Map<Long,Integer> pendingLoads(List<Long> reviewers)
    {
        Map<Long,Integer> loads = new HashMap<>();
        for (Long id : reviewers) { loads.put(id, 0); }
        if (!reviewers.isEmpty())
        {
            for (Long id : samplingMapper.selectPendingReviewerIdsForUpdate(reviewers))
            { loads.merge(id, 1, Integer::sum); }
        }
        return loads;
    }

    private Long leastLoaded(List<Long> reviewers, Map<Long,Integer> loads)
    {
        return reviewers.stream().min(Comparator.comparingInt((Long id) -> loads.get(id))
                .thenComparingLong(Long::longValue)).orElse(null);
    }

    /** Freeze orchestration calls this after processing due tasks. One failing cohort does not block others. */
    public int runReady(int limit)
    {
        if (limit < 1 || limit > 1000) { throw new ServiceException("抽样批量大小须为1至1000"); }
        var candidates = samplingMapper.selectReadyBatches(Date.from(clock.instant()), limit);
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        int processed = 0;
        for (QcSampleBatch candidate : candidates)
        {
            try
            {
                transaction.execute(status -> sampleCohort(candidate.getPolicyVersion(), candidate.getFinalEndAt()));
                processed++;
            }
            catch (RuntimeException e)
            { LOG.error("V2 sampling failed for cutoff {}; other cohorts will continue", candidate.getFinalEndAt(), e); }
        }
        return processed;
    }

    private static Long number(Map<String,Object> row, String field)
    {
        Object raw = row.get(field);
        if (!(raw instanceof Number)) { throw new ServiceException("抽样任务资料不完整，请联系运维核对"); }
        return ((Number) raw).longValue();
    }

    private static String sha256(String value)
    {
        try
        { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
