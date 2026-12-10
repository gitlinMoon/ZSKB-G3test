package com.ca.report.it.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.apache.shiro.authz.UnauthorizedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcPeriodLabels;
import com.ca.report.it.util.QcWorkflowWindow;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;

/** Read-only dashboard projections reusing existing progress, annual, channel and review services. */
@Service
public class QcDashboardService
{
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final List<CategoryDef> CATEGORIES = List.of(
        new CategoryDef("C1", "账号与权限管理", 1, 7, new BigDecimal("20.00")),
        new CategoryDef("C2", "系统管理与变更控制", 8, 11, new BigDecimal("15.00")),
        new CategoryDef("C3", "IT运维与数据备份", 12, 17, new BigDecimal("20.00")),
        new CategoryDef("C4", "数据安全与患者隐私", 18, 26, new BigDecimal("20.00")),
        new CategoryDef("C5", "应急响应与灾备", 27, 31, new BigDecimal("10.00")),
        new CategoryDef("C6", "机房与物理环境", 32, 34, new BigDecimal("5.00")),
        new CategoryDef("C7", "日常工作与专项", 35, 37, new BigDecimal("10.00"))
    );
    private static final List<String> MMSQ_BOOLEANS = List.of(
        "chk_len", "chk_case", "chk_first", "chk_valid", "chk_lock",
        "chk_idle", "chk_log", "chk_p_len", "chk_p_valid", "chk_p_hist"
    );

    @Autowired private QcScopeService scope;
    @Autowired private QcWorkflowService workflows;
    @Autowired private QcProgressScoreService progress;
    @Autowired private QcRuleCatalogService catalog;
    @Autowired private QcDashboardMapper dashboard;
    @Autowired private QcAnnualMaterialMapper annualMaterials;
    @Autowired private QcCorrectiveMapper correctiveMapper;
    @Autowired private QcAnnualResultResolver annualResults;
    @Autowired private QcWorkflowMapper workflowMapper;
    @Autowired private QcSampleVerdictMapper verdicts;
    @Autowired private QcScheduleService schedules;

    public boolean canAccessDashboard()
    {
        return scope.isReviewer() || scope.isSystemAdmin()
            || scope.hasRole(QcScopeService.ROLE_LEADER)
            || scope.hasRole(QcScopeService.ROLE_FILLER);
    }

    public Map<String, Object> roleUiMeta()
    {
        var meta = new LinkedHashMap<String, Object>();
        if (scope.isReviewer())
        {
            meta.put("isOps", false);
            meta.put("roleIconClass", "fa-eye");
            meta.put("roleAvatarBg", "#4F46E5");
            meta.put("roleBadgeTitle", "专职复核员");
        }
        else if (scope.isSystemAdmin())
        {
            meta.put("isOps", true);
            meta.put("roleIconClass", "fa-cog");
            meta.put("roleAvatarBg", "#2B6CB0");
            meta.put("roleBadgeTitle", "系统运维");
        }
        else if (scope.hasRole(QcScopeService.ROLE_LEADER))
        {
            meta.put("isOps", false);
            meta.put("roleIconClass", "fa-building-o");
            meta.put("roleAvatarBg", "#0A7C93");
            meta.put("roleBadgeTitle", "机构负责人");
        }
        else if (scope.hasRole(QcScopeService.ROLE_FILLER))
        {
            meta.put("isOps", false);
            meta.put("roleIconClass", "fa-pencil-square-o");
            meta.put("roleAvatarBg", "#0E9E6E");
            meta.put("roleBadgeTitle", "填报人");
        }
        else
        {
            meta.put("isOps", false);
            meta.put("roleIconClass", "fa-user");
            meta.put("roleAvatarBg", "#64748B");
            meta.put("roleBadgeTitle", "系统用户");
        }
        return meta;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> headerReminders()
    {
        LocalDate businessDate = workflows.today();
        int year = businessDate.getYear();
        var out = new LinkedHashMap<String, Object>();

        if (scope.isReviewer())
        {
            scope.checkReviewRole();
            Long reviewerId = ShiroUtils.getUserId();
            if (reviewerId == null || dashboard.selectActiveReviewerReadOnly(reviewerId) == null)
            {
                throw new UnauthorizedException("复核账号已停用或不再具有复核角色");
            }
            List<Map<String, Object>> rows = dashboard.selectReviewerTasks(year, reviewerId);
            LocalDate yearCloseWarnDate = LocalDate.of(year, 11, 12);
            List<Map<String, Object>> pending = new ArrayList<>();
            for (Map<String, Object> row : rows)
            {
                if (!"PENDING".equals(row.get("reviewStatus"))) { continue; }
                String phase = String.valueOf(row.get("assessmentPhase"));
                boolean isStage = "STAGE".equals(phase);
                LocalDate frozenDate = toLocalDate(row.get("frozenAt"));
                LocalDate assignedDate = toLocalDate(row.get("assignedAt"));
                boolean stageOverdue = isStage && frozenDate != null && ChronoUnit.DAYS.between(frozenDate, businessDate) > 10;
                boolean normalOverdue = !isStage && assignedDate != null && ChronoUnit.DAYS.between(assignedDate, businessDate) > 7;
                boolean nearYearSeal = !businessDate.isBefore(yearCloseWarnDate);
                boolean urgent = stageOverdue || normalOverdue || nearYearSeal;
                String urgentReason = stageOverdue ? "阶段超10日" : nearYearSeal ? "临近年度收口" : normalOverdue ? "分派超7日" : "";

                var item = new LinkedHashMap<String, Object>();
                item.put("urgent", urgent);
                item.put("sortTime", epochMillis(row.get("assignedAt")));
                item.put("tag", urgent ? urgentReason : "待复核");
                item.put("tagTone", urgent ? "danger" : "warn");
                item.put("title", objStr(row.get("orgCode"), "") + " · " + objStr(row.get("itemCode"), "") + " " + objStr(row.get("itemName"), ""));
                item.put("subtitle", QcPeriodLabels.label(objStr(row.get("periodKey"), "")) + " · 初判扣 " + dec(row.get("initialDeduct")));
                item.put("date", formatDateOnly(row.get("assignedAt")));
                item.put("url", "/qc/review/task/" + row.get("reviewTaskId"));
                item.put("tabTitle", "抽样复核");
                pending.add(item);
            }
            pending.sort(Comparator.comparing((Map<String, Object> m) -> !Boolean.TRUE.equals(m.get("urgent")))
                .thenComparingLong(m -> (Long) m.get("sortTime")));
            List<Map<String, Object>> top = pending.stream().limit(30).map(m -> {
                var copy = new LinkedHashMap<>(m);
                copy.remove("urgent");
                copy.remove("sortTime");
                return (Map<String, Object>) copy;
            }).toList();
            out.put("title", "待复核提醒");
            out.put("totalCount", pending.size());
            out.put("moreTitle", "复核抽验");
            out.put("moreUrl", "/qc/review?q=pending");
            out.put("items", top);
            return out;
        }

        if (!canAccessDashboard())
        {
            out.put("title", "提醒事项");
            out.put("totalCount", 0);
            out.put("moreTitle", "");
            out.put("moreUrl", "");
            out.put("items", List.of());
            return out;
        }

        List<Map<String, Object>> allReminders = schedules.reminders();
        List<Map<String, Object>> actionable = new ArrayList<>();
        for (Map<String, Object> r : allReminders)
        {
            String st = objStr(r.get("taskStatus"), "待填报");
            if (!"待填报".equals(st) && !"补交期未交".equals(st)) { continue; }
            String due = objStr(r.get("normalDue"), objStr(r.get("remindDate"), ""));
            String period = objStr(r.get("periodLabel"), "");
            String itemCode = objStr(r.get("itemCode"), "");
            String itemName = objStr(r.get("itemName"), "");
            String orgCode = objStr(r.get("orgCode"), objStr(r.get("orgName"), ""));
            boolean isDanger = "补交期未交".equals(st) || "ZGZL".equals(itemCode);
            Long taskId = r.get("taskId") instanceof Number n ? n.longValue() : null;

            var item = new LinkedHashMap<String, Object>();
            item.put("tag", st);
            item.put("tagTone", isDanger ? "danger" : "warn");
            item.put("title", (orgCode.isEmpty() ? "" : orgCode + " · ") + itemCode + (itemName.isEmpty() ? "" : " " + itemName));
            item.put("subtitle", (period.isEmpty() ? "待填报提醒" : period) + (due.isEmpty() ? "" : " · 截止 " + due));
            item.put("date", due);
            item.put("url", taskId != null && taskId > 0 ? "/qc/task/fill/" + taskId : "/qc/schedule/reminders");
            item.put("tabTitle", taskId != null && taskId > 0 ? "质控填报" : "提醒事项");
            actionable.add(item);
        }
        out.put("title", "提醒事项");
        out.put("totalCount", actionable.size());
        out.put("moreTitle", "提醒事项");
        out.put("moreUrl", "/qc/schedule/reminders");
        out.put("items", actionable.size() > 30 ? actionable.subList(0, 30) : actionable);
        return out;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> load(Integer yearParam, Long selectedOrgId)
    {
        LocalDate businessDate = workflows.today();
        int year = yearParam == null ? businessDate.getYear() : yearParam;
        if (year < 2000 || year > 9999) { throw new ServiceException("请选择有效年度"); }

        if (scope.isReviewer())
        {
            if (selectedOrgId != null) { throw new UnauthorizedException("复核管理员仅可查看本人分派复核看板"); }
            return reviewerDashboard(year, businessDate);
        }
        boolean isOps = scope.isSystemAdmin();
        boolean isLeader = !isOps && scope.hasRole(QcScopeService.ROLE_LEADER);
        boolean isFiller = !isOps && !isLeader && scope.hasRole(QcScopeService.ROLE_FILLER);
        if (!isOps && !isLeader && !isFiller)
        {
            throw new UnauthorizedException("当前账号暂无质控看板权限");
        }

        if (isOps)
        {
            List<QcOrg> orgs = scope.managedOrgs();
            if (selectedOrgId == null)
            {
                return groupDashboard(year, businessDate, orgs);
            }
            if (!scope.canReadOrg(selectedOrgId)) { throw new ServiceException("无权查看该机构看板"); }
            return orgDashboard(year, businessDate, "OPS", selectedOrgId, orgs, null);
        }
        if (isLeader)
        {
            List<QcOrg> managed = scope.managedOrgs();
            if (managed.isEmpty())
            {
                return emptyOrgDashboard(year, businessDate, "LEADER", "当前负责人账号暂未绑定任何启用机构");
            }
            Long targetOrg = selectedOrgId == null ? managed.get(0).getOrgId() : selectedOrgId;
            if (!scope.canManageOrg(targetOrg)) { throw new ServiceException("无权查看该机构看板"); }
            return orgDashboard(year, businessDate, "LEADER", targetOrg, managed, null);
        }
        // Filler: strictly restricted to own org and assigned items only.
        QcOrg own = scope.currentOrg();
        if (own == null)
        {
            return emptyOrgDashboard(year, businessDate, "FILLER", "当前填写人账号未关联启用机构");
        }
        if (selectedOrgId != null && !own.getOrgId().equals(selectedOrgId))
        {
            throw new ServiceException("无权查看其他机构看板");
        }
        Set<String> assigned = new HashSet<>(dashboard.selectFillerAssignedItemCodes(year, own.getOrgId(), ShiroUtils.getUserId()));
        return orgDashboard(year, businessDate, "FILLER", own.getOrgId(), List.of(own), assigned);
    }

    private Map<String, Object> emptyOrgDashboard(int year, LocalDate businessDate, String role, String message)
    {
        var out = new LinkedHashMap<String, Object>();
        out.put("role", role);
        out.put("viewMode", "EMPTY");
        out.put("year", year);
        out.put("businessDate", businessDate.toString());
        out.put("message", message);
        out.put("orgs", List.of());
        out.put("categories", categoryMeta());
        return out;
    }

    // ==================== 1. Group Overview (OPS) ====================
    @SuppressWarnings("unchecked")
    private Map<String, Object> groupDashboard(int year, LocalDate businessDate, List<QcOrg> enabledOrgs)
    {
        Map<String, Object> summary = progress.summary(year, null);
        List<Map<String, Object>> orgRows = (List<Map<String, Object>>) summary.get("orgs");
        Map<String, CategoryDef> itemCategory = itemCategoryMap();

        BigDecimal sumTentative = ZERO, sumConfirmed = ZERO, sumConfirmedFull = ZERO, sumDeduct = ZERO;
        int totalPendingReviews = 0, segCompleted = 0, segInFlight = 0, segOverduePending = 0, segPendingFill = 0, segUnopened = 0;

        Map<String, BigDecimal> dimFull = new LinkedHashMap<>(), dimDeduct = new LinkedHashMap<>();
        for (CategoryDef c : CATEGORIES) { dimFull.put(c.id(), ZERO); dimDeduct.put(c.id(), ZERO); }

        Map<String, Map<String, Object>> itemRiskAgg = new LinkedHashMap<>();
        List<Map<String, Object>> rankings = new ArrayList<>();

        for (Map<String, Object> org : orgRows)
        {
            BigDecimal tentative = dec(org.get("tentativeScore"));
            BigDecimal confirmed = dec(org.get("confirmedScore"));
            BigDecimal confirmedFull = dec(org.get("confirmedFullScore"));
            BigDecimal deduct = dec(org.get("totalDeduct"));
            sumTentative = sumTentative.add(tentative);
            sumConfirmed = sumConfirmed.add(confirmed);
            sumConfirmedFull = sumConfirmedFull.add(confirmedFull);
            sumDeduct = sumDeduct.add(deduct);
            totalPendingReviews += num(org.get("pendingReviews"));

            int orgPending = num(org.get("pendingReviews"));
            int[] orgSegs = new int[5]; // [completed, inFlight, overduePending, pendingFill, unopened]

            List<Map<String, Object>> items = (List<Map<String, Object>>) org.get("items");
            for (Map<String, Object> item : items)
            {
                String code = String.valueOf(item.get("itemCode"));
                CategoryDef cat = itemCategory.get(code);
                BigDecimal f = dec(item.get("fullScore"));
                BigDecimal d = dec(item.get("effectiveDeduct"));
                if (cat != null)
                {
                    dimFull.put(cat.id(), dimFull.get(cat.id()).add(f));
                    dimDeduct.put(cat.id(), dimDeduct.get(cat.id()).add(d));
                }
                accumulateProgressBuckets(code, item, orgSegs, businessDate);

                Map<String, Object> agg = itemRiskAgg.computeIfAbsent(code, k -> {
                    var m = new LinkedHashMap<String, Object>();
                    m.put("itemCode", code);
                    m.put("itemName", item.get("itemName"));
                    m.put("categoryName", cat == null ? "" : cat.name());
                    m.put("totalDeduct", ZERO);
                    m.put("affectedOrgs", 0);
                    m.put("missingBatches", 0);
                    return m;
                });
                if (d.signum() > 0)
                {
                    agg.put("totalDeduct", ((BigDecimal) agg.get("totalDeduct")).add(d));
                    agg.put("affectedOrgs", ((Integer) agg.get("affectedOrgs")) + 1);
                }
                agg.put("missingBatches", ((Integer) agg.get("missingBatches")) + num(item.get("missingBatches")));
            }
            segCompleted += orgSegs[0];
            segInFlight += orgSegs[1];
            segOverduePending += orgSegs[2];
            segPendingFill += orgSegs[3];
            segUnopened += orgSegs[4];
            int orgPlannedTotal = orgSegs[0] + orgSegs[1] + orgSegs[2] + orgSegs[3] + orgSegs[4];

            var rank = new LinkedHashMap<String, Object>();
            rank.put("orgId", org.get("orgId"));
            rank.put("orgCode", org.get("orgCode"));
            rank.put("orgName", org.get("orgName"));
            rank.put("tentativeScore", tentative);
            rank.put("confirmedScore", confirmed);
            rank.put("confirmedFullScore", confirmedFull);
            rank.put("totalDeduct", deduct);
            rank.put("completedBatches", orgSegs[0]);
            rank.put("expectedBatches", orgPlannedTotal);
            rank.put("pendingReviews", orgPending);
            rank.put("status", org.get("status"));
            rankings.add(rank);
        }

        rankings.sort(Comparator.comparing((Map<String, Object> r) -> (BigDecimal) r.get("tentativeScore")).reversed()
            .thenComparing(r -> String.valueOf(r.get("orgCode"))));

        int orgCount = orgRows.size();
        BigDecimal divisor = orgCount > 0 ? BigDecimal.valueOf(orgCount) : BigDecimal.ONE;
        var kpi = new LinkedHashMap<String, Object>();
        kpi.put("orgCount", orgCount);
        kpi.put("avgTentativeScore", sumTentative.divide(divisor, 2, RoundingMode.HALF_UP));
        kpi.put("avgConfirmedScore", sumConfirmed.divide(divisor, 2, RoundingMode.HALF_UP));
        kpi.put("avgConfirmedFullScore", sumConfirmedFull.divide(divisor, 2, RoundingMode.HALF_UP));
        kpi.put("avgDeduct", sumDeduct.divide(divisor, 2, RoundingMode.HALF_UP));
        kpi.put("totalPendingReviews", totalPendingReviews);
        kpi.put("scoreFrozen", summary.get("scoreFrozen"));
        kpi.put("manifestSealed", summary.get("manifestSealed"));

        var progressBar = new LinkedHashMap<String, Object>();
        progressBar.put("completed", segCompleted);
        progressBar.put("inFlight", segInFlight);
        progressBar.put("overduePending", segOverduePending);
        progressBar.put("pendingFill", segPendingFill);
        progressBar.put("unopened", segUnopened);
        progressBar.put("total", segCompleted + segInFlight + segOverduePending + segPendingFill + segUnopened);

        List<Map<String, Object>> dimensions = new ArrayList<>();
        for (CategoryDef c : CATEGORIES)
        {
            BigDecimal f = dimFull.get(c.id());
            BigDecimal d = dimDeduct.get(c.id());
            BigDecimal avgScore = f.subtract(d).divide(divisor, 2, RoundingMode.HALF_UP);
            BigDecimal rate = f.signum() > 0
                ? f.subtract(d).multiply(HUNDRED).divide(f, 1, RoundingMode.HALF_UP) : ZERO;
            var row = new LinkedHashMap<String, Object>();
            row.put("id", c.id());
            row.put("name", c.name());
            row.put("fullScore", c.fullScore());
            row.put("avgScore", avgScore);
            row.put("avgDeduct", d.divide(divisor, 2, RoundingMode.HALF_UP));
            row.put("scoreRate", rate);
            dimensions.add(row);
        }

        List<Map<String, Object>> topDeductions = itemRiskAgg.values().stream()
            .filter(m -> ((BigDecimal) m.get("totalDeduct")).signum() > 0 || ((Integer) m.get("missingBatches")) > 0)
            .sorted(Comparator.comparing((Map<String, Object> m) -> (BigDecimal) m.get("totalDeduct")).reversed()
                .thenComparing((Map<String, Object> m) -> (Integer) m.get("missingBatches"), Comparator.reverseOrder())
                .thenComparing(m -> String.valueOf(m.get("itemCode"))))
            .limit(10)
            .toList();

        var out = new LinkedHashMap<String, Object>();
        out.put("role", "OPS");
        out.put("viewMode", "GROUP");
        out.put("year", year);
        out.put("businessDate", businessDate.toString());
        out.put("notice", summary.get("notice"));
        out.put("orgs", orgOptions(enabledOrgs));
        out.put("selectedOrgId", null);
        out.put("kpi", kpi);
        out.put("progressBar", progressBar);
        out.put("dimensions", dimensions);
        out.put("orgRankings", rankings);
        out.put("topDeductions", topDeductions);
        out.put("categories", categoryMeta());
        return out;
    }

    // ==================== 2. Institution / Filler Detail View ====================
    @SuppressWarnings("unchecked")
    private Map<String, Object> orgDashboard(int year, LocalDate businessDate, String role, Long orgId,
                                             List<QcOrg> selectableOrgs, Set<String> fillerAssignedCodes)
    {
        Map<String, Object> summary = progress.summary(year, orgId);
        List<Map<String, Object>> orgRows = (List<Map<String, Object>>) summary.get("orgs");
        if (orgRows.isEmpty())
        {
            return emptyOrgDashboard(year, businessDate, role, "未找到该机构的考核数据");
        }
        Map<String, Object> orgSummary = orgRows.get(0);
        List<Map<String, Object>> itemViews = (List<Map<String, Object>>) orgSummary.get("items");

        // Batch-load all workflow snapshots & submission attachment counts for this org+year.
        List<Map<String, Object>> snapshots = dashboard.selectOrgTaskSnapshots(year, orgId);
        Map<String, List<Map<String, Object>>> tasksByItem = new LinkedHashMap<>();
        Set<Long> subIds = new LinkedHashSet<>();
        for (Map<String, Object> t : snapshots)
        {
            String code = String.valueOf(t.get("itemCode"));
            tasksByItem.computeIfAbsent(code, k -> new ArrayList<>()).add(t);
            Long effSub = effectiveSubId(t);
            if (effSub != null) { subIds.add(effSub); }
        }
        Map<Long, Map<String, Integer>> attCounts = new HashMap<>();
        if (!subIds.isEmpty())
        {
            for (Map<String, Object> row : dashboard.selectSubmissionAttachmentCounts(new ArrayList<>(subIds)))
            {
                Long sid = lng(row.get("subId"));
                String fk = String.valueOf(row.get("fieldKey"));
                int cnt = num(row.get("cnt"));
                attCounts.computeIfAbsent(sid, k -> new HashMap<>()).put(fk, cnt);
            }
        }

        // Load channel-specific data only when needed (and permitted for filler).
        List<Map<String, Object>> bfRows = (fillerAssignedCodes == null || fillerAssignedCodes.contains("BF"))
            ? dashboard.selectOrgBfStatus(year, orgId) : List.of();
        int sjxhActiveCount = 0;
        List<Map<String, Object>> sjxhMonths = List.of();
        if (fillerAssignedCodes == null || fillerAssignedCodes.contains("SJXH"))
        {
            Date startAt = Date.from(LocalDate.of(year - 1, 11, 11).atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant());
            Date endAt = Date.from(LocalDate.of(year, 11, 11).atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant());
            sjxhActiveCount = dashboard.countOrgSjxhActiveEvents(year, orgId, startAt, endAt);
            sjxhMonths = dashboard.selectOrgSjxhMonthlyTasks(year, orgId);
        }
        List<Map<String, Object>> zgzlObligations = List.of();
        if (fillerAssignedCodes == null || fillerAssignedCodes.contains("ZGZL"))
        {
            var q = new HashMap<String, Object>();
            q.put("year", year);
            q.put("orgId", orgId);
            if ("FILLER".equals(role)) { q.put("assigneeId", ShiroUtils.getUserId()); }
            zgzlObligations = correctiveMapper.selectObligationList(q);
        }

        // Build 7-dimension summary (for OPS & LEADER; filler only sees own assigned items).
        Map<String, CategoryDef> itemCategory = itemCategoryMap();
        Map<String, BigDecimal> dimFull = new LinkedHashMap<>(), dimDeduct = new LinkedHashMap<>();
        for (CategoryDef c : CATEGORIES) { dimFull.put(c.id(), ZERO); dimDeduct.put(c.id(), ZERO); }

        int[] orgSegs = new int[5]; // [completed, inFlight, overduePending, pendingFill, unopened]
        List<Map<String, Object>> cards = new ArrayList<>();

        for (Map<String, Object> item : itemViews)
        {
            String code = String.valueOf(item.get("itemCode"));
            CategoryDef cat = itemCategory.get(code);
            BigDecimal f = dec(item.get("fullScore"));
            BigDecimal d = dec(item.get("effectiveDeduct"));
            if (cat != null)
            {
                dimFull.put(cat.id(), dimFull.get(cat.id()).add(f));
                dimDeduct.put(cat.id(), dimDeduct.get(cat.id()).add(d));
            }
            if (fillerAssignedCodes != null && !fillerAssignedCodes.contains(code))
            {
                continue;
            }
            accumulateProgressBuckets(code, item, orgSegs, businessDate);

            List<Map<String, Object>> itemTasks = tasksByItem.getOrDefault(code, List.of());
            Map<String, Object> card = buildItemCard(
                year, businessDate, code, cat, item, itemTasks, attCounts,
                bfRows, sjxhActiveCount, sjxhMonths, zgzlObligations);
            cards.add(card);
        }
        int segCompleted = orgSegs[0], segInFlight = orgSegs[1], segOverduePending = orgSegs[2], segPendingFill = orgSegs[3], segUnopened = orgSegs[4];
        int segTotal = segCompleted + segInFlight + segOverduePending + segPendingFill + segUnopened;

        List<Map<String, Object>> dimensions = new ArrayList<>();
        if (!"FILLER".equals(role))
        {
            for (CategoryDef c : CATEGORIES)
            {
                BigDecimal f = dimFull.get(c.id());
                BigDecimal d = dimDeduct.get(c.id());
                BigDecimal score = f.subtract(d);
                BigDecimal rate = f.signum() > 0 ? score.multiply(HUNDRED).divide(f, 1, RoundingMode.HALF_UP) : ZERO;
                var row = new LinkedHashMap<String, Object>();
                row.put("id", c.id());
                row.put("name", c.name());
                row.put("fullScore", f);
                row.put("currentScore", score);
                row.put("effectiveDeduct", d);
                row.put("scoreRate", rate);
                dimensions.add(row);
            }
        }

        var kpi = new LinkedHashMap<String, Object>();
        if (!"FILLER".equals(role))
        {
            kpi.put("fullScore", dec(orgSummary.get("fullScore")));
            kpi.put("tentativeScore", dec(orgSummary.get("tentativeScore")));
            kpi.put("confirmedScore", dec(orgSummary.get("confirmedScore")));
            kpi.put("confirmedFullScore", dec(orgSummary.get("confirmedFullScore")));
            kpi.put("totalDeduct", dec(orgSummary.get("totalDeduct")));
            kpi.put("completedBatches", segCompleted);
            kpi.put("expectedBatches", segTotal);
            kpi.put("pendingReviews", num(orgSummary.get("pendingReviews")));
            kpi.put("status", orgSummary.get("status"));
            kpi.put("scoreFrozen", summary.get("scoreFrozen"));
            kpi.put("manifestSealed", summary.get("manifestSealed"));
        }
        else
        {
            long alertCount = cards.stream().filter(c -> Boolean.TRUE.equals(c.get("hasAlert"))).count();
            long openedCount = cards.stream().filter(c -> !Boolean.TRUE.equals(c.get("allUnopened"))).count();
            kpi.put("assignedItemCount", cards.size());
            kpi.put("openedItemCount", openedCount);
            kpi.put("alertItemCount", alertCount);
            kpi.put("completedBatches", segCompleted);
            kpi.put("pendingBatches", segPendingFill);
            kpi.put("overduePendingBatches", segOverduePending);
            kpi.put("inFlightBatches", segInFlight);
            kpi.put("unopenedBatches", segUnopened);
        }

        var progressBar = new LinkedHashMap<String, Object>();
        progressBar.put("completed", segCompleted);
        progressBar.put("inFlight", segInFlight);
        progressBar.put("overduePending", segOverduePending);
        progressBar.put("pendingFill", segPendingFill);
        progressBar.put("unopened", segUnopened);
        progressBar.put("total", segTotal);

        var out = new LinkedHashMap<String, Object>();
        out.put("role", role);
        out.put("viewMode", "FILLER".equals(role) ? "FILLER" : "ORG");
        out.put("year", year);
        out.put("businessDate", businessDate.toString());
        out.put("notice", summary.get("notice"));
        out.put("orgId", orgId);
        out.put("orgCode", orgSummary.get("orgCode"));
        out.put("orgName", orgSummary.get("orgName"));
        out.put("orgs", orgOptions(selectableOrgs));
        out.put("selectedOrgId", orgId);
        out.put("kpi", kpi);
        out.put("progressBar", progressBar);
        out.put("dimensions", dimensions);
        out.put("items", cards);
        out.put("categories", categoryMeta());
        return out;
    }

    // ==================== 3. Dedicated Reviewer Dashboard (qc_admin) ====================
    private Map<String, Object> reviewerDashboard(int year, LocalDate businessDate)
    {
        scope.checkReviewRole();
        Long reviewerId = ShiroUtils.getUserId();
        if (reviewerId == null || verdicts.selectActiveReviewerWithoutLock(reviewerId) == null)
        {
            throw new UnauthorizedException("复核账号已停用或不再具有复核角色");
        }

        List<Map<String, Object>> rows = dashboard.selectReviewerTasks(year, reviewerId);
        int pendingCount = 0, completedCount = 0, urgentPendingCount = 0;
        int passZeroCount = 0, keepInitialCount = 0, manualIncreaseCount = 0, manualDecreaseCount = 0;
        int reCorrectedCount = 0, detectedCount = 0;
        BigDecimal annualCumulativeDeduct = ZERO;

        Map<String, Map<String, Object>> itemStats = new LinkedHashMap<>();
        List<Map<String, Object>> pendingList = new ArrayList<>();
        List<Map<String, Object>> completedList = new ArrayList<>();
        LocalDate yearCloseWarnDate = LocalDate.of(year, 11, 12);

        for (Map<String, Object> row : rows)
        {
            String status = String.valueOf(row.get("reviewStatus"));
            String itemCode = String.valueOf(row.get("itemCode"));
            String itemName = String.valueOf(row.get("itemName"));
            String phase = String.valueOf(row.get("assessmentPhase"));
            String scoringMode = String.valueOf(row.get("scoringMode"));
            boolean isStage = "STAGE".equals(phase);
            boolean isFinalAnnual = "ANNUAL_COUNT".equals(scoringMode) && "FINAL".equals(phase);
            BigDecimal initialDeduct = dec(row.get("initialDeduct"));

            Map<String, Object> itemAgg = itemStats.computeIfAbsent(itemCode, k -> {
                var m = new LinkedHashMap<String, Object>();
                m.put("itemCode", itemCode);
                m.put("itemName", itemName);
                m.put("pending", 0);
                m.put("passZero", 0);
                m.put("withDeduct", 0);
                return m;
            });

            if ("PENDING".equals(status))
            {
                pendingCount++;
                itemAgg.put("pending", ((Integer) itemAgg.get("pending")) + 1);
                LocalDate frozenDate = toLocalDate(row.get("frozenAt"));
                LocalDate assignedDate = toLocalDate(row.get("assignedAt"));
                boolean stageOverdue = isStage && frozenDate != null && ChronoUnit.DAYS.between(frozenDate, businessDate) > 10;
                boolean normalOverdue = !isStage && assignedDate != null && ChronoUnit.DAYS.between(assignedDate, businessDate) > 7;
                boolean nearYearSeal = !businessDate.isBefore(yearCloseWarnDate);
                boolean urgent = stageOverdue || normalOverdue || nearYearSeal;
                if (urgent) { urgentPendingCount++; }

                var p = new LinkedHashMap<String, Object>();
                p.put("reviewTaskId", row.get("reviewTaskId"));
                p.put("orgCode", row.get("orgCode"));
                p.put("orgName", row.get("orgName"));
                p.put("itemCode", itemCode);
                p.put("itemName", itemName);
                p.put("periodLabel", QcPeriodLabels.label(Objects.toString(row.get("periodKey"), "")));
                p.put("batch", row.get("batch"));
                p.put("assessmentPhase", phase);
                p.put("initialDeduct", initialDeduct);
                p.put("assignedAt", formatDateTime(row.get("assignedAt")));
                p.put("urgent", urgent);
                p.put("urgentReason", stageOverdue ? "阶段超10日" : nearYearSeal ? "临近年度收口" : normalOverdue ? "分派超7日" : "");
                pendingList.add(p);
            }
            else if ("COMPLETED".equals(status))
            {
                completedCount++;
                BigDecimal finalDeduct;
                if ("ANNUAL_COUNT".equals(scoringMode))
                {
                    var frozen = verdicts.selectFreezeById(lng(row.get("freezeId")));
                    var wf = workflowMapper.selectWorkflow(lng(row.get("taskId")));
                    finalDeduct = dec(annualResults.resolve(frozen, wf).get("effectiveDeduct"));
                }
                else
                {
                    finalDeduct = dec(row.get("effectiveDeduct"));
                }

                String bucket;
                String bucketLabel;
                int cmp = finalDeduct.compareTo(initialDeduct);
                if (cmp > 0)
                {
                    bucket = "MANUAL_INCREASE";
                    bucketLabel = "人工加扣";
                    manualIncreaseCount++;
                }
                else if (cmp < 0)
                {
                    bucket = "MANUAL_DECREASE";
                    bucketLabel = "人工调减";
                    manualDecreaseCount++;
                }
                else if (finalDeduct.signum() == 0 && initialDeduct.signum() == 0)
                {
                    bucket = "PASS_ZERO";
                    bucketLabel = "无扣分通过";
                    passZeroCount++;
                }
                else
                {
                    bucket = "KEEP_INITIAL";
                    bucketLabel = "维持初判扣分";
                    keepInitialCount++;
                }

                boolean reCorrected = row.get("previousVerdictId") != null;
                if (reCorrected) { reCorrectedCount++; }
                if (finalDeduct.signum() > 0)
                {
                    detectedCount++;
                    itemAgg.put("withDeduct", ((Integer) itemAgg.get("withDeduct")) + 1);
                }
                else
                {
                    itemAgg.put("passZero", ((Integer) itemAgg.get("passZero")) + 1);
                }
                // Exclude STAGE tasks from cumulative annual deduction to avoid double-counting with FINAL.
                if (!isStage)
                {
                    annualCumulativeDeduct = annualCumulativeDeduct.add(finalDeduct);
                }

                var done = new LinkedHashMap<String, Object>();
                done.put("reviewTaskId", row.get("reviewTaskId"));
                done.put("orgCode", row.get("orgCode"));
                done.put("orgName", row.get("orgName"));
                done.put("itemCode", itemCode);
                done.put("itemName", itemName);
                done.put("periodLabel", QcPeriodLabels.label(Objects.toString(row.get("periodKey"), "")));
                done.put("batch", row.get("batch"));
                done.put("assessmentPhase", phase);
                done.put("isStage", isStage);
                done.put("inheritsStage", isFinalAnnual);
                done.put("initialDeduct", initialDeduct);
                done.put("finalDeduct", finalDeduct);
                done.put("bucket", bucket);
                done.put("bucketLabel", bucketLabel);
                done.put("reCorrected", reCorrected);
                done.put("correctionReason", Objects.toString(row.get("correctionReason"), ""));
                done.put("completedAt", formatDateTime(row.get("completedAt") != null ? row.get("completedAt") : row.get("verdictAt")));
                done.put("sortTime", epochMillis(row.get("completedAt") != null ? row.get("completedAt") : row.get("verdictAt")));
                completedList.add(done);
            }
        }

        completedList.sort(Comparator.comparing((Map<String, Object> m) -> (Long) m.get("sortTime")).reversed()
            .thenComparing(m -> lng(m.get("reviewTaskId")), Comparator.reverseOrder()));
        completedList.forEach(m -> m.remove("sortTime"));

        int total = pendingCount + completedCount;
        BigDecimal completionRate = total > 0
            ? BigDecimal.valueOf(completedCount).multiply(HUNDRED).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP) : ZERO;
        BigDecimal detectionRate = completedCount > 0
            ? BigDecimal.valueOf(detectedCount).multiply(HUNDRED).divide(BigDecimal.valueOf(completedCount), 1, RoundingMode.HALF_UP) : ZERO;

        var kpi = new LinkedHashMap<String, Object>();
        kpi.put("pendingCount", pendingCount);
        kpi.put("completedCount", completedCount);
        kpi.put("totalCount", total);
        kpi.put("completionRate", completionRate);
        kpi.put("detectedCount", detectedCount);
        kpi.put("detectionRate", detectionRate);
        kpi.put("manualAdjustCount", manualIncreaseCount + manualDecreaseCount);
        kpi.put("manualIncreaseCount", manualIncreaseCount);
        kpi.put("manualDecreaseCount", manualDecreaseCount);
        kpi.put("reCorrectedCount", reCorrectedCount);
        kpi.put("urgentPendingCount", urgentPendingCount);
        kpi.put("annualCumulativeDeduct", annualCumulativeDeduct);

        List<Map<String, Object>> buckets = List.of(
            Map.of("key", "PASS_ZERO", "name", "无扣分通过", "value", passZeroCount),
            Map.of("key", "KEEP_INITIAL", "name", "维持初判扣分", "value", keepInitialCount),
            Map.of("key", "MANUAL_INCREASE", "name", "人工加扣", "value", manualIncreaseCount),
            Map.of("key", "MANUAL_DECREASE", "name", "人工调减", "value", manualDecreaseCount)
        );

        List<Map<String, Object>> itemChart = itemStats.values().stream()
            .sorted(Comparator.comparingInt((Map<String, Object> m) -> (Integer) m.get("pending")).reversed()
                .thenComparing(Comparator.comparingInt((Map<String, Object> m) ->
                    (Integer) m.get("pending") + (Integer) m.get("passZero") + (Integer) m.get("withDeduct")).reversed())
                .thenComparing(m -> String.valueOf(m.get("itemCode"))))
            .toList();

        var out = new LinkedHashMap<String, Object>();
        out.put("role", "REVIEWER");
        out.put("viewMode", "REVIEWER");
        out.put("year", year);
        out.put("businessDate", businessDate.toString());
        out.put("kpi", kpi);
        out.put("buckets", buckets);
        out.put("itemDistribution", itemChart);
        out.put("pendingTasks", pendingList);
        out.put("recentVerdicts", completedList);
        return out;
    }

    // ==================== 4. Per-Item Real-Time Indicator Cards (37 Items) ====================
    @SuppressWarnings("unchecked")
    private Map<String, Object> buildItemCard(int year, LocalDate businessDate, String code, CategoryDef cat,
                                              Map<String, Object> itemSummary, List<Map<String, Object>> tasks,
                                              Map<Long, Map<String, Integer>> attCounts,
                                              List<Map<String, Object>> bfRows, int sjxhActiveCount,
                                              List<Map<String, Object>> sjxhMonths,
                                              List<Map<String, Object>> zgzlObligations)
    {
        var card = new LinkedHashMap<String, Object>();
        card.put("itemCode", code);
        card.put("itemName", itemSummary.get("itemName"));
        card.put("categoryId", cat == null ? "" : cat.id());
        card.put("categoryName", cat == null ? "" : cat.name());
        card.put("fullScore", dec(itemSummary.get("fullScore")));
        card.put("currentScore", dec(itemSummary.get("currentScore")));
        card.put("effectiveDeduct", dec(itemSummary.get("effectiveDeduct")));
        card.put("status", itemSummary.get("status"));
        card.put("confirmed", itemSummary.get("confirmed"));

        boolean hasDeduct = dec(itemSummary.get("effectiveDeduct")).signum() > 0;
        boolean hasAlert = hasDeduct;
        boolean hasPendingFill = !Set.of("SJXH", "ZGZL", "PX", "ZHLC", "LZDG").contains(code)
            && tasks.stream().anyMatch(t -> !"STAGE".equals(t.get("assessmentPhase"))
                && isOpenAndUnfrozen(t, businessDate) && effectiveSubId(t) == null);
        boolean allUnopened = false;
        String headline = "";
        String tone = hasDeduct ? "danger" : "neutral";
        List<Map<String, Object>> blocks = new ArrayList<>();
        Map<String, Object> extra = new LinkedHashMap<>();

        switch (code)
        {
            case "MMSQ" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度核查", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened")))
                {
                    allUnopened = true;
                    headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）";
                }
                else if (t == null)
                {
                    headline = "暂未生成本年度任务";
                }
                else
                {
                    JSONObject vals = effectiveValues(t);
                    if (vals != null)
                    {
                        int ok = 0;
                        for (String k : MMSQ_BOOLEANS) { if (Boolean.TRUE.equals(vals.getBoolean(k))) { ok++; } }
                        b.put("metric", ok + " / 10 项已落实");
                        b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                        b.put("tone", ok == 10 ? "ok" : "danger");
                        headline = "策略落实 " + ok + " / 10";
                        if (ok < 10) { hasAlert = true; tone = "danger"; } else if (!hasDeduct) { tone = "ok"; }
                    }
                    else
                    {
                        fillEmptyState(b, t, businessDate, false);
                        headline = String.valueOf(b.get("stateLabel"));
                        if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; }
                    }
                }
                blocks.add(b);
            }
            case "MM" -> {
                List<Map<String, Object>> ord = tasks.stream().filter(t -> String.valueOf(t.get("periodKey")).contains("ORDINARY")).toList();
                List<Map<String, Object>> priv = tasks.stream().filter(t -> String.valueOf(t.get("periodKey")).contains("PRIVILEGED")).toList();
                Map<String, Object> ordBlock = mmTrackBlock("普通账号批次", ord, businessDate);
                Map<String, Object> privBlock = mmTrackBlock("特权账号批次", priv, businessDate);
                blocks.add(ordBlock);
                blocks.add(privBlock);
                headline = "普通 " + ordBlock.get("doneCount") + "/" + ord.size() + " · 特权 " + privBlock.get("doneCount") + "/" + priv.size();
                if ("danger".equals(ordBlock.get("tone")) || "danger".equals(privBlock.get("tone"))) { hasAlert = true; tone = "danger"; }
                else if (num(ordBlock.get("doneCount")) == ord.size() && num(privBlock.get("doneCount")) == priv.size() && !ord.isEmpty()) { tone = "ok"; }
                allUnopened = !tasks.isEmpty() && tasks.stream().allMatch(t -> isUnopened(t, businessDate));
            }
            case "ZHLC", "LZDG" -> {
                Map<String, Object> stageTask = findByPhase(tasks, "STAGE");
                Map<String, Object> finalTask = findByPhase(tasks, "FINAL");
                Map<String, Object> b = baseBlock("年度累计案例", stageTask != null ? stageTask : finalTask, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened")))
                {
                    allUnopened = true;
                    headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）";
                }
                else if (finalTask == null)
                {
                    headline = "暂未生成本年度任务";
                }
                else
                {
                    List<Map<String, Object>> recs = annualMaterials.selectRecords(lng(finalTask.get("taskId")));
                    List<Map<String, Object>> active = recs.stream().filter(r -> !truth(r.get("withdrawn"))).toList();
                    int cnt = active.size();
                    hasPendingFill = isOpenAndUnfrozen(finalTask, businessDate) && cnt < 5;
                    b.put("metric", cnt + " / 5 例");
                    b.put("detail", annualCountdownDetail(stageTask, finalTask, businessDate));
                    b.put("tone", cnt >= 5 && !hasDeduct ? "ok" : hasDeduct ? "danger" : "info");
                    headline = "已登记 " + cnt + " / 5 例";
                    if ("LZDG".equals(code))
                    {
                        boolean hasFalseLinkage = active.stream().anyMatch(r -> {
                            JSONObject v = parseJson(r.get("valuesJson"));
                            return v != null && Boolean.FALSE.equals(v.getBoolean("hr_linkage"));
                        });
                        boolean hasLinkageDeduct = hasComponentDeduct(itemSummary, "hr_linkage");
                        String linkageLabel;
                        String linkageTone;
                        if (hasFalseLinkage || hasLinkageDeduct)
                        {
                            linkageLabel = "未建立HR联动机制";
                            linkageTone = "danger";
                            hasAlert = true;
                            tone = "danger";
                        }
                        else if (cnt > 0)
                        {
                            linkageLabel = "已建立HR联动机制";
                            linkageTone = "ok";
                        }
                        else
                        {
                            linkageLabel = "HR联动机制待登记";
                            linkageTone = "neutral";
                        }
                        b.put("badge", linkageLabel);
                        b.put("badgeTone", linkageTone);
                    }
                    if (!hasAlert && cnt >= 5) { tone = "ok"; }
                }
                blocks.add(b);
            }
            case "RQJS" -> {
                for (Map<String, Object> t : tasks)
                {
                    Map<String, Object> b = baseBlock(quarterTitle(t), t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        JSONObject vals = effectiveValues(t);
                        if (vals != null)
                        {
                            b.put("metric", "已提交");
                            b.put("detail", "复审角色 " + objStr(vals.get("rqjs_roles"), "-") + " · 清理废弃 " + objStr(vals.get("rqjs_clean"), "-"));
                            b.put("tone", "ok");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "TQSC" -> {
                for (Map<String, Object> t : tasks)
                {
                    Map<String, Object> b = baseBlock(quarterTitle(t), t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        if (effectiveSubId(t) != null)
                        {
                            b.put("metric", "已提交");
                            b.put("detail", effectiveSubmittedDate(t));
                            b.put("tone", "ok");
                        }
                        else
                        {
                            // Alert red when within 3 days of normalDue, in grace period, or frozen missing.
                            fillEmptyState(b, t, businessDate, true);
                        }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "QXSC", "HFTL" -> {
                String dateField = "QXSC".equals(code) ? "review_date" : "drill_date";
                String actionLabel = "QXSC".equals(code) ? "审查" : "演练";
                LocalDate d1 = null, d2 = null;
                int doneRounds = 0;
                for (int idx = 0; idx < tasks.size(); idx++)
                {
                    Map<String, Object> t = tasks.get(idx);
                    Map<String, Object> b = baseBlock("第" + (idx + 1) + "轮", t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        JSONObject vals = effectiveValues(t);
                        if (vals != null)
                        {
                            doneRounds++;
                            LocalDate d = parseLocalDate(vals.getString(dateField));
                            if (idx == 0) { d1 = d; } else if (idx == 1) { d2 = d; }
                            b.put("metric", "已完成");
                            b.put("detail", actionLabel + "日 " + (d == null ? effectiveSubmittedDate(t) : d.toString()));
                            b.put("tone", "ok");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                }
                String gapText = "";
                String gapTone = "neutral";
                if (d1 != null && d2 != null)
                {
                    long days = ChronoUnit.DAYS.between(d1, d2);
                    boolean okGap = !d2.isBefore(d1.plusMonths(6));
                    gapText = "两轮间隔 " + days + " 天" + (okGap ? "（满6个月）" : "（不足6个月）");
                    gapTone = okGap ? "ok" : "danger";
                    if (!okGap) { hasAlert = true; tone = "danger"; }
                }
                else if (d1 != null)
                {
                    long days = ChronoUnit.DAYS.between(d1, businessDate);
                    boolean over6m = !businessDate.isBefore(d1.plusMonths(6));
                    gapText = "距第1轮已过 " + Math.max(0, days) + " 天" + (over6m ? "（已满6个月，请安排第2轮）" : "");
                    gapTone = over6m ? "warn" : "info";
                    if (over6m) { hasAlert = true; if (!"danger".equals(tone)) { tone = "warn"; } }
                }
                extra.put("gapText", gapText);
                extra.put("gapTone", gapTone);
                headline = "已完成 " + doneRounds + " / " + tasks.size() + " 轮" + (gapText.isEmpty() ? "" : " · " + gapText);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "QDB" -> {
                for (int idx = 0; idx < tasks.size(); idx++)
                {
                    Map<String, Object> t = tasks.get(idx);
                    Map<String, Object> b = baseBlock(idx == 0 ? "上半年" : "下半年", t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        JSONObject vals = effectiveValues(t);
                        Long sid = effectiveSubId(t);
                        if (vals != null)
                        {
                            long tot = vals.getLongValue("total");
                            long cls = vals.getLongValue("closed");
                            String rate = tot > 0
                                ? BigDecimal.valueOf(cls).multiply(HUNDRED).divide(BigDecimal.valueOf(tot), 1, RoundingMode.HALF_UP) + "%"
                                : "0%";
                            boolean hasRep = attCount(attCounts, sid, "report") > 0;
                            b.put("metric", "闭环率 " + rate);
                            b.put("detail", "工单 " + cls + "/" + tot + " · 报告" + (hasRep ? "已传" : "未传"));
                            b.put("tone", hasRep ? "ok" : "danger");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "CXBG" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度程序变更", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened")))
                {
                    allUnopened = true;
                    headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）";
                }
                else if (t == null)
                {
                    headline = "暂未生成本年度任务";
                }
                else
                {
                    Long sid = effectiveSubId(t);
                    if (sid != null)
                    {
                        boolean hasList = attCount(attCounts, sid, "list") > 0;
                        int sampleFiles = attCount(attCounts, sid, "samples");
                        b.put("metric", "清单" + (hasList ? "已上传" : "未上传") + " · 样本" + (sampleFiles > 0 ? "已上传(" + sampleFiles + "个文件)" : "未上传"));
                        b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                        b.put("tone", hasList && sampleFiles > 0 ? "ok" : "danger");
                        headline = String.valueOf(b.get("metric"));
                        if (!hasList || sampleFiles == 0) { hasAlert = true; tone = "danger"; } else if (!hasDeduct) { tone = "ok"; }
                    }
                    else
                    {
                        fillEmptyState(b, t, businessDate, false);
                        headline = String.valueOf(b.get("stateLabel"));
                        if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; }
                    }
                }
                blocks.add(b);
            }
            case "BGBD" -> {
                for (Map<String, Object> t : tasks)
                {
                    Map<String, Object> b = baseBlock(quarterTitle(t), t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        JSONObject vals = effectiveValues(t);
                        if (vals != null)
                        {
                            long chg = vals.getLongValue("bgbd_chg");
                            long chk = vals.getLongValue("bgbd_chk");
                            String rate = chg > 0
                                ? BigDecimal.valueOf(chk).multiply(HUNDRED).divide(BigDecimal.valueOf(chg), 1, RoundingMode.HALF_UP) + "%"
                                : "0%";
                            boolean low = chg > 0 && chk * 10 < chg;
                            b.put("metric", "变更 " + chg + " · 抽查 " + rate);
                            b.put("detail", "抽查 " + chk + " 笔");
                            b.put("tone", low ? "warn" : "ok");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "PZBG" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度配置变更台账", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    Long sid = effectiveSubId(t);
                    if (sid != null)
                    {
                        boolean has = attCount(attCounts, sid, "ledger") > 0;
                        b.put("metric", has ? "台账已上传" : "缺台账附件");
                        b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                        b.put("tone", has ? "ok" : "danger");
                        headline = has ? "更新日 " + effectiveSubmittedDate(t) : "缺台账附件";
                        if (!has) { hasAlert = true; tone = "danger"; } else if (!hasDeduct) { tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; } }
                }
                blocks.add(b);
            }
            case "BF" -> {
                int received = 0;
                String latestMonth = "暂无";
                for (Map<String, Object> r : bfRows)
                {
                    String bm = String.valueOf(r.get("businessMonth"));
                    String label = bm.length() == 6 ? Integer.parseInt(bm.substring(4)) + "月" : bm;
                    LocalDate open = toLocalDate(r.get("openingDate"));
                    boolean unopen = open != null && businessDate.isBefore(open);
                    var b = new LinkedHashMap<String, Object>();
                    b.put("title", label);
                    b.put("unopened", unopen);
                    if (unopen)
                    {
                        long d = ChronoUnit.DAYS.between(businessDate, open);
                        b.put("daysUntilOpen", d);
                        b.put("openDate", open.toString());
                        b.put("stateLabel", "未开启");
                        b.put("tone", "muted");
                    }
                    else if (r.get("appliedMailId") != null || r.get("frozenSubId") != null)
                    {
                        received++;
                        latestMonth = bm.length() == 6 ? bm.substring(0, 4) + "-" + bm.substring(4) : bm;
                        boolean reviewedDeduct = "COMPLETED".equals(r.get("reviewStatus")) && dec(r.get("reviewEffectiveDeduct")).signum() > 0;
                        b.put("metric", reviewedDeduct ? "复核扣分" : "已收报");
                        b.put("detail", formatDateOnly(r.get("appliedReceivedAt")));
                        b.put("tone", reviewedDeduct ? "danger" : "ok");
                    }
                    else if (num(r.get("unresolvedQuarantines")) > 0)
                    {
                        b.put("metric", "超20MB隔离");
                        b.put("tone", "danger");
                        hasAlert = true;
                    }
                    else if (r.get("freezeId") != null)
                    {
                        b.put("metric", "缺报");
                        b.put("tone", "danger");
                        hasAlert = true;
                    }
                    else
                    {
                        LocalDate bfNormal = toLocalDate(r.get("normalDueDate"));
                        LocalDate bfFinal = toFinalDue(r);
                        if (bfFinal != null && businessDate.isAfter(bfFinal))
                        {
                            b.put("metric", "已逾期（待冻结）");
                            b.put("detail", "最终截止 " + bfFinal);
                            b.put("tone", "danger");
                            hasAlert = true;
                        }
                        else if (bfNormal != null && businessDate.isAfter(bfNormal))
                        {
                            b.put("metric", "补交期未交");
                            b.put("detail", bfFinal == null ? "" : "最终截止 " + bfFinal);
                            b.put("tone", "warn");
                        }
                        else
                        {
                            b.put("metric", "待收报");
                            b.put("detail", bfNormal == null ? "" : "截止 " + bfNormal);
                            b.put("tone", "info");
                        }
                    }
                    blocks.add(b);
                }
                headline = "已收报 " + received + " / " + Math.max(bfRows.size(), 12) + " 月 · 最近 " + latestMonth;
                if (hasAlert) { tone = "danger"; } else if (received == 12) { tone = "ok"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "BFYX" -> {
                for (Map<String, Object> t : tasks)
                {
                    Map<String, Object> b = baseBlock(quarterTitle(t), t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        JSONObject vals = effectiveValues(t);
                        if (vals != null)
                        {
                            b.put("metric", effectiveSubmittedDate(t));
                            b.put("detail", "方式：" + Objects.toString(vals.getString("bfyx_way"), "已提交"));
                            b.put("tone", "ok");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "PPL" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度批处理管理", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    Long sid = effectiveSubId(t);
                    if (sid != null)
                    {
                        boolean has7 = attCount(attCounts, sid, "register") > 0;
                        boolean has8 = attCount(attCounts, sid, "sheet") > 0;
                        JSONObject vals = effectiveValues(t);
                        var rows = vals == null ? null : vals.getJSONArray("rows");
                        int rowCnt = rows == null ? 0 : rows.size();
                        boolean legacyFiveCol = rowCnt > 0 && rows.stream()
                            .allMatch(raw -> raw instanceof JSONArray row && row.size() == 5);
                        long quarters = rows == null ? 0 : rows.stream()
                            .filter(raw -> raw instanceof JSONArray row && row.size() == 6 && row.get(5) instanceof String ids && !ids.isBlank())
                            .count();
                        if (legacyFiveCol)
                        {
                            boolean complete = has7 && has8 && !hasDeduct;
                            b.put("metric", "表7" + (has7 ? "已传" : "缺失") + " · 表8" + (has8 ? "已传（旧版 " + rowCnt + " 行）" : "缺失"));
                            b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                            b.put("tone", complete ? "ok" : "danger");
                            headline = String.valueOf(b.get("metric"));
                            if (!complete) { hasAlert = true; tone = "danger"; } else { tone = "ok"; }
                        }
                        else
                        {
                            boolean complete = has7 && has8 && quarters >= 4 && !hasDeduct;
                            b.put("metric", "表7" + (has7 ? "已传" : "缺失") + " · 表8已传 " + quarters + " / 4 季");
                            b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                            b.put("tone", complete ? "ok" : "danger");
                            headline = String.valueOf(b.get("metric"));
                            if (!complete) { hasAlert = true; tone = "danger"; } else { tone = "ok"; }
                        }
                    }
                    else { fillEmptyState(b, t, businessDate, false); headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; } }
                }
                blocks.add(b);
            }
            case "SJXG" -> {
                int doneMonths = 0;
                Map<String, Object> m10SampleBlock = null;
                for (Map<String, Object> t : tasks)
                {
                    String pk = String.valueOf(t.get("periodKey"));
                    String mLabel = pk.contains("-M") ? Integer.parseInt(pk.substring(pk.lastIndexOf("-M") + 2)) + "月" : pk;
                    Map<String, Object> b = baseBlock(mLabel, t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        Long sid = effectiveSubId(t);
                        if (sid != null && attCount(attCounts, sid, "review") > 0)
                        {
                            doneMonths++;
                            boolean reviewed = "COMPLETED".equals(t.get("reviewStatus"));
                            b.put("metric", reviewed ? "已复核" : "已上传");
                            b.put("detail", effectiveSubmittedDate(t));
                            b.put("tone", "ok");
                        }
                        else if (sid != null)
                        {
                            b.put("metric", "缺复核记录");
                            b.put("tone", "danger");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                    if (pk.endsWith("-M10"))
                    {
                        m10SampleBlock = baseBlock("年度3例样本", t, businessDate);
                        if (!Boolean.TRUE.equals(m10SampleBlock.get("unopened")))
                        {
                            Long sid = effectiveSubId(t);
                            if (sid != null)
                            {
                                boolean hasSamples = attCount(attCounts, sid, "samples") > 0;
                                m10SampleBlock.put("metric", hasSamples ? "已上传" : "未上传");
                                m10SampleBlock.put("detail", effectiveSubmittedDate(t));
                                m10SampleBlock.put("tone", hasSamples ? "ok" : "danger");
                            }
                            else { fillEmptyState(m10SampleBlock, t, businessDate, false); }
                        }
                    }
                }
                if (m10SampleBlock != null) { blocks.add(m10SampleBlock); }
                headline = "月度上报 " + doneMonths + " / " + tasks.size() + " 月";
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                else if (doneMonths == tasks.size() && !tasks.isEmpty()) { tone = "ok"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "ZCMX" -> {
                String[][] tables = {
                    {"zcmx_server", "服务器明细表"},
                    {"zcmx_database", "数据库明细表"},
                    {"zcmx_network", "网络设备明细表"},
                    {"zcmx_application", "应用系统明细表"}
                };
                // Determine latest due/frozen quarter task to judge staleness.
                Map<String, Object> latestDueTask = null;
                for (Map<String, Object> t : tasks)
                {
                    LocalDate fd = toFinalDue(t);
                    if (t.get("freezeId") != null || (fd != null && businessDate.isAfter(fd)))
                    {
                        latestDueTask = t;
                    }
                }
                int okTables = 0;
                for (String[] pair : tables)
                {
                    String fk = pair[0], title = pair[1];
                    String latestDate = null;
                    Long latestTaskId = null;
                    for (Map<String, Object> t : tasks)
                    {
                        Long sid = effectiveSubId(t);
                        if (sid != null && attCount(attCounts, sid, fk) > 0)
                        {
                            latestDate = effectiveSubmittedDate(t);
                            latestTaskId = lng(t.get("taskId"));
                        }
                    }
                    var b = new LinkedHashMap<String, Object>();
                    b.put("title", title);
                    b.put("unopened", false);
                    if (latestDate == null)
                    {
                        if (latestDueTask != null)
                        {
                            b.put("metric", "缺报");
                            b.put("tone", "danger");
                            hasAlert = true;
                        }
                        else
                        {
                            b.put("metric", "待首次上传");
                            b.put("tone", "info");
                        }
                    }
                    else
                    {
                        boolean stale = latestDueTask != null && !Objects.equals(latestTaskId, lng(latestDueTask.get("taskId")));
                        b.put("metric", latestDate);
                        b.put("detail", stale ? "已过期/上季缺报" : "最新有效");
                        b.put("tone", stale ? "danger" : "ok");
                        if (stale) { hasAlert = true; } else { okTables++; }
                    }
                    blocks.add(b);
                }
                headline = "四表最新有效 " + okTables + " / 4";
                if (hasAlert) { tone = "danger"; } else if (okTables == 4) { tone = "ok"; }
                allUnopened = !tasks.isEmpty() && tasks.stream().allMatch(t -> isUnopened(t, businessDate));
            }
            case "FLFJ" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("分类分级年度复审", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    JSONObject vals = effectiveValues(t);
                    Long sid = effectiveSubId(t);
                    if (vals != null)
                    {
                        boolean rev = Boolean.TRUE.equals(vals.getBoolean("reviewed"));
                        boolean upd = Boolean.TRUE.equals(vals.getBoolean("updated"));
                        boolean hasDir = attCount(attCounts, sid, "directory_version") > 0;
                        if (!rev)
                        {
                            b.put("metric", "未开展复审");
                            b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                            b.put("tone", "danger");
                            headline = "未开展复审";
                            hasAlert = true;
                            tone = "danger";
                        }
                        else
                        {
                            boolean ok = upd && hasDir && !hasDeduct;
                            b.put("metric", "复审提交 " + effectiveSubmittedDate(t));
                            b.put("detail", upd ? ("已按制度调整" + (hasDir ? "（目录已传）" : "（缺更新目录）")) : "未按制度调整");
                            b.put("tone", ok ? "ok" : "danger");
                            headline = String.valueOf(b.get("metric"));
                            if (!ok) { hasAlert = true; tone = "danger"; } else { tone = "ok"; }
                        }
                    }
                    else { fillEmptyState(b, t, businessDate, false); headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; } }
                }
                blocks.add(b);
            }
            case "FJBS" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("三大系统分级标识", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    Long sid = effectiveSubId(t);
                    if (sid != null)
                    {
                        boolean his = attCount(attCounts, sid, "fjbs_his") > 0;
                        boolean emr = attCount(attCounts, sid, "fjbs_emr") > 0;
                        boolean lis = attCount(attCounts, sid, "fjbs_lis") > 0;
                        int cnt = (his ? 1 : 0) + (emr ? 1 : 0) + (lis ? 1 : 0);
                        b.put("metric", cnt + " / 3 系统已上传");
                        b.put("detail", "HIS" + mark(his) + " EMR" + mark(emr) + " LIS" + mark(lis) + " · " + effectiveSubmittedDate(t));
                        b.put("tone", cnt == 3 ? "ok" : "danger");
                        headline = cnt + " / 3 系统已传";
                        if (cnt < 3) { hasAlert = true; tone = "danger"; } else if (!hasDeduct) { tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; } }
                }
                blocks.add(b);
            }
            case "PLDC" -> {
                for (Map<String, Object> t : tasks)
                {
                    Map<String, Object> b = baseBlock(quarterTitle(t), t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        JSONObject vals = effectiveValues(t);
                        Long sid = effectiveSubId(t);
                        if (vals != null)
                        {
                            long cnt = vals.getLongValue("pldc_cnt");
                            boolean hasLedger = attCount(attCounts, sid, "pldc_ledger") > 0;
                            b.put("metric", cnt == 0 ? "零报备" : "导出 " + cnt + " 笔");
                            b.put("detail", cnt == 0 ? effectiveSubmittedDate(t) : "台账" + (hasLedger ? "已传" : "缺失"));
                            b.put("tone", (cnt == 0 || hasLedger) ? "ok" : "danger");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "DWTG" -> {
                Map<String, Object> q4Audit = null;
                for (Map<String, Object> t : tasks)
                {
                    String qt = quarterTitle(t);
                    Map<String, Object> b = baseBlock(qt, t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        JSONObject vals = effectiveValues(t);
                        Long sid = effectiveSubId(t);
                        if (vals != null)
                        {
                            long outCnt = vals.getLongValue("dwtg_out");
                            long authCnt = vals.getLongValue("dwtg_auth");
                            boolean hasLedger = attCount(attCounts, sid, "dwtg_ledger") > 0;
                            b.put("metric", (outCnt + authCnt == 0) ? "零报备" : "提供" + outCnt + "/委托" + authCnt);
                            b.put("detail", effectiveSubmittedDate(t) + (outCnt + authCnt > 0 ? " · 台账" + (hasLedger ? "已传" : "缺") : ""));
                            b.put("tone", (outCnt + authCnt == 0 || hasLedger) ? "ok" : "danger");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                    if ("Q4".equals(qt))
                    {
                        q4Audit = baseBlock("受托方年度审计", t, businessDate);
                        if (!Boolean.TRUE.equals(q4Audit.get("unopened")))
                        {
                            Long sid = effectiveSubId(t);
                            if (sid != null)
                            {
                                boolean hasAudit = attCount(attCounts, sid, "dwtg_audit") > 0;
                                q4Audit.put("metric", hasAudit ? "已上传" : "未上传");
                                q4Audit.put("detail", effectiveSubmittedDate(t));
                                q4Audit.put("tone", hasAudit ? "ok" : "danger");
                            }
                            else { fillEmptyState(q4Audit, t, businessDate, false); }
                        }
                    }
                }
                if (q4Audit != null) { blocks.add(q4Audit); }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "QXQD" -> {
                Map<String, Object> q4Pub = null;
                for (Map<String, Object> t : tasks)
                {
                    String qt = quarterTitle(t);
                    Map<String, Object> b = baseBlock(qt, t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        JSONObject vals = effectiveValues(t);
                        Long sid = effectiveSubId(t);
                        if (vals != null)
                        {
                            long over = vals.getLongValue("overdues");
                            long cnt = vals.getLongValue("qxqd_cnt");
                            boolean hasLedger = attCount(attCounts, sid, "qxqd_ledger") > 0;
                            b.put("metric", "超期 " + over + " 笔");
                            b.put("detail", "请求" + cnt + " · 台账" + (hasLedger ? "已传" : (cnt == 0 ? "零报备" : "未传")));
                            b.put("tone", over > 0 || (cnt > 0 && !hasLedger) ? "danger" : "ok");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                    if ("Q4".equals(qt))
                    {
                        q4Pub = baseBlock("渠道年度公示", t, businessDate);
                        if (!Boolean.TRUE.equals(q4Pub.get("unopened")))
                        {
                            Long sid = effectiveSubId(t);
                            if (sid != null)
                            {
                                boolean hasPub = attCount(attCounts, sid, "qxqd_pub") > 0;
                                q4Pub.put("metric", hasPub ? "已上传" : "未上传");
                                q4Pub.put("detail", effectiveSubmittedDate(t));
                                q4Pub.put("tone", hasPub ? "ok" : "danger");
                            }
                            else { fillEmptyState(q4Pub, t, businessDate, false); }
                        }
                    }
                }
                if (q4Pub != null) { blocks.add(q4Pub); }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "SJXH" -> {
                var b = new LinkedHashMap<String, Object>();
                b.put("title", year + "考核年销毁事件");
                b.put("unopened", false);
                b.put("metric", sjxhActiveCount + " 条有效记录");
                b.put("detail", sjxhMonths.isEmpty() ? "默认无销毁事件（常驻入口随时可报）" : "已生成 " + sjxhMonths.size() + " 笔销毁检查任务");
                b.put("tone", hasDeduct ? "danger" : "ok");
                blocks.add(b);
                Map<String, Integer> monthCounts = new LinkedHashMap<>();
                Map<String, Integer> monthFrozen = new LinkedHashMap<>();
                for (Map<String, Object> m : sjxhMonths)
                {
                    String ym = String.valueOf(m.get("submissionMonth"));
                    monthCounts.merge(ym, Math.max(1, num(m.get("eventCount"))), Integer::sum);
                    if ("已冻结".equals(m.get("taskStatus"))) { monthFrozen.merge(ym, 1, Integer::sum); }
                }
                for (var entry : monthCounts.entrySet())
                {
                    String ym = entry.getKey();
                    int cnt = entry.getValue();
                    int frz = monthFrozen.getOrDefault(ym, 0);
                    var mb = new LinkedHashMap<String, Object>();
                    mb.put("title", ym);
                    mb.put("unopened", false);
                    mb.put("metric", cnt + " 笔");
                    mb.put("detail", frz > 0 ? "已即刻冻结" : "待归档");
                    mb.put("tone", frz > 0 ? "ok" : "info");
                    blocks.add(mb);
                }
                headline = "本考核年已有 " + sjxhActiveCount + " 条销毁记录";
                if (!hasDeduct) { tone = "ok"; }
            }
            case "SMCN" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度保密承诺书", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    JSONObject vals = effectiveValues(t);
                    if (vals != null)
                    {
                        long should = vals.getLongValue("should");
                        long signed = vals.getLongValue("signed");
                        BigDecimal rate = should > 0
                            ? BigDecimal.valueOf(signed).multiply(HUNDRED).divide(BigDecimal.valueOf(should), 1, RoundingMode.HALF_UP) : ZERO;
                        b.put("metric", "签署率 " + rate + "%");
                        b.put("detail", signed + " / " + should + " 人");
                        b.put("tone", rate.compareTo(HUNDRED) == 0 && should > 0 ? "ok" : "danger");
                        headline = "签署率 " + rate + "%";
                        if (should == 0 || signed < should) { hasAlert = true; tone = "danger"; } else if (!hasDeduct) { tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; } }
                }
                blocks.add(b);
            }
            case "PX" -> {
                Map<String, Object> finalTask = findByPhase(tasks, "FINAL");
                if (finalTask == null)
                {
                    var b = baseBlock("年度数据安全培训", null, businessDate);
                    blocks.add(b);
                    headline = "暂未生成本年度任务";
                }
                else
                {
                    List<Map<String, Object>> recs = annualMaterials.selectRecords(lng(finalTask.get("taskId")));
                    List<Map<String, Object>> active = recs.stream().filter(r -> !truth(r.get("withdrawn"))).toList();
                    hasPendingFill = isOpenAndUnfrozen(finalTask, businessDate) && active.isEmpty();
                    for (int i = 0; i < 2; i++)
                    {
                        var b = new LinkedHashMap<String, Object>();
                        b.put("title", "第" + (i + 1) + "场培训");
                        b.put("unopened", false);
                        if (i < active.size())
                        {
                            Map<String, Object> rec = active.get(i);
                            JSONObject vals = parseJson(rec.get("valuesJson"));
                            String topic = vals == null ? "" : Objects.toString(vals.getString("topic"), "");
                            String dt = vals == null ? "" : Objects.toString(vals.getString("date"), "");
                            b.put("metric", "✓ 已上传");
                            b.put("detail", (dt.isEmpty() ? "" : dt + " · ") + (topic.isEmpty() ? "已登记" : topic));
                            b.put("tone", "ok");
                        }
                        else
                        {
                            b.put("metric", "待上传");
                            b.put("detail", "全年需完成2场");
                            b.put("tone", "info");
                        }
                        blocks.add(b);
                    }
                    headline = "已完成 " + active.size() + " / 2 场" + (active.size() > 2 ? "（另有 " + (active.size() - 2) + " 场）" : "");
                    if (!hasDeduct && active.size() >= 2) { tone = "ok"; }
                }
            }
            case "NBDB" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("数据安全内部审计", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    JSONObject vals = effectiveValues(t);
                    if (vals != null)
                    {
                        boolean conducted = Boolean.TRUE.equals(vals.getBoolean("conducted"));
                        if (!conducted)
                        {
                            b.put("metric", "未开展内部审计");
                            b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                            b.put("tone", "danger");
                            headline = "未开展（0/9）";
                            hasAlert = true;
                            tone = "danger";
                        }
                        else if ("COMPLETED".equals(t.get("reviewStatus")))
                        {
                            int covered = nbdbReviewedCoveredCount(t.get("reviewComponentDetailJson"));
                            b.put("metric", "覆盖 " + covered + " / 9");
                            b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                            // Reviewed: green (per user spec, no self-report label).
                            b.put("tone", "ok");
                            headline = "覆盖 " + covered + " / 9";
                            if (!hasDeduct) { tone = "ok"; }
                        }
                        else
                        {
                            int covered = Math.max(0, Math.min(9, vals.getIntValue("coverage_count")));
                            b.put("metric", "覆盖 " + covered + " / 9");
                            b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                            // Before review completion: yellow (per user spec, no self-report label).
                            b.put("tone", "warn");
                            headline = "覆盖 " + covered + " / 9";
                            if (!hasDeduct) { tone = "warn"; }
                        }
                    }
                    else { fillEmptyState(b, t, businessDate, false); headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; } }
                }
                blocks.add(b);
            }
            case "YJYA" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("应急预案与年度评估", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    Long sid = effectiveSubId(t);
                    if (sid != null)
                    {
                        boolean hasPlan = attCount(attCounts, sid, "yjya_plan") > 0;
                        boolean hasEval = attCount(attCounts, sid, "yjya_eval") > 0;
                        String dt = effectiveSubmittedDate(t);
                        b.put("metric", "预案" + (hasPlan ? "已传(" + dt + ")" : "未传") + " · 评估" + (hasEval ? "已传" : "未传"));
                        b.put("tone", hasPlan && hasEval ? "ok" : "danger");
                        headline = hasPlan && hasEval ? "提交日 " + dt : String.valueOf(b.get("metric"));
                        if (!hasPlan || !hasEval) { hasAlert = true; tone = "danger"; } else if (!hasDeduct) { tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; } }
                }
                blocks.add(b);
            }
            case "LXRQD" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("应急联系人清单", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    Long sid = effectiveSubId(t);
                    if (sid != null)
                    {
                        boolean hasList = attCount(attCounts, sid, "lxr_list") > 0;
                        boolean hasShot = attCount(attCounts, sid, "lxr_shot") > 0;
                        String dt = effectiveSubmittedDate(t);
                        b.put("metric", "清单" + (hasList ? dt : "未传") + " · 公示截图" + (hasShot ? "已传" : "未传"));
                        b.put("tone", hasList && hasShot ? "ok" : "danger");
                        headline = String.valueOf(b.get("metric"));
                        if (!hasList || !hasShot) { hasAlert = true; tone = "danger"; } else if (!hasDeduct) { tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; } }
                }
                blocks.add(b);
            }
            case "YL" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度应急/容灾演练", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    JSONObject vals = effectiveValues(t);
                    boolean inQ4 = !businessDate.isBefore(LocalDate.of(year, 10, 1));
                    if (vals != null && Boolean.TRUE.equals(vals.getBoolean("performed")))
                    {
                        String dt = Objects.toString(vals.getString("date"), effectiveSubmittedDate(t));
                        b.put("metric", "已开展演练");
                        b.put("detail", "演练日 " + dt);
                        b.put("tone", "ok");
                        headline = "已演练（" + dt + "）";
                        if (!hasDeduct) { tone = "ok"; }
                    }
                    else
                    {
                        b.put("metric", vals != null ? "未开展演练" : (t.get("freezeId") != null ? "缺报" : "尚未开展"));
                        b.put("tone", (inQ4 || t.get("freezeId") != null || vals != null) ? "danger" : "info");
                        headline = String.valueOf(b.get("metric"));
                        if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; }
                    }
                }
                blocks.add(b);
            }
            case "SLCS" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("漏洞扫描与渗透测试", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { allUnopened = true; headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { headline = "暂未生成本年度任务"; }
                else
                {
                    JSONObject vals = effectiveValues(t);
                    Long sid = effectiveSubId(t);
                    if (vals != null)
                    {
                        long openVulns = vals.getLongValue("open_vulnerabilities");
                        boolean hasClosed = attCount(attCounts, sid, "closed") > 0;
                        b.put("metric", "未闭环漏洞 " + openVulns + " 个");
                        b.put("detail", "提交日 " + effectiveSubmittedDate(t) + " · 闭环记录" + (hasClosed ? "已传" : "未传"));
                        b.put("tone", openVulns > 0 ? "danger" : "ok");
                        headline = "未闭环 " + openVulns + " · 闭环记录" + (hasClosed ? "已传" : "未传");
                        if (openVulns > 0) { hasAlert = true; tone = "danger"; } else if (!hasDeduct) { tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { hasAlert = true; tone = "danger"; } }
                }
                blocks.add(b);
            }
            case "AQSB" -> {
                for (Map<String, Object> t : tasks)
                {
                    Map<String, Object> b = baseBlock(quarterTitle(t), t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        Long sid = effectiveSubId(t);
                        if (sid != null)
                        {
                            boolean shot = attCount(attCounts, sid, "aqsb_shot") > 0;
                            boolean rec = attCount(attCounts, sid, "aqsb_rec") > 0;
                            b.put("metric", "更新" + mark(shot) + " 留痕" + mark(rec));
                            b.put("detail", effectiveSubmittedDate(t));
                            b.put("tone", shot && rec ? "ok" : "danger");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "JFHP", "CJXJ", "FWQY" -> {
                for (Map<String, Object> t : tasks)
                {
                    Map<String, Object> b = baseBlock(quarterTitle(t), t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        if (effectiveSubId(t) != null)
                        {
                            b.put("metric", "已上报");
                            b.put("detail", effectiveSubmittedDate(t));
                            b.put("tone", "ok");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "RB" -> {
                for (Map<String, Object> t : tasks)
                {
                    String qt = t.get("rbQuarter") != null ? "Q" + t.get("rbQuarter") : quarterTitle(t);
                    Map<String, Object> b = baseBlock(qt, t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        int expected = t.get("rbExpectedReports") == null ? 0 : num(t.get("rbExpectedReports"));
                        JSONObject vals = effectiveValues(t);
                        if (vals != null)
                        {
                            int present = vals.getIntValue("present_reports");
                            int majExp = vals.getIntValue("major_expected");
                            int majCls = vals.getIntValue("major_closed");
                            String rate = expected > 0
                                ? BigDecimal.valueOf(present).multiply(HUNDRED).divide(BigDecimal.valueOf(expected), 0, RoundingMode.HALF_UP) + "%"
                                : "-";
                            boolean majorRed = majCls < majExp;
                            b.put("metric", "报送 " + present + "/" + expected + " (" + rate + ")");
                            b.put("detail", "重大问题 " + majCls + "/" + majExp);
                            b.put("majorAlert", majorRed);
                            b.put("tone", majorRed || (t.get("freezeId") != null && present < expected) ? "danger" : "ok");
                        }
                        else
                        {
                            fillEmptyState(b, t, businessDate, false);
                            if (expected > 0) { b.put("detail", "应报 " + expected + " 件"); }
                        }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "YSXM" -> {
                for (int idx = 0; idx < tasks.size(); idx++)
                {
                    Map<String, Object> t = tasks.get(idx);
                    Map<String, Object> b = baseBlock(idx == 0 ? "第1批（年初）" : "第2批（年终）", t, businessDate);
                    if (!Boolean.TRUE.equals(b.get("unopened")))
                    {
                        JSONObject vals = effectiveValues(t);
                        if (vals != null)
                        {
                            boolean prog = Boolean.TRUE.equals(vals.getBoolean("has_progress"));
                            boolean bud = Boolean.TRUE.equals(vals.getBoolean("has_budget_execution"));
                            b.put("metric", effectiveSubmittedDate(t));
                            b.put("detail", "进展" + mark(prog) + " 预算" + mark(bud));
                            b.put("tone", prog && bud ? "ok" : "danger");
                        }
                        else { fillEmptyState(b, t, businessDate, false); }
                    }
                    blocks.add(b);
                }
                headline = quarterHeadline(blocks);
                if (anyTone(blocks, "danger")) { hasAlert = true; tone = "danger"; }
                allUnopened = allBlocksUnopened(blocks);
            }
            case "ZGZL" -> {
                Map<Long, Map<String, Object>> taskById = new HashMap<>();
                for (Map<String, Object> t : tasks) { taskById.put(lng(t.get("taskId")), t); }
                int pendingYellow = 0, dueSoonRed = 0, overdueRed = 0, deferredCount = 0;
                for (Map<String, Object> ob : zgzlObligations)
                {
                    String obStatus = String.valueOf(ob.get("obligationStatus"));
                    if ("CANCELLED".equals(obStatus)) { continue; }
                    if ("DEFERRED".equals(obStatus)) { deferredCount++; continue; }
                    Long tid = ob.get("taskId") == null ? null : lng(ob.get("taskId"));
                    Map<String, Object> t = tid == null ? null : taskById.get(tid);
                    if ("ACTIVE".equals(obStatus) && t != null && t.get("freezeId") == null && effectiveSubId(t) == null)
                        hasPendingFill = true;
                    LocalDate due = toLocalDate(ob.get("dueDate"));
                    String tStatus = t == null ? Objects.toString(ob.get("taskStatus"), "待填报") : String.valueOf(t.get("taskStatus"));
                    if ("待填报".equals(tStatus))
                    {
                        if (due != null && businessDate.isAfter(due)) { overdueRed++; }
                        else if (due != null && ChronoUnit.DAYS.between(businessDate, due) <= 3) { dueSoonRed++; }
                        else { pendingYellow++; }
                    }
                    else if ("已冻结缺报".equals(tStatus))
                    {
                        overdueRed++;
                    }
                    else if (t != null && t.get("freezeId") != null)
                    {
                        BigDecimal eff = "COMPLETED".equals(t.get("reviewStatus")) ? dec(t.get("reviewEffectiveDeduct")) : dec(t.get("initialDeduct"));
                        if (eff.signum() > 0) { overdueRed++; }
                    }
                }
                if (pendingYellow == 0 && dueSoonRed == 0 && overdueRed == 0)
                {
                    var b = new LinkedHashMap<String, Object>();
                    b.put("title", "当前整改状态");
                    b.put("unopened", false);
                    b.put("metric", "全部闭环且无超期");
                    b.put("detail", deferredCount > 0 ? "另有 " + deferredCount + " 项递延至下一年度" : "无待整改任务");
                    b.put("tone", "ok");
                    blocks.add(b);
                    headline = "全部闭环且无超期";
                    tone = "ok";
                }
                else
                {
                    var b1 = new LinkedHashMap<String, Object>();
                    b1.put("title", "待整改任务");
                    b1.put("unopened", false);
                    b1.put("metric", pendingYellow + " 项");
                    b1.put("detail", "正常整改期限内");
                    b1.put("tone", pendingYellow > 0 ? "warn" : "ok");
                    var b2 = new LinkedHashMap<String, Object>();
                    b2.put("title", "即将超期（≤3天）");
                    b2.put("unopened", false);
                    b2.put("metric", dueSoonRed + " 项");
                    b2.put("detail", "已超期/未闭环 " + overdueRed + " 项" + (deferredCount > 0 ? " · 递延下年 " + deferredCount + " 项" : ""));
                    b2.put("tone", (dueSoonRed > 0 || overdueRed > 0) ? "danger" : "ok");
                    blocks.add(b1);
                    blocks.add(b2);
                    headline = "待整改 " + pendingYellow + " · 即将超期 " + dueSoonRed + "（已超期 " + overdueRed + "）";
                    hasAlert = true;
                    tone = (dueSoonRed > 0 || overdueRed > 0) ? "danger" : "warn";
                }
            }
            default -> {
                headline = String.valueOf(itemSummary.get("status"));
            }
        }

        card.put("headline", headline);
        card.put("tone", tone);
        card.put("hasAlert", hasAlert);
        card.put("hasPendingFill", hasPendingFill);
        card.put("allUnopened", allUnopened);
        card.put("blocks", blocks);
        if (!extra.isEmpty()) { card.put("extra", extra); }
        return card;
    }

    // ==================== Helpers ====================
    @SuppressWarnings("unchecked")
    private static void accumulateProgressBuckets(String itemCode, Map<String, Object> item, int[] segs, LocalDate businessDate)
    {
        // Exclude real-time dynamic items (SJXH, ZGZL) and STAGE phase tasks from planned execution progress.
        if ("SJXH".equals(itemCode) || "ZGZL".equals(itemCode)) { return; }
        List<Map<String, Object>> batches = (List<Map<String, Object>>) item.get("batches");
        if (batches != null && !batches.isEmpty())
        {
            for (Map<String, Object> batch : batches)
            {
                if (!Boolean.TRUE.equals(batch.get("countsTowardYear"))) { continue; }
                String st = Objects.toString(batch.get("status"), "");
                switch (st)
                {
                    case "未开放" -> segs[4]++;
                    case "待填报" -> {
                        LocalDate finalDue = toLocalDate(batch.get("finalDue"));
                        if (finalDue != null && businessDate != null && finalDue.isBefore(businessDate))
                        {
                            segs[2]++;
                        }
                        else
                        {
                            segs[3]++;
                        }
                    }
                    case "已提交待冻结", "已初判待抽样", "待复核" -> segs[1]++;
                    default -> segs[0]++;
                }
            }
            return;
        }
        int u = num(item.get("unopenedBatches"));
        int aw = num(item.get("awaitingFreeze"));
        int pr = num(item.get("pendingReviews"));
        int cDone = num(item.get("completedBatches"));
        int cExp = num(item.get("expectedBatches"));
        int pf = Math.max(0, cExp - cDone - u - aw - pr);
        segs[0] += cDone;
        segs[1] += aw + pr;
        segs[3] += pf;
        segs[4] += u;
    }

    private static String annualCountdownDetail(Map<String, Object> stageTask, Map<String, Object> finalTask, LocalDate businessDate)
    {
        if (stageTask != null && stageTask.get("freezeId") == null)
        {
            LocalDate normal = toLocalDate(stageTask.get("normalDueDate"));
            LocalDate finalDue = toFinalDue(stageTask);
            if (finalDue != null && businessDate.isAfter(finalDue))
            {
                return "阶段任务已逾期（待冻结，截止 " + finalDue + "）";
            }
            if (normal != null && businessDate.isAfter(normal) && finalDue != null)
            {
                return "阶段补交期截止 " + finalDue + "（倒计时 " + Math.max(0, ChronoUnit.DAYS.between(businessDate, finalDue)) + " 天）";
            }
            if (normal != null)
            {
                return "阶段截止 " + normal + "（倒计时 " + Math.max(0, ChronoUnit.DAYS.between(businessDate, normal)) + " 天）";
            }
        }
        if (finalTask != null && finalTask.get("freezeId") == null)
        {
            LocalDate normal = toLocalDate(finalTask.get("normalDueDate"));
            LocalDate finalDue = toFinalDue(finalTask);
            if (finalDue != null && businessDate.isAfter(finalDue))
            {
                return "年度收口已逾期（待冻结，截止 " + finalDue + "）";
            }
            if (normal != null && businessDate.isAfter(normal) && finalDue != null)
            {
                return "收口补交期截止 " + finalDue + "（倒计时 " + Math.max(0, ChronoUnit.DAYS.between(businessDate, finalDue)) + " 天）";
            }
            if (normal != null)
            {
                return "年度收口截止 " + normal + "（倒计时 " + Math.max(0, ChronoUnit.DAYS.between(businessDate, normal)) + " 天）";
            }
        }
        return "本年度已冻结收口";
    }

    private Map<String, Object> mmTrackBlock(String title, List<Map<String, Object>> trackTasks, LocalDate businessDate)
    {
        int done = 0;
        boolean hasMissing = false;
        boolean hasOverdue = false;
        Map<String, Object> activeOpenBatch = null;
        Map<String, Object> nextUnopenedBatch = null;
        for (Map<String, Object> t : trackTasks)
        {
            LocalDate open = toLocalDate(t.get("openingDate"));
            LocalDate finalDue = toFinalDue(t);
            if (effectiveSubId(t) != null)
            {
                done++;
            }
            else if (t.get("freezeId") != null)
            {
                hasMissing = true;
            }
            else if (open != null && businessDate.isBefore(open))
            {
                if (nextUnopenedBatch == null || open.isBefore(toLocalDate(nextUnopenedBatch.get("openingDate"))))
                {
                    nextUnopenedBatch = t;
                }
            }
            else if (finalDue != null && businessDate.isAfter(finalDue))
            {
                hasOverdue = true;
            }
            else
            {
                if (activeOpenBatch == null)
                {
                    activeOpenBatch = t;
                }
            }
        }
        var b = new LinkedHashMap<String, Object>();
        b.put("title", title);
        b.put("unopened", false);
        b.put("doneCount", done);
        b.put("metric", done + " / " + trackTasks.size() + " 批");
        if (activeOpenBatch != null)
        {
            LocalDate normalDue = toLocalDate(activeOpenBatch.get("normalDueDate"));
            LocalDate finalDue = toFinalDue(activeOpenBatch);
            if (normalDue != null && !businessDate.isAfter(normalDue))
            {
                long days = ChronoUnit.DAYS.between(businessDate, normalDue);
                b.put("detail", "本批截止 " + normalDue + "（剩 " + days + " 天）");
            }
            else if (finalDue != null)
            {
                long days = Math.max(0, ChronoUnit.DAYS.between(businessDate, finalDue));
                b.put("detail", "本批补交截止 " + finalDue + "（剩 " + days + " 天）");
            }
            else
            {
                b.put("detail", "当前批次待填报");
            }
        }
        else if (hasOverdue)
        {
            b.put("detail", "存在已逾期（待冻结）批次");
        }
        else if (nextUnopenedBatch != null)
        {
            LocalDate nextOpen = toLocalDate(nextUnopenedBatch.get("openingDate"));
            long days = Math.max(0, ChronoUnit.DAYS.between(businessDate, nextOpen));
            b.put("detail", "下批开启 " + nextOpen + "（距开启 " + days + " 天）");
        }
        else
        {
            b.put("detail", trackTasks.isEmpty() ? "暂未生成任务" : "本年度批次已全部结束");
        }
        b.put("tone", (hasMissing || hasOverdue) ? "danger" : done == trackTasks.size() && !trackTasks.isEmpty() ? "ok" : "info");
        return b;
    }

    private Map<String, Object> baseBlock(String title, Map<String, Object> task, LocalDate businessDate)
    {
        var b = new LinkedHashMap<String, Object>();
        b.put("title", title);
        if (task == null)
        {
            b.put("unopened", false);
            b.put("stateLabel", "暂未生成本年度任务");
            b.put("metric", "暂未生成任务");
            b.put("tone", "muted");
            return b;
        }
        b.put("taskId", task.get("taskId"));
        LocalDate open = toLocalDate(task.get("openingDate"));
        boolean unopened = open != null && businessDate.isBefore(open);
        b.put("unopened", unopened);
        if (open != null) { b.put("openDate", open.toString()); }
        if (unopened)
        {
            long days = ChronoUnit.DAYS.between(businessDate, open);
            b.put("daysUntilOpen", days);
            b.put("stateLabel", "未开启");
            b.put("metric", "距开启 " + days + " 天");
            b.put("tone", "muted");
        }
        return b;
    }

    private void fillEmptyState(Map<String, Object> b, Map<String, Object> task, LocalDate businessDate, boolean urgentRedBeforeDue)
    {
        if (task.get("freezeId") != null)
        {
            b.put("stateLabel", "已冻结缺报");
            b.put("metric", "缺报");
            b.put("tone", "danger");
            return;
        }
        LocalDate normalDue = toLocalDate(task.get("normalDueDate"));
        LocalDate finalDue = toFinalDue(task);
        if (finalDue != null && businessDate.isAfter(finalDue))
        {
            b.put("stateLabel", "已逾期（待冻结）");
            b.put("metric", "已逾期（待冻结）");
            b.put("detail", "最终截止 " + finalDue);
            b.put("tone", "danger");
            return;
        }
        boolean inGrace = normalDue != null && finalDue != null && businessDate.isAfter(normalDue) && !businessDate.isAfter(finalDue);
        boolean nearDue = normalDue != null && ChronoUnit.DAYS.between(businessDate, normalDue) <= 3;
        if (inGrace)
        {
            b.put("stateLabel", "补交期未交");
            b.put("metric", "补交期未交");
            b.put("detail", "最终截止 " + finalDue);
            b.put("tone", urgentRedBeforeDue ? "danger" : "warn");
        }
        else if (urgentRedBeforeDue && nearDue)
        {
            b.put("stateLabel", "临期未报");
            b.put("metric", "临期未报");
            b.put("detail", "截止 " + normalDue);
            b.put("tone", "danger");
        }
        else
        {
            b.put("stateLabel", "待填报");
            b.put("metric", "待填报");
            b.put("detail", normalDue == null ? "" : "截止 " + normalDue);
            b.put("tone", "info");
        }
    }

    private boolean isOpenAndUnfrozen(Map<String, Object> task, LocalDate businessDate)
    {
        LocalDate opening = toLocalDate(task.get("openingDate"));
        return opening != null && !opening.isAfter(businessDate) && task.get("freezeId") == null;
    }

    private boolean isUnopened(Map<String, Object> task, LocalDate businessDate)
    {
        LocalDate open = toLocalDate(task.get("openingDate"));
        return open != null && businessDate.isBefore(open);
    }

    private static boolean allBlocksUnopened(List<Map<String, Object>> blocks)
    {
        return !blocks.isEmpty() && blocks.stream().allMatch(b -> Boolean.TRUE.equals(b.get("unopened")));
    }

    private static boolean anyTone(List<Map<String, Object>> blocks, String tone)
    {
        return blocks.stream().anyMatch(b -> tone.equals(b.get("tone")));
    }

    private static String quarterHeadline(List<Map<String, Object>> blocks)
    {
        if (blocks.isEmpty()) { return "暂未生成本年度任务"; }
        long ok = blocks.stream().filter(b -> "ok".equals(b.get("tone"))).count();
        long unopen = blocks.stream().filter(b -> Boolean.TRUE.equals(b.get("unopened"))).count();
        if (unopen == blocks.size()) { return "全部未开启"; }
        return "达标/已交 " + ok + " / " + blocks.size();
    }

    private static String quarterTitle(Map<String, Object> task)
    {
        String pk = Objects.toString(task.get("periodKey"), "");
        for (int q = 1; q <= 4; q++) { if (pk.endsWith("-Q" + q)) { return "Q" + q; } }
        return Objects.toString(task.get("batch"), "批次");
    }

    private static Map<String, Object> firstTask(List<Map<String, Object>> tasks)
    {
        return tasks == null || tasks.isEmpty() ? null : tasks.get(0);
    }

    private static Map<String, Object> findByPhase(List<Map<String, Object>> tasks, String phase)
    {
        for (Map<String, Object> t : tasks) { if (phase.equals(t.get("assessmentPhase"))) { return t; } }
        return null;
    }

    private static Long effectiveSubId(Map<String, Object> task)
    {
        if (task.get("freezeId") != null)
        {
            return task.get("frozenSubId") == null ? null : lng(task.get("frozenSubId"));
        }
        return "已提交".equals(task.get("latestSubStatus")) && task.get("latestSubId") != null
            ? lng(task.get("latestSubId")) : null;
    }

    private static JSONObject effectiveValues(Map<String, Object> task)
    {
        if (task.get("freezeId") != null)
        {
            return task.get("frozenSubId") == null ? null : parseJson(task.get("frozenValuesJson"));
        }
        return "已提交".equals(task.get("latestSubStatus")) ? parseJson(task.get("latestValuesJson")) : null;
    }

    private static String effectiveSubmittedDate(Map<String, Object> task)
    {
        Object raw = task.get("freezeId") != null
            ? (task.get("frozenSubmittedTime") != null ? task.get("frozenSubmittedTime") : task.get("frozenAt"))
            : task.get("latestSubmittedTime");
        return formatDateOnly(raw);
    }

    private static int attCount(Map<Long, Map<String, Integer>> map, Long subId, String fieldKey)
    {
        if (subId == null) { return 0; }
        return map.getOrDefault(subId, Map.of()).getOrDefault(fieldKey, 0);
    }

    private static int nbdbReviewedCoveredCount(Object componentDetailJson)
    {
        JSONObject detail = parseJson(componentDetailJson);
        if (detail == null) { return 0; }
        JSONArray facts = detail.getJSONArray("facts");
        if (facts == null) { return 0; }
        int covered = 0;
        for (Object raw : facts)
        {
            JSONObject f = (JSONObject) raw;
            String fc = Objects.toString(f.getString("factCode"), "");
            if ("coverage".equals(f.getString("componentId")) && fc.startsWith("coverage:"))
            {
                if (dec(f.get("points")).signum() == 0) { covered++; }
            }
        }
        return covered;
    }

    private static boolean hasComponentDeduct(Map<String, Object> itemSummary, String componentId)
    {
        JSONObject detail = parseJson(itemSummary.get("effectiveComponentDetailJson"));
        if (detail == null || detail.getJSONArray("componentTotals") == null) { return false; }
        for (Object raw : detail.getJSONArray("componentTotals"))
        {
            JSONObject row = (JSONObject) raw;
            if (componentId.equals(row.getString("componentId")) && dec(row.get("deductAmount")).signum() > 0)
            {
                return true;
            }
        }
        return false;
    }

    private Map<String, CategoryDef> itemCategoryMap()
    {
        Map<String, CategoryDef> map = new HashMap<>();
        for (JSONObject def : catalog.items())
        {
            int no = def.getIntValue("no");
            for (CategoryDef c : CATEGORIES)
            {
                if (no >= c.startNo() && no <= c.endNo()) { map.put(def.getString("code"), c); break; }
            }
        }
        return map;
    }

    private static List<Map<String, Object>> categoryMeta()
    {
        return CATEGORIES.stream().map(c -> Map.<String, Object>of(
            "id", c.id(), "name", c.name(), "fullScore", c.fullScore())).toList();
    }

    private static List<Map<String, Object>> orgOptions(List<QcOrg> orgs)
    {
        return orgs.stream().map(o -> Map.<String, Object>of(
            "orgId", o.getOrgId(), "orgCode", o.getOrgCode(), "orgName", o.getOrgName())).toList();
    }

    private static LocalDate toFinalDue(Map<String, Object> task)
    {
        Object raw = task.get("finalEndAt");
        if (raw == null) { return null; }
        return toInstant(raw).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate().minusDays(1);
    }

    private static LocalDate toLocalDate(Object raw)
    {
        if (raw == null) { return null; }
        if (raw instanceof LocalDate d) { return d; }
        if (raw instanceof java.sql.Date d) { return d.toLocalDate(); }
        if (raw instanceof LocalDateTime dt) { return dt.toLocalDate(); }
        if (raw instanceof Date d) { return d.toInstant().atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate(); }
        if (raw instanceof Instant i) { return i.atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate(); }
        return parseLocalDate(String.valueOf(raw));
    }

    private static Instant toInstant(Object raw)
    {
        if (raw instanceof Instant i) { return i; }
        if (raw instanceof Date d) { return d.toInstant(); }
        if (raw instanceof LocalDateTime dt) { return dt.atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant(); }
        if (raw instanceof LocalDate d) { return d.atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant(); }
        return Instant.EPOCH;
    }

    private static long epochMillis(Object raw) { return raw == null ? 0L : toInstant(raw).toEpochMilli(); }

    private static String formatDateOnly(Object raw)
    {
        LocalDate d = toLocalDate(raw);
        return d == null ? "-" : d.toString();
    }

    private static String formatDateTime(Object raw)
    {
        if (raw == null) { return "-"; }
        LocalDateTime dt = toInstant(raw).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDateTime();
        return dt.toString().replace('T', ' ').substring(0, Math.min(16, dt.toString().length()));
    }

    private static LocalDate parseLocalDate(String text)
    {
        if (text == null || text.isBlank()) { return null; }
        try { return LocalDate.parse(text.trim().substring(0, Math.min(10, text.trim().length()))); }
        catch (RuntimeException e) { return null; }
    }

    private static JSONObject parseJson(Object raw)
    {
        if (raw == null) { return null; }
        if (raw instanceof JSONObject j) { return j; }
        try { return JSON.parseObject(String.valueOf(raw)); } catch (RuntimeException e) { return null; }
    }

    private static String mark(boolean ok) { return ok ? "✓" : "✗"; }
    private static String objStr(Object v, String fallback) { return v == null ? fallback : String.valueOf(v); }
    private static boolean truth(Object v) { return Boolean.TRUE.equals(v) || (v instanceof Number n && n.intValue() != 0); }
    private static BigDecimal dec(Object v) { return v == null ? ZERO : new BigDecimal(String.valueOf(v)).setScale(2, RoundingMode.HALF_UP); }
    private static int num(Object v) { return v instanceof Number n ? n.intValue() : 0; }
    private static Long lng(Object v) { return v instanceof Number n ? n.longValue() : Long.valueOf(String.valueOf(v)); }

    private record CategoryDef(String id, String name, int startNo, int endNo, BigDecimal fullScore) { }
}
