package com.ca.report.it.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.apache.shiro.authz.UnauthorizedException;
import org.springframework.beans.factory.annotation.Autowired;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcPeriodLabels;
import com.ruoyi.common.utils.ShiroUtils;
import static com.ca.report.it.service.QcDashboardSupport.*;
import org.springframework.stereotype.Component;

@Component
class QcDashboardReviewerProjection
{
    @Autowired private QcScopeService scope;
    @Autowired private QcDashboardMapper dashboard;
    @Autowired private QcAnnualResultResolver annualResults;
    @Autowired private QcWorkflowMapper workflowMapper;
    @Autowired private QcSampleVerdictMapper verdicts;

    // ==================== 3. Dedicated Reviewer Dashboard (qc_admin) ====================
    Map<String, Object> reviewerDashboard(int year, LocalDate businessDate)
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
}
