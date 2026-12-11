package com.ca.report.it.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcWorkflowWindow;

final class QcDashboardSupport
{
    private QcDashboardSupport() {}

    static final BigDecimal ZERO = new BigDecimal("0.00");
    static final BigDecimal HUNDRED = new BigDecimal("100");
    static final List<CategoryDef> CATEGORIES = List.of(
        new CategoryDef("C1", "账号与权限管理", 1, 7, new BigDecimal("20.00")),
        new CategoryDef("C2", "系统管理与变更控制", 8, 11, new BigDecimal("15.00")),
        new CategoryDef("C3", "IT运维与数据备份", 12, 17, new BigDecimal("20.00")),
        new CategoryDef("C4", "数据安全与患者隐私", 18, 26, new BigDecimal("20.00")),
        new CategoryDef("C5", "应急响应与灾备", 27, 31, new BigDecimal("10.00")),
        new CategoryDef("C6", "机房与物理环境", 32, 34, new BigDecimal("5.00")),
        new CategoryDef("C7", "日常工作与专项", 35, 37, new BigDecimal("10.00"))
    );
    static final List<String> MMSQ_BOOLEANS = List.of(
        "chk_len", "chk_case", "chk_first", "chk_valid", "chk_lock",
        "chk_idle", "chk_log", "chk_p_len", "chk_p_valid", "chk_p_hist"
    );
    // ==================== Helpers ====================
    @SuppressWarnings("unchecked")
    static void accumulateProgressBuckets(String itemCode, Map<String, Object> item, int[] segs, LocalDate businessDate)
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

    static String annualCountdownDetail(Map<String, Object> stageTask, Map<String, Object> finalTask, LocalDate businessDate)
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

    static Map<String, Object> baseBlock(String title, Map<String, Object> task, LocalDate businessDate)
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

    static void fillEmptyState(Map<String, Object> b, Map<String, Object> task, LocalDate businessDate, boolean urgentRedBeforeDue)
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

    static boolean isOpenAndUnfrozen(Map<String, Object> task, LocalDate businessDate)
    {
        LocalDate opening = toLocalDate(task.get("openingDate"));
        return opening != null && !opening.isAfter(businessDate) && task.get("freezeId") == null;
    }

    static boolean isUnopened(Map<String, Object> task, LocalDate businessDate)
    {
        LocalDate open = toLocalDate(task.get("openingDate"));
        return open != null && businessDate.isBefore(open);
    }

    static boolean allBlocksUnopened(List<Map<String, Object>> blocks)
    {
        return !blocks.isEmpty() && blocks.stream().allMatch(b -> Boolean.TRUE.equals(b.get("unopened")));
    }

    static boolean anyTone(List<Map<String, Object>> blocks, String tone)
    {
        return blocks.stream().anyMatch(b -> tone.equals(b.get("tone")));
    }

    static String quarterHeadline(List<Map<String, Object>> blocks)
    {
        if (blocks.isEmpty()) { return "暂未生成本年度任务"; }
        long ok = blocks.stream().filter(b -> "ok".equals(b.get("tone"))).count();
        long unopen = blocks.stream().filter(b -> Boolean.TRUE.equals(b.get("unopened"))).count();
        if (unopen == blocks.size()) { return "全部未开启"; }
        return "达标/已交 " + ok + " / " + blocks.size();
    }

    static String quarterTitle(Map<String, Object> task)
    {
        String pk = Objects.toString(task.get("periodKey"), "");
        for (int q = 1; q <= 4; q++) { if (pk.endsWith("-Q" + q)) { return "Q" + q; } }
        return Objects.toString(task.get("batch"), "批次");
    }

    static Map<String, Object> firstTask(List<Map<String, Object>> tasks)
    {
        return tasks == null || tasks.isEmpty() ? null : tasks.get(0);
    }

    static Map<String, Object> findByPhase(List<Map<String, Object>> tasks, String phase)
    {
        for (Map<String, Object> t : tasks) { if (phase.equals(t.get("assessmentPhase"))) { return t; } }
        return null;
    }

    static Long effectiveSubId(Map<String, Object> task)
    {
        if (task.get("freezeId") != null)
        {
            return task.get("frozenSubId") == null ? null : lng(task.get("frozenSubId"));
        }
        return "已提交".equals(task.get("latestSubStatus")) && task.get("latestSubId") != null
            ? lng(task.get("latestSubId")) : null;
    }

    static JSONObject effectiveValues(Map<String, Object> task)
    {
        if (task.get("freezeId") != null)
        {
            return task.get("frozenSubId") == null ? null : parseJson(task.get("frozenValuesJson"));
        }
        return "已提交".equals(task.get("latestSubStatus")) ? parseJson(task.get("latestValuesJson")) : null;
    }

    static String effectiveSubmittedDate(Map<String, Object> task)
    {
        Object raw = task.get("freezeId") != null
            ? (task.get("frozenSubmittedTime") != null ? task.get("frozenSubmittedTime") : task.get("frozenAt"))
            : task.get("latestSubmittedTime");
        return formatDateOnly(raw);
    }

    static int attCount(Map<Long, Map<String, Integer>> map, Long subId, String fieldKey)
    {
        if (subId == null) { return 0; }
        return map.getOrDefault(subId, Map.of()).getOrDefault(fieldKey, 0);
    }

    static int nbdbReviewedCoveredCount(Object componentDetailJson)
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

    static boolean hasComponentDeduct(Map<String, Object> itemSummary, String componentId)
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

    static Map<String, CategoryDef> itemCategoryMap(QcRuleCatalogService catalog)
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

    static List<Map<String, Object>> categoryMeta()
    {
        return CATEGORIES.stream().map(c -> Map.<String, Object>of(
            "id", c.id(), "name", c.name(), "fullScore", c.fullScore())).toList();
    }

    static List<Map<String, Object>> orgOptions(List<QcOrg> orgs)
    {
        return orgs.stream().map(o -> Map.<String, Object>of(
            "orgId", o.getOrgId(), "orgCode", o.getOrgCode(), "orgName", o.getOrgName())).toList();
    }

    static LocalDate toFinalDue(Map<String, Object> task)
    {
        Object raw = task.get("finalEndAt");
        if (raw == null) { return null; }
        return toInstant(raw).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate().minusDays(1);
    }

    static LocalDate toLocalDate(Object raw)
    {
        if (raw == null) { return null; }
        if (raw instanceof LocalDate d) { return d; }
        if (raw instanceof java.sql.Date d) { return d.toLocalDate(); }
        if (raw instanceof LocalDateTime dt) { return dt.toLocalDate(); }
        if (raw instanceof Date d) { return d.toInstant().atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate(); }
        if (raw instanceof Instant i) { return i.atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate(); }
        return parseLocalDate(String.valueOf(raw));
    }

    static Instant toInstant(Object raw)
    {
        if (raw instanceof Instant i) { return i; }
        if (raw instanceof Date d) { return d.toInstant(); }
        if (raw instanceof LocalDateTime dt) { return dt.atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant(); }
        if (raw instanceof LocalDate d) { return d.atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant(); }
        return Instant.EPOCH;
    }

    static long epochMillis(Object raw) { return raw == null ? 0L : toInstant(raw).toEpochMilli(); }

    static String formatDateOnly(Object raw)
    {
        LocalDate d = toLocalDate(raw);
        return d == null ? "-" : d.toString();
    }

    static String formatDateTime(Object raw)
    {
        if (raw == null) { return "-"; }
        LocalDateTime dt = toInstant(raw).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDateTime();
        return dt.toString().replace('T', ' ').substring(0, Math.min(16, dt.toString().length()));
    }

    static LocalDate parseLocalDate(String text)
    {
        if (text == null || text.isBlank()) { return null; }
        try { return LocalDate.parse(text.trim().substring(0, Math.min(10, text.trim().length()))); }
        catch (RuntimeException e) { return null; }
    }

    static JSONObject parseJson(Object raw)
    {
        if (raw == null) { return null; }
        if (raw instanceof JSONObject j) { return j; }
        try { return JSON.parseObject(String.valueOf(raw)); } catch (RuntimeException e) { return null; }
    }

    static String mark(boolean ok) { return ok ? "✓" : "✗"; }
    static String objStr(Object v, String fallback) { return v == null ? fallback : String.valueOf(v); }
    static boolean truth(Object v) { return Boolean.TRUE.equals(v) || (v instanceof Number n && n.intValue() != 0); }
    static BigDecimal dec(Object v) { return v == null ? ZERO : new BigDecimal(String.valueOf(v)).setScale(2, RoundingMode.HALF_UP); }
    static int num(Object v) { return v instanceof Number n ? n.intValue() : 0; }
    static Long lng(Object v) { return v instanceof Number n ? n.longValue() : Long.valueOf(String.valueOf(v)); }

    record CategoryDef(String id, String name, int startNo, int endNo, BigDecimal fullScore) { }
}
