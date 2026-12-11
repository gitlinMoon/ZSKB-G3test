package com.ca.report.it.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.mapper.*;
import static com.ca.report.it.service.QcDashboardSupport.*;
import org.springframework.stereotype.Component;

@Component
class QcDashboardGroupProjection
{
    @Autowired private QcProgressScoreService progress;
    @Autowired private QcRuleCatalogService catalog;

    // ==================== 1. Group Overview (OPS) ====================
    @SuppressWarnings("unchecked")
    Map<String, Object> groupDashboard(int year, LocalDate businessDate, List<QcOrg> enabledOrgs)
    {
        Map<String, Object> summary = progress.summary(year, null);
        List<Map<String, Object>> orgRows = (List<Map<String, Object>>) summary.get("orgs");
        Map<String, CategoryDef> itemCategory = itemCategoryMap(catalog);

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
}
