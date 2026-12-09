package com.ca.report.it.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.domain.QcItem;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.domain.QcWorkflowTask;
import com.ca.report.it.mapper.QcAssignmentMapper;
import com.ca.report.it.mapper.QcAnnualPackageMapper;
import com.ca.report.it.mapper.QcItemMapper;
import com.ca.report.it.mapper.QcOrgMapper;
import com.ca.report.it.mapper.QcPackageMapper;
import com.ca.report.it.mapper.QcScheduleMapper;
import com.ca.report.it.mapper.QcTaskMapper;
import com.ca.report.it.util.QcSchedulePlan;
import com.ca.report.it.util.QcWorkflowWindow;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;

/** Explicit all-institution schedule activation. Existing tasks and incomplete special channels stay intact. */
@Service
public class QcScheduleService
{
    @Autowired private QcScheduleMapper mapper;
    @Autowired private QcOrgMapper orgs;
    @Autowired private QcItemMapper items;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcAssignmentMapper assignments;
    @Autowired private QcPackageMapper packageMapper;
    @Autowired private QcAnnualPackageMapper annualPackageMapper;
    @Autowired private QcRuleCatalogService catalog;
    @Autowired private QcWorkflowService workflows;
    @Autowired private QcPackageService packages;
    @Autowired private QcAnnualPackageService annualPackages;
    @Autowired private QcYearService years;
    @Autowired private QcScopeService scope;
    @Autowired @org.springframework.context.annotation.Lazy private QcChannelPlanService channels;
    @Autowired @org.springframework.context.annotation.Lazy private QcCorrectiveService corrective;
    @Autowired(required = false) private Clock clock = Clock.systemUTC();
    private final QcSchedulePlan plan = new QcSchedulePlan();

    public Map<String, Object> preview()
    {
        checkOps();
        Context context = context();
        Map<String, Object> installed = mapper.selectPlan(plan.assessmentYear());
        List<Map<String, Object>> registrations = mapper.selectRegistrations(plan.assessmentYear());
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("assessmentYear", plan.assessmentYear()); view.put("revision", plan.revision());
        view.put("configHash", context.configHash()); view.put("orgScopeHash", context.orgScopeHash());
        view.put("orgCount", context.orgs().size()); view.put("orgs", context.orgs());
        view.put("ordinaryItemCount", 33); view.put("batchCountPerOrg", plan.batches().size());
        int total = Math.multiplyExact(context.orgs().size(), plan.batches().size());
        view.put("expectedTaskCount", total); view.put("registeredTaskCount", registrations.size());
        view.put("tasksToCreate", Math.max(0, total - registrations.size()));
        view.put("blockers", plan.blockers()); view.put("blockedItemCount", plan.blockers().size());
        view.put("completeAnnualManifest", false); view.put("annualSealBlocked", plan.hasAnnualSealBlockers());
        view.put("packages", plan.packages()); view.put("batches", plan.batches());
        view.put("manualProfiles", plan.manualProfiles());
        view.put("businessDate", today().toString());
        view.put("latestMaterialDueInclusive", plan.latestMaterialDueInclusive().toString());
        view.put("reviewCompleteBefore", plan.reviewCompleteBefore().toString());
        view.put("activated", installed != null && "ACTIVE".equals(installed.get("status")));
        boolean matches = installed == null || matches(installed, context);
        view.put("matchesInstalledConfiguration", matches);
        view.put("canActivate", plan.readyForActivation() && !context.orgs().isEmpty() && matches);
        view.put("idempotency", installed == null ? "未启用；仅新增带N05标记的正式任务，历史任务不转换"
            : matches ? "重复执行只核对既有登记，不重复生成任务或提醒" : "已启用排程与机构或配置不一致，须核对后另行变更，不能覆盖");
        view.put("activationNotice", "排程按2026真实日期保存；当前日期已过窗口时不会重开历史窗口。人工测验使用隔离验收时间配置，不修改电脑时间。");
        view.put("fullYearNotice", "本页只登记33个普通事项；RB、BF、SJXH及ZGZL由完整年度通道接入，年度封分仍须完整清单和全部处理结果齐备。");
        return view;
    }

    /** One transaction creates new tasks, window snapshots, memberships and reminder dates, or rolls all of them back. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> persist()
    { return persistInternal(null, null, false); }

    /** UI must authorize the exact configuration and institution set shown in its preceding preview. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> persist(String expectedConfigHash, String expectedOrgScopeHash)
    { return persistInternal(expectedConfigHash, expectedOrgScopeHash, true); }

    private Map<String, Object> persistInternal(String expectedConfigHash, String expectedOrgScopeHash, boolean requirePreview)
    {
        checkOps();
        Context context = context();
        if (requirePreview && (!context.configHash().equals(expectedConfigHash) || !context.orgScopeHash().equals(expectedOrgScopeHash)))
        { throw invalid("预览后机构范围或排程配置已变化，请刷新预览后再启用"); }
        if (!plan.readyForActivation() || context.orgs().isEmpty()) { throw invalid("没有可启用的机构或排程"); }
        Map<String, Object> activation = new LinkedHashMap<>();
        activation.put("assessmentYear", plan.assessmentYear()); activation.put("revision", plan.revision());
        activation.put("configHash", context.configHash()); activation.put("orgScopeHash", context.orgScopeHash());
        activation.put("orgScopeJson", orgScopeJson(context.orgs()));
        activation.put("expectedTaskCount", context.orgs().size() * plan.batches().size());
        activation.put("blockersJson", JSON.toJSONString(plan.blockers()));
        activation.put("createdBy", ShiroUtils.getUserId()); activation.put("createdAt", now());
        mapper.ensurePlan(activation);
        Map<String, Object> installed = mapper.lockPlan(plan.assessmentYear());
        if (installed == null || !matches(installed, context)) { throw invalid("当前机构范围或规则与已登记排程不同，不能覆盖，请先核对变更范围"); }
        List<Map<String, Object>> existing = mapper.selectRegistrations(plan.assessmentYear());
        if ("ACTIVE".equals(installed.get("status")))
        {
            validateExisting(context, existing);
            Map<String, Object> result = preview(); result.put("createdTaskCount", 0); result.put("idempotent", true);
            return result;
        }
        if (!"PREPARING".equals(installed.get("status")) || !existing.isEmpty())
        { throw invalid("排程存在未完成或来源不明的登记，不能部分续建"); }
        years.lockForRegistration(plan.assessmentYear());
        catalog.installForms();
        Map<String, QcItem> activeItems = activeItems();
        // Final anchors must exist before stages. Independent batches keep chronological opening order.
        List<QcSchedulePlan.Batch> ordered = new ArrayList<>(plan.batches());
        ordered.sort(Comparator.comparingInt((QcSchedulePlan.Batch row) -> "FINAL".equals(row.phase()) ? 0 : "STAGE".equals(row.phase()) ? 2 : 1)
            .thenComparing(QcSchedulePlan.Batch::openDate).thenComparing(QcSchedulePlan.Batch::key));
        int created = 0;
        for (QcOrg org : context.orgs())
        {
            Map<String, Long> taskIds = new LinkedHashMap<>();
            Map<String, Long> collections = new HashMap<>();
            Set<Long> allowedAssignees = org.getDeptId() == null ? Set.of() : assignments.selectUsersByDept(org.getDeptId()).stream()
                .map(row -> number(row.get("user_id"))).collect(java.util.stream.Collectors.toSet());
            for (QcSchedulePlan.Batch batch : ordered)
            {
                QcItem item = activeItems.get(batch.code());
                QcTask task = new QcTask();
                task.setOrgId(org.getOrgId()); task.setItemId(item.getItemId());
                task.setFormId(catalog.item(batch.code()).getString("formId"));
                task.setPeriodKey(taskPeriod(batch)); task.setBatch(batchLabel(batch));
                task.setDueDate(atStart(batch.normalDue()));
                task.setRemindAt(batch.remindDates().isEmpty() ? null : atStart(batch.remindDates().get(0)));
                task.setStatus("待填报");
                Long assigned = assignments.selectAssigneeId(org.getOrgId(), item.getItemId());
                task.setAssigneeId(assigned != null && allowedAssignees.contains(assigned) ? assigned : null);
                try
                {
                    if (tasks.insertScheduledTask(task) != 1 || task.getTaskId() == null)
                    { throw invalid("正式排程任务保存失败：" + batch.key()); }
                }
                catch (org.springframework.dao.DuplicateKeyException exception)
                { throw invalid("正式排程任务期间已被其他数据占用，不能认领或改造既有任务：" + batch.key()); }
                QcWorkflowTask window = new QcWorkflowTask();
                window.setTaskId(task.getTaskId()); window.setAssessmentYear(plan.assessmentYear());
                window.setOpeningDate(atStart(batch.openDate())); window.setNormalDueDate(atStart(batch.normalDue()));
                window.setLateEnabled(batch.lateEnabled()); window.setGraceDays(batch.graceDays());
                Long collectionTaskId = null;
                if ("STAGE".equals(batch.phase()))
                {
                    collectionTaskId = collections.get(batch.collectionKey());
                    if (collectionTaskId == null) { throw invalid("年度阶段缺少先行登记的收口集合"); }
                    catalog.configureAnnualStage(task.getTaskId(), collectionTaskId, window);
                }
                else
                {
                    catalog.configureTask(task.getTaskId(), batch.variant(), window);
                    if ("FINAL".equals(batch.phase())) { collectionTaskId = task.getTaskId(); collections.put(batch.collectionKey(), collectionTaskId); }
                }
                Map<String, Object> snapshot = snapshot(org, batch, task.getTaskId(), collectionTaskId);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("assessmentYear", plan.assessmentYear()); row.put("orgId", org.getOrgId());
                row.put("batchKey", batch.key()); row.put("taskId", task.getTaskId()); row.put("itemCode", batch.code());
                row.put("variant", batch.variant()); row.put("phase", batch.phase());
                row.put("configHash", batchHash(batch)); row.put("snapshotJson", JSON.toJSONString(snapshot)); row.put("createdAt", now());
                if (mapper.insertRegistration(row) != 1) { throw invalid("排程任务登记失败"); }
                for (LocalDate remind : batch.remindDates())
                {
                    Map<String, Object> message = new HashMap<>();
                    message.put("taskId", task.getTaskId()); message.put("remindDate", atStart(remind));
                    message.put("readyAt", atStart(remind)); message.put("createdAt", now());
                    if (mapper.insertReminder(message) != 1) { throw invalid("排程提醒登记失败"); }
                }
                taskIds.put(batch.key(), task.getTaskId()); created++;
            }
            registerPackages(org, taskIds);
        }
        if (!context.orgScopeHash().equals(context().orgScopeHash()))
        { throw invalid("启用期间机构范围或部门绑定已变化，请重新预览后启用"); }
        if (mapper.activatePlan(plan.assessmentYear(), now()) != 1) { throw invalid("排程启用状态冲突"); }
        Map<String, Object> result = preview(); result.put("createdTaskCount", created); result.put("idempotent", false);
        return result;
    }

    /** Metadata is filtered by current task ownership before it reaches the page. */
    public Map<Long, Map<String, Object>> taskMetadata(List<Long> taskIds)
    {
        scope.checkNonReviewAccess();
        if (taskIds == null || taskIds.isEmpty()) { return Map.of(); }
        if (taskIds.stream().anyMatch(id -> id == null || id <= 0)) { throw invalid("任务元数据查询范围无效"); }
        List<Long> distinctIds = taskIds.stream().distinct().toList();
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();
        for (int start = 0; start < distinctIds.size(); start += 1000)
        {
            Map<String, Object> query = scopedQuery(); query.put("taskIds", distinctIds.subList(start, Math.min(start + 1000, distinctIds.size())));
            for (Map<String, Object> row : mapper.selectTaskMetadata(query))
            { result.put(number(row.get("taskId")), JSON.parseObject(String.valueOf(row.get("snapshotJson")))); }
        }
        return result;
    }

    /** Job-safe idempotent release into the internal outbox only. No DingTalk, mail or other delivery occurs. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int remindReady(int limit)
    {
        if (limit < 1 || limit > 5000) { throw invalid("提醒批量大小须为1至5000"); }
        Date at = now(); int changed = 0;
        for (Map<String, Object> row : mapper.selectReadyReminders(at, limit))
        { changed += mapper.markReminderReady(number(row.get("reminderId")), at); }
        return changed;
    }

    public List<Map<String, Object>> reminders()
    {
        scope.checkNonReviewAccess();
        LocalDate businessDate = today();
        Map<String, Object> query = scopedQuery();
        query.put("year", businessDate.getYear());
        query.put("businessDate", businessDate.toString());
        query.put("businessDayStart", atStart(businessDate));
        List<Map<String, Object>> rawRows = mapper.selectActivePendingTasks(query);
        List<Map<String, Object>> result = new ArrayList<>(rawRows.size());
        for (Map<String, Object> raw : rawRows)
        {
            Map<String, Object> row = new LinkedHashMap<>();
            LocalDate openDay = calendarDate(raw.get("openDate"));
            LocalDate normalDay = calendarDate(raw.get("normalDue"));
            Long endMillis = instantMillis(raw.get("finalEndAt"));
            LocalDate finalDay = endMillis == null ? normalDay
                : java.time.Instant.ofEpochMilli(endMillis).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate().minusDays(1);
            boolean inGrace = normalDay != null && businessDate.isAfter(normalDay);
            String periodKey = Objects.toString(raw.get("periodKey"), "");
            String itemCode = Objects.toString(raw.get("itemCode"), "");
            row.put("taskId", raw.get("taskId"));
            row.put("orgId", raw.get("orgId"));
            row.put("orgCode", raw.get("orgCode"));
            row.put("orgName", raw.get("orgName"));
            row.put("itemCode", itemCode);
            row.put("itemName", raw.get("itemName"));
            row.put("assigneeId", raw.get("assigneeId"));
            row.put("assigneeName", raw.get("assigneeName"));
            row.put("periodKey", periodKey);
            row.put("periodLabel", "ZGZL".equals(itemCode) ? "整改期限提醒" : com.ca.report.it.util.QcPeriodLabels.label(periodKey));
            row.put("remindDate", openDay == null ? "" : openDay.toString());
            row.put("normalDue", normalDay == null ? "" : normalDay.toString());
            row.put("finalDue", finalDay == null ? "" : finalDay.toString());
            row.put("taskStatus", inGrace ? "补交期未交" : "待填报");
            row.put("channel", "站内待办提醒");
            row.put("message", inGrace ? "已进入补交期，请在最终截止日前完成提交。" : "任务已开启，请在正常截止日前完成填报。");
            result.add(row);
        }
        return result;
    }

    public boolean isActivatedYear(int year)
    {
        Map<String, Object> installed = mapper.selectPlan(year);
        return installed != null && "ACTIVE".equals(installed.get("status"));
    }

    private void registerPackages(QcOrg org, Map<String, Long> taskIds)
    {
        for (QcSchedulePlan.PackageDefinition pack : plan.packages())
        {
            if ("ANNUAL_COLLECTION".equals(pack.type()))
            {
                List<Long> anchors = plan.batches().stream().filter(row -> pack.code().equals(row.packageCode()) && "FINAL".equals(row.phase()))
                    .map(row -> taskIds.get(row.key())).sorted().toList();
                annualPackages.registerCollection(org.getOrgId(), plan.assessmentYear(), plan.assessmentYear() + "-P2-YEAR", anchors);
                continue;
            }
            Map<String, List<Long>> groups = new TreeMap<>();
            for (QcSchedulePlan.Batch batch : plan.batches())
            {
                if (pack.code().equals(batch.packageCode()))
                { groups.computeIfAbsent(batch.packageKey(), ignored -> new ArrayList<>()).add(taskIds.get(batch.key())); }
            }
            groups.forEach((key, ids) -> packages.registerBatch(pack.code(), pack.name(), org.getOrgId(), plan.assessmentYear(), key,
                ids.stream().sorted().toList()));
        }
    }

    private Map<String, Object> snapshot(QcOrg org, QcSchedulePlan.Batch batch, Long taskId, Long collectionTaskId)
    {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("assessmentYear", plan.assessmentYear()); data.put("revision", plan.revision());
        data.put("orgId", org.getOrgId()); data.put("taskId", taskId); data.put("batchKey", batch.key());
        data.put("itemCode", batch.code()); data.put("variant", batch.variant()); data.put("phase", batch.phase());
        data.put("periodLabel", batch.periodLabel()); data.put("periodKey", taskPeriod(batch));
        data.put("openDate", batch.openDate().toString()); data.put("normalDue", batch.normalDue().toString());
        data.put("finalDue", batch.finalDueInclusive().toString()); data.put("graceDays", batch.graceDays());
        data.put("reportThrough", batch.reportThrough().toString());
        data.put("materialPeriodStart", batch.materialPeriodStart().toString()); data.put("materialPeriodEnd", batch.materialPeriodEnd().toString());
        data.put("collectionTaskId", collectionTaskId); data.put("packageCode", batch.packageCode());
        data.put("packageKey", batch.packageKey()); data.put("annualPackage", "P2".equals(batch.packageCode()));
        data.put("packageAnchorTaskId", batch.packageCode() == null ? null : "P2".equals(batch.packageCode()) ? collectionTaskId : taskId);
        data.put("packageName", plan.packages().stream().filter(row -> row.code().equals(batch.packageCode())).map(QcSchedulePlan.PackageDefinition::name).findFirst().orElse(null));
        return data;
    }

    private Context context()
    {
        List<QcOrg> enabled = orgs.selectEnabledOrgs().stream().sorted(Comparator.comparing(QcOrg::getOrgId)).toList();
        JSONArray identity = new JSONArray();
        enabled.forEach(org -> identity.add(JSONArray.of(org.getOrgId(), org.getOrgCode(), org.getDeptId())));
        JSONArray definitions = new JSONArray();
        plan.batches().stream().map(QcSchedulePlan.Batch::code).distinct().sorted().forEach(code ->
            definitions.add(JSONArray.of(catalog.item(code), catalog.form(code))));
        String configHash = hash(JSONArray.of(plan.revision(), plan.batches(), plan.packages(), plan.blockers(), definitions).toJSONString());
        return new Context(enabled, hash(identity.toJSONString()), configHash);
    }

    private Map<String, QcItem> activeItems()
    {
        Map<String, QcItem> result = new HashMap<>();
        for (String code : plan.batches().stream().map(QcSchedulePlan.Batch::code).distinct().toList())
        {
            QcItem item = items.selectItemByCode(code); JSONObject definition = catalog.item(code);
            if (item == null || !"0".equals(item.getStatus()) || item.getScore() == null
                || item.getScore().compareTo(definition.getBigDecimal("fullScore")) != 0)
            { throw invalid("事项未启用或当前分值与正式规则不一致：" + code); }
            result.put(code, item);
        }
        return result;
    }

    private void validateExisting(Context context, List<Map<String, Object>> existing)
    {
        if (existing.size() != context.orgs().size() * plan.batches().size()) { throw invalid("已启用排程的任务登记数量不完整"); }
        Set<Long> orgIds = context.orgs().stream().map(QcOrg::getOrgId).collect(java.util.stream.Collectors.toSet());
        Set<String> seen = new java.util.HashSet<>();
        Map<String, Long> finalAnchors = new HashMap<>();
        Map<Long, Map<String, Long>> taskIdsByOrg = new HashMap<>();
        Map<Long, QcSchedulePlan.Batch> batchByTask = new HashMap<>();
        for (Map<String, Object> row : existing)
        {
            if ("FINAL".equals(row.get("phase")))
            { finalAnchors.put(row.get("orgId") + ":" + row.get("itemCode"), number(row.get("taskId"))); }
        }
        for (Map<String, Object> row : existing)
        {
            QcSchedulePlan.Batch batch = plan.batch(String.valueOf(row.get("batchKey")));
            Long taskId = number(row.get("taskId")), orgId = number(row.get("orgId"));
            Long expectedCollection = "BATCH".equals(batch.phase()) ? null : finalAnchors.get(orgId + ":" + batch.code());
            List<String> differences = new ArrayList<>();
            if (!orgIds.contains(orgId) || !seen.add(orgId + ":" + batch.key())) { differences.add("orgScope/batchIdentity"); }
            compare(differences, "configHash", row.get("configHash"), batchHash(batch));
            compare(differences, "period", row.get("actualPeriod"), taskPeriod(batch));
            compare(differences, "registeredItemCode", row.get("itemCode"), batch.code());
            compare(differences, "registeredVariant", row.get("variant"), batch.variant());
            compare(differences, "registeredPhase", row.get("phase"), batch.phase());
            compare(differences, "taskOrgId", nullableNumber(row.get("actualOrgId")), orgId);
            compare(differences, "taskItemCode", row.get("actualItemCode"), batch.code());
            compare(differences, "formId", row.get("actualFormId"), catalog.item(batch.code()).getString("formId"));
            compare(differences, "openingDate", calendarDate(row.get("actualOpeningDate")), batch.openDate());
            compare(differences, "normalDueDate", calendarDate(row.get("actualNormalDueDate")), batch.normalDue());
            compare(differences, "taskDueDate", calendarDate(row.get("actualDueDate")), batch.normalDue());
            compare(differences, "finalEndAt:" + typeName(row.get("actualFinalEndAt")), instantMillis(row.get("actualFinalEndAt")),
                batch.finalEndAt().atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant().toEpochMilli());
            compare(differences, "workflowPhase", row.get("actualPhase"), batch.phase());
            compare(differences, "scoringMode", row.get("actualScoringMode"), "BATCH".equals(batch.phase()) ? "BATCH" : "ANNUAL_COUNT");
            compare(differences, "assessmentYear", nullableNumber(row.get("actualYear")), (long) plan.assessmentYear());
            compare(differences, "workflowVersion", nullableNumber(row.get("actualWorkflowVersion")), 2L);
            compare(differences, "sourceKind", row.get("actualSourceKind"), "FORM");
            compare(differences, "sourceId", row.get("actualSourceId"), null);
            compare(differences, "policyVersion", row.get("actualPolicyVersion"), "V2");
            compare(differences, "graceDays", nullableNumber(row.get("actualGraceDays")), (long) batch.graceDays());
            compare(differences, "lateEnabled:" + typeName(row.get("actualLateEnabled")), truth(row.get("actualLateEnabled")), batch.lateEnabled());
            compare(differences, "collectionTaskId", nullableNumber(row.get("actualCollectionTaskId")), expectedCollection);
            if (!sameJson(row.get("actualFullScore"), catalog.item(batch.code()).getBigDecimal("fullScore"))) { differences.add("fullScore"); }
            if (!sameJson(JSON.parseObject(catalog.rule(batch.code(), batch.variant())), JSON.parseObject(String.valueOf(row.get("actualRuleJson")))))
            { differences.add("ruleJson"); }
            if (!differences.isEmpty())
            { throw invalid("已启用排程快照不同，不能静默覆盖：org=" + orgId + ",batch=" + batch.key() + ",fields=" + String.join(";", differences)); }
            QcOrg org = context.orgs().stream().filter(value -> value.getOrgId().equals(orgId)).findFirst().orElseThrow();
            if (!sameJson(JSON.parseObject(JSON.toJSONString(snapshot(org, batch, taskId, expectedCollection))),
                JSON.parseObject(String.valueOf(row.get("snapshotJson")))))
            { throw invalid("已启用排程的展示快照发生变化，不能静默覆盖：" + batch.key()); }
            if (batch.packageCode() != null && ("P2".equals(batch.packageCode())
                ? annualPackages.findPackageId(expectedCollection) == null : packages.findBatchId(taskId) == null))
            { throw invalid("已启用排程的合并包成员缺失，不能静默重建"); }
            taskIdsByOrg.computeIfAbsent(orgId, ignored -> new LinkedHashMap<>()).put(batch.key(), taskId);
            batchByTask.put(taskId, batch);
        }
        // Read-only verification remains possible after task/cohort freeze; do not invoke registration to repair anything.
        validatePackageRosters(context.orgs(), taskIdsByOrg);
        Set<String> reminders = new java.util.HashSet<>();
        for (Map<String, Object> row : mapper.selectReminderDefinitions(plan.assessmentYear()))
        {
            Long taskId = number(row.get("taskId")); QcSchedulePlan.Batch batch = batchByTask.get(taskId);
            LocalDate day = calendarDate(row.get("remindDate"));
            if (batch == null || !batch.remindDates().contains(day) || !reminders.add(taskId + ":" + day)
                || !Objects.equals(instantMillis(row.get("readyAt")), atStart(day).getTime()))
            { throw invalid("已启用排程的提醒日期发生变化，不能静默重建"); }
        }
        int expectedReminders = context.orgs().size() * plan.batches().stream().mapToInt(row -> row.remindDates().size()).sum();
        if (reminders.size() != expectedReminders) { throw invalid("已启用排程的提醒日期不完整，不能静默重建"); }
    }

    private void validatePackageRosters(List<QcOrg> orgs, Map<Long, Map<String, Long>> taskIdsByOrg)
    {
        for (QcOrg org : orgs)
        {
            Map<String, Long> taskIds = taskIdsByOrg.get(org.getOrgId());
            for (QcSchedulePlan.PackageDefinition pack : plan.packages())
            {
                if ("ANNUAL_COLLECTION".equals(pack.type()))
                {
                    Map<String, Object> existing = annualPackageMapper.selectByKey(org.getOrgId(), plan.assessmentYear(), plan.assessmentYear() + "-P2-YEAR");
                    List<Long> expected = plan.batches().stream().filter(row -> pack.code().equals(row.packageCode()) && "FINAL".equals(row.phase()))
                        .map(row -> taskIds.get(row.key())).sorted().toList();
                    if (existing == null || !expected.equals(annualPackageMapper.selectAnchors(number(existing.get("packageId")))))
                    { throw invalid("已启用年度组合的成员发生变化，不能静默重建"); }
                    continue;
                }
                Map<String, List<QcSchedulePlan.Batch>> groups = new TreeMap<>();
                plan.batches().stream().filter(row -> pack.code().equals(row.packageCode())).forEach(row ->
                    groups.computeIfAbsent(row.packageKey(), ignored -> new ArrayList<>()).add(row));
                for (var group : groups.entrySet())
                {
                    Map<String, Object> existing = packageMapper.selectBatchByKey(org.getOrgId(), plan.assessmentYear(), pack.code(), group.getKey());
                    List<Long> expected = group.getValue().stream().map(row -> taskIds.get(row.key())).sorted().toList();
                    QcSchedulePlan.Batch first = group.getValue().get(0);
                    if (existing == null || !expected.equals(packageMapper.selectMemberTaskIds(number(existing.get("batchId"))))
                        || !pack.name().equals(existing.get("packageName"))
                        || !Objects.equals(calendarDate(existing.get("openingDate")), first.openDate())
                        || !Objects.equals(calendarDate(existing.get("normalDueDate")), first.normalDue())
                        || !Objects.equals(instantMillis(existing.get("finalEndAt")), first.finalEndAt().atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant().toEpochMilli()))
                    { throw invalid("已启用合并包的成员或窗口发生变化，不能静默重建"); }
                }
            }
        }
    }

    private String batchHash(QcSchedulePlan.Batch batch)
    { return hash(JSONArray.of(batch, catalog.rule(batch.code(), batch.variant()), catalog.item(batch.code()).getBigDecimal("fullScore"), catalog.form(batch.code())).toJSONString()); }
    private boolean matches(Map<String, Object> row, Context context)
    { return plan.revision().equals(row.get("revision")) && context.configHash().equals(row.get("configHash")) && context.orgScopeHash().equals(row.get("orgScopeHash")); }
    private Map<String, Object> scopedQuery()
    {
        Map<String, Object> query = new HashMap<>();
        if (scope.isSystemAdmin()) { return query; }
        if (scope.hasRole(QcScopeService.ROLE_LEADER)) { query.put("managedOrgIds", scope.managedOrgIds()); return query; }
        QcOrg own = scope.currentOrg(); query.put("orgId", own == null ? -1L : own.getOrgId());
        query.put("assigneeId", scope.hasRole(QcScopeService.ROLE_FILLER) ? ShiroUtils.getUserId() : -1L);
        return query;
    }
    private static String orgScopeJson(List<QcOrg> orgs)
    { return JSON.toJSONString(orgs.stream().map(org -> JSONObject.of("orgId", org.getOrgId(), "orgCode", org.getOrgCode(), "orgName", org.getOrgName())).toList()); }
    /** Keeps new formal batches distinct from all previously generated task periods. */
    public static String taskPeriod(QcSchedulePlan.Batch batch) { return QcSchedulePlan.taskPeriod(batch); }
    private static String batchLabel(QcSchedulePlan.Batch batch)
    {
        return switch (batch.variant())
        {
            case "ORDINARY" -> "普通批";
            case "PRIVILEGED" -> "特权批";
            case "Q4_WITH_AUDIT", "Q4_WITH_PUBLICITY" -> "季度（含年度）";
            case "MONTHLY_WITH_SAMPLES" -> "月度（含样本）";
            case "ANNUAL_AUDIT" -> "年度审计";
            case "ANNUAL_PUBLICITY" -> "年度公示";
            case "ANNUAL_SAMPLES" -> "年度样本";
            case "MONTHLY" -> "月度";
            case "QUARTER" -> "季度";
            case "PHASE" -> "年度阶段";
            case "FINAL" -> "年度收口";
            default -> batch.periodLabel();
        };
    }
    private static Long number(Object value)
    { if (value instanceof Number number) { return number.longValue(); } throw invalid("登记编号不存在或格式错误"); }
    private static Long nullableNumber(Object value) { return value == null ? null : number(value); }
    private static Boolean truth(Object value)
    { return value instanceof Boolean bool ? bool : value instanceof Number number ? number.intValue() != 0 : null; }
    private static LocalDate calendarDate(Object value)
    {
        if (value instanceof Date date) { return QcWorkflowService.businessDate(date); }
        if (value instanceof LocalDate date) { return date; }
        return null;
    }
    /** MyBatis/JDBC may expose a DATETIME as Timestamp or LocalDateTime; the stored business moment is identical. */
    private static Long instantMillis(Object value)
    {
        if (value instanceof Date date) { return date.getTime(); }
        if (value instanceof java.time.LocalDateTime date)
        { return date.atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant().toEpochMilli(); }
        return null;
    }
    private static void compare(List<String> differences, String field, Object actual, Object expected)
    { if (!Objects.equals(actual, expected)) { differences.add(field + "[actual=" + actual + ",expected=" + expected + "]"); } }
    private static String typeName(Object value) { return value == null ? "null" : value.getClass().getSimpleName(); }
    /** Numeric representation may change in MySQL JSON; keys, list order, types and all actual values remain strict. */
    private static boolean sameJson(Object actual, Object expected)
    {
        if (actual instanceof Number left && expected instanceof Number right)
        { return new java.math.BigDecimal(left.toString()).compareTo(new java.math.BigDecimal(right.toString())) == 0; }
        if (actual instanceof Map<?, ?> left && expected instanceof Map<?, ?> right)
        {
            if (!left.keySet().equals(right.keySet())) { return false; }
            for (Object key : left.keySet()) { if (!sameJson(left.get(key), right.get(key))) { return false; } }
            return true;
        }
        if (actual instanceof List<?> left && expected instanceof List<?> right)
        {
            if (left.size() != right.size()) { return false; }
            for (int index = 0; index < left.size(); index++) { if (!sameJson(left.get(index), right.get(index))) { return false; } }
            return true;
        }
        return Objects.equals(actual, expected);
    }
    private static String hash(String value)
    {
        try { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception exception) { throw new IllegalStateException(exception); }
    }
    private void checkOps()
    { if (!scope.isSystemAdmin()) { throw new org.apache.shiro.authz.UnauthorizedException("仅系统运维管理员可预览或启用排程"); } }
    private Date now() { return Date.from(clock.instant()); }
    private LocalDate today() { return clock.instant().atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate(); }
    private static Date atStart(LocalDate date) { return Date.from(date.atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant()); }
    private static ServiceException invalid(String message) { return new ServiceException("正式排程：" + message); }
    private record Context(List<QcOrg> orgs, String orgScopeHash, String configHash) { }
}
