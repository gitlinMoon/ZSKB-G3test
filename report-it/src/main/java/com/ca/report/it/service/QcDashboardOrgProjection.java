package com.ca.report.it.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcWorkflowWindow;
import com.ruoyi.common.utils.ShiroUtils;
import static com.ca.report.it.service.QcDashboardSupport.*;
import org.springframework.stereotype.Component;

@Component
class QcDashboardOrgProjection
{
    @Autowired private QcProgressScoreService progress;
    @Autowired private QcRuleCatalogService catalog;
    @Autowired private QcDashboardMapper dashboard;
    @Autowired private QcCorrectiveMapper correctiveMapper;
    @Autowired private QcDashboardItemCardBuilder cardsBuilder;

    // ==================== 2. Institution / Filler Detail View ====================
    @SuppressWarnings("unchecked")
    Map<String, Object> orgDashboard(int year, LocalDate businessDate, String role, Long orgId,
                                             List<QcOrg> selectableOrgs, Set<String> fillerAssignedCodes)
    {
        Map<String, Object> summary = progress.summary(year, orgId);
        List<Map<String, Object>> orgRows = (List<Map<String, Object>>) summary.get("orgs");
        if (orgRows.isEmpty())
        {
            return QcDashboardService.emptyOrgDashboard(year, businessDate, role, "未找到该机构的考核数据");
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
        Map<String, CategoryDef> itemCategory = itemCategoryMap(catalog);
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
            Map<String, Object> card = cardsBuilder.buildItemCard(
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
}
