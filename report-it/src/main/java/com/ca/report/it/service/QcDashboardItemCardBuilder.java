package com.ca.report.it.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.mapper.*;
import static com.ca.report.it.service.QcDashboardSupport.*;
import org.springframework.stereotype.Component;

@Component
class QcDashboardItemCardBuilder
{
    @Autowired private QcAnnualMaterialMapper annualMaterials;

    // ==================== 4. Per-Item Real-Time Indicator Cards (37 Items) ====================
    @SuppressWarnings("unchecked")
    Map<String, Object> buildItemCard(int year, LocalDate businessDate, String code, CategoryDef cat,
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
        CardState state = new CardState();
        state.hasAlert = hasDeduct;
        state.hasPendingFill = !Set.of("SJXH", "ZGZL", "PX", "ZHLC", "LZDG").contains(code)
            && tasks.stream().anyMatch(t -> !"STAGE".equals(t.get("assessmentPhase"))
                && isOpenAndUnfrozen(t, businessDate) && effectiveSubId(t) == null);
        state.allUnopened = false;
        state.headline = "";
        state.tone = hasDeduct ? "danger" : "neutral";
        state.blocks = new ArrayList<>();
        state.extra = new LinkedHashMap<>();

        switch (code)
        {
            case "MMSQ", "MM", "ZHLC", "LZDG", "RQJS", "TQSC", "QXSC", "HFTL" -> buildAccountCards(state, code, businessDate, tasks, itemSummary, hasDeduct);
            case "QDB", "CXBG", "BGBD", "PZBG" -> buildChangeCards(state, code, businessDate, tasks, attCounts, hasDeduct);
            case "BF", "BFYX", "PPL", "SJXG", "ZCMX" -> buildBackupCards(state, code, businessDate, tasks, attCounts, bfRows, hasDeduct);
            case "FLFJ", "FJBS", "PLDC", "DWTG", "QXQD", "SJXH", "SMCN" -> buildPrivacyCards(state, code, businessDate, tasks, attCounts, sjxhActiveCount, sjxhMonths, year, hasDeduct);
            case "PX", "NBDB", "YJYA", "LXRQD", "YL", "SLCS", "AQSB", "JFHP", "CJXJ", "FWQY" -> buildSecurityCards(state, code, businessDate, tasks, attCounts, year, hasDeduct);
            case "RB", "YSXM", "ZGZL" -> buildSpecialChannelCards(state, code, businessDate, tasks, zgzlObligations);
            default -> state.headline = String.valueOf(itemSummary.get("status"));
        }
        card.put("headline", state.headline);
        card.put("tone", state.tone);
        card.put("hasAlert", state.hasAlert);
        card.put("hasPendingFill", state.hasPendingFill);
        card.put("allUnopened", state.allUnopened);
        card.put("blocks", state.blocks);
        if (!state.extra.isEmpty()) { card.put("extra", state.extra); }
        return card;
    }

    private static class CardState {
        String headline, tone;
        boolean hasAlert, hasPendingFill, allUnopened;
        List<Map<String,Object>> blocks;
        Map<String,Object> extra;
    }

    private void buildAccountCards(CardState state, String code, LocalDate businessDate, List<Map<String, Object>> tasks, Map<String, Object> itemSummary, boolean hasDeduct)
    {
        switch (code)
        {
            case "MMSQ" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度核查", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened")))
                {
                    state.allUnopened = true;
                    state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）";
                }
                else if (t == null)
                {
                    state.headline = "暂未生成本年度任务";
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
                        state.headline = "策略落实 " + ok + " / 10";
                        if (ok < 10) { state.hasAlert = true; state.tone = "danger"; } else if (!hasDeduct) { state.tone = "ok"; }
                    }
                    else
                    {
                        fillEmptyState(b, t, businessDate, false);
                        state.headline = String.valueOf(b.get("stateLabel"));
                        if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; }
                    }
                }
                state.blocks.add(b);
            }
            case "MM" -> {
                List<Map<String, Object>> ord = tasks.stream().filter(t -> String.valueOf(t.get("periodKey")).contains("ORDINARY")).toList();
                List<Map<String, Object>> priv = tasks.stream().filter(t -> String.valueOf(t.get("periodKey")).contains("PRIVILEGED")).toList();
                Map<String, Object> ordBlock = mmTrackBlock("普通账号批次", ord, businessDate);
                Map<String, Object> privBlock = mmTrackBlock("特权账号批次", priv, businessDate);
                state.blocks.add(ordBlock);
                state.blocks.add(privBlock);
                state.headline = "普通 " + ordBlock.get("doneCount") + "/" + ord.size() + " · 特权 " + privBlock.get("doneCount") + "/" + priv.size();
                if ("danger".equals(ordBlock.get("tone")) || "danger".equals(privBlock.get("tone"))) { state.hasAlert = true; state.tone = "danger"; }
                else if (num(ordBlock.get("doneCount")) == ord.size() && num(privBlock.get("doneCount")) == priv.size() && !ord.isEmpty()) { state.tone = "ok"; }
                state.allUnopened = !tasks.isEmpty() && tasks.stream().allMatch(t -> isUnopened(t, businessDate));
            }
            case "ZHLC", "LZDG" -> {
                Map<String, Object> stageTask = findByPhase(tasks, "STAGE");
                Map<String, Object> finalTask = findByPhase(tasks, "FINAL");
                Map<String, Object> b = baseBlock("年度累计案例", stageTask != null ? stageTask : finalTask, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened")))
                {
                    state.allUnopened = true;
                    state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）";
                }
                else if (finalTask == null)
                {
                    state.headline = "暂未生成本年度任务";
                }
                else
                {
                    List<Map<String, Object>> recs = annualMaterials.selectRecords(lng(finalTask.get("taskId")));
                    List<Map<String, Object>> active = recs.stream().filter(r -> !truth(r.get("withdrawn"))).toList();
                    int cnt = active.size();
                    state.hasPendingFill = isOpenAndUnfrozen(finalTask, businessDate) && cnt < 5;
                    b.put("metric", cnt + " / 5 例");
                    b.put("detail", annualCountdownDetail(stageTask, finalTask, businessDate));
                    b.put("tone", cnt >= 5 && !hasDeduct ? "ok" : hasDeduct ? "danger" : "info");
                    state.headline = "已登记 " + cnt + " / 5 例";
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
                            state.hasAlert = true;
                            state.tone = "danger";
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
                    if (!state.hasAlert && cnt >= 5) { state.tone = "ok"; }
                }
                state.blocks.add(b);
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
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
                    state.blocks.add(b);
                }
                String gapText = "";
                String gapTone = "neutral";
                if (d1 != null && d2 != null)
                {
                    long days = ChronoUnit.DAYS.between(d1, d2);
                    boolean okGap = !d2.isBefore(d1.plusMonths(6));
                    gapText = "两轮间隔 " + days + " 天" + (okGap ? "（满6个月）" : "（不足6个月）");
                    gapTone = okGap ? "ok" : "danger";
                    if (!okGap) { state.hasAlert = true; state.tone = "danger"; }
                }
                else if (d1 != null)
                {
                    long days = ChronoUnit.DAYS.between(d1, businessDate);
                    boolean over6m = !businessDate.isBefore(d1.plusMonths(6));
                    gapText = "距第1轮已过 " + Math.max(0, days) + " 天" + (over6m ? "（已满6个月，请安排第2轮）" : "");
                    gapTone = over6m ? "warn" : "info";
                    if (over6m) { state.hasAlert = true; if (!"danger".equals(state.tone)) { state.tone = "warn"; } }
                }
                state.extra.put("gapText", gapText);
                state.extra.put("gapTone", gapTone);
                state.headline = "已完成 " + doneRounds + " / " + tasks.size() + " 轮" + (gapText.isEmpty() ? "" : " · " + gapText);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
            }
        }
    }

    private void buildChangeCards(CardState state, String code, LocalDate businessDate, List<Map<String, Object>> tasks, Map<Long, Map<String, Integer>> attCounts, boolean hasDeduct)
    {
        switch (code)
        {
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
            }
            case "CXBG" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度程序变更", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened")))
                {
                    state.allUnopened = true;
                    state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）";
                }
                else if (t == null)
                {
                    state.headline = "暂未生成本年度任务";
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
                        state.headline = String.valueOf(b.get("metric"));
                        if (!hasList || sampleFiles == 0) { state.hasAlert = true; state.tone = "danger"; } else if (!hasDeduct) { state.tone = "ok"; }
                    }
                    else
                    {
                        fillEmptyState(b, t, businessDate, false);
                        state.headline = String.valueOf(b.get("stateLabel"));
                        if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; }
                    }
                }
                state.blocks.add(b);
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
            }
            case "PZBG" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度配置变更台账", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
                else
                {
                    Long sid = effectiveSubId(t);
                    if (sid != null)
                    {
                        boolean has = attCount(attCounts, sid, "ledger") > 0;
                        b.put("metric", has ? "台账已上传" : "缺台账附件");
                        b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                        b.put("tone", has ? "ok" : "danger");
                        state.headline = has ? "更新日 " + effectiveSubmittedDate(t) : "缺台账附件";
                        if (!has) { state.hasAlert = true; state.tone = "danger"; } else if (!hasDeduct) { state.tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); state.headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; } }
                }
                state.blocks.add(b);
            }
        }
    }

    private void buildBackupCards(CardState state, String code, LocalDate businessDate, List<Map<String, Object>> tasks, Map<Long, Map<String, Integer>> attCounts, List<Map<String, Object>> bfRows, boolean hasDeduct)
    {
        switch (code)
        {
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
                        state.hasAlert = true;
                    }
                    else if (r.get("freezeId") != null)
                    {
                        b.put("metric", "缺报");
                        b.put("tone", "danger");
                        state.hasAlert = true;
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
                            state.hasAlert = true;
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
                    state.blocks.add(b);
                }
                state.headline = "已收报 " + received + " / " + Math.max(bfRows.size(), 12) + " 月 · 最近 " + latestMonth;
                if (state.hasAlert) { state.tone = "danger"; } else if (received == 12) { state.tone = "ok"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
            }
            case "PPL" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度批处理管理", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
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
                            state.headline = String.valueOf(b.get("metric"));
                            if (!complete) { state.hasAlert = true; state.tone = "danger"; } else { state.tone = "ok"; }
                        }
                        else
                        {
                            boolean complete = has7 && has8 && quarters >= 4 && !hasDeduct;
                            b.put("metric", "表7" + (has7 ? "已传" : "缺失") + " · 表8已传 " + quarters + " / 4 季");
                            b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                            b.put("tone", complete ? "ok" : "danger");
                            state.headline = String.valueOf(b.get("metric"));
                            if (!complete) { state.hasAlert = true; state.tone = "danger"; } else { state.tone = "ok"; }
                        }
                    }
                    else { fillEmptyState(b, t, businessDate, false); state.headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; } }
                }
                state.blocks.add(b);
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
                    state.blocks.add(b);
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
                if (m10SampleBlock != null) { state.blocks.add(m10SampleBlock); }
                state.headline = "月度上报 " + doneMonths + " / " + tasks.size() + " 月";
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                else if (doneMonths == tasks.size() && !tasks.isEmpty()) { state.tone = "ok"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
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
                            state.hasAlert = true;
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
                        if (stale) { state.hasAlert = true; } else { okTables++; }
                    }
                    state.blocks.add(b);
                }
                state.headline = "四表最新有效 " + okTables + " / 4";
                if (state.hasAlert) { state.tone = "danger"; } else if (okTables == 4) { state.tone = "ok"; }
                state.allUnopened = !tasks.isEmpty() && tasks.stream().allMatch(t -> isUnopened(t, businessDate));
            }
        }
    }

    private void buildPrivacyCards(CardState state, String code, LocalDate businessDate, List<Map<String, Object>> tasks, Map<Long, Map<String, Integer>> attCounts, int sjxhActiveCount, List<Map<String, Object>> sjxhMonths, int year, boolean hasDeduct)
    {
        switch (code)
        {
            case "FLFJ" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("分类分级年度复审", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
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
                            state.headline = "未开展复审";
                            state.hasAlert = true;
                            state.tone = "danger";
                        }
                        else
                        {
                            boolean ok = upd && hasDir && !hasDeduct;
                            b.put("metric", "复审提交 " + effectiveSubmittedDate(t));
                            b.put("detail", upd ? ("已按制度调整" + (hasDir ? "（目录已传）" : "（缺更新目录）")) : "未按制度调整");
                            b.put("tone", ok ? "ok" : "danger");
                            state.headline = String.valueOf(b.get("metric"));
                            if (!ok) { state.hasAlert = true; state.tone = "danger"; } else { state.tone = "ok"; }
                        }
                    }
                    else { fillEmptyState(b, t, businessDate, false); state.headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; } }
                }
                state.blocks.add(b);
            }
            case "FJBS" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("三大系统分级标识", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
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
                        state.headline = cnt + " / 3 系统已传";
                        if (cnt < 3) { state.hasAlert = true; state.tone = "danger"; } else if (!hasDeduct) { state.tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); state.headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; } }
                }
                state.blocks.add(b);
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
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
                    state.blocks.add(b);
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
                if (q4Audit != null) { state.blocks.add(q4Audit); }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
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
                    state.blocks.add(b);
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
                if (q4Pub != null) { state.blocks.add(q4Pub); }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
            }
            case "SJXH" -> {
                var b = new LinkedHashMap<String, Object>();
                b.put("title", year + "考核年销毁事件");
                b.put("unopened", false);
                b.put("metric", sjxhActiveCount + " 条有效记录");
                b.put("detail", sjxhMonths.isEmpty() ? "默认无销毁事件（常驻入口随时可报）" : "已生成 " + sjxhMonths.size() + " 笔销毁检查任务");
                b.put("tone", hasDeduct ? "danger" : "ok");
                state.blocks.add(b);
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
                    state.blocks.add(mb);
                }
                state.headline = "本考核年已有 " + sjxhActiveCount + " 条销毁记录";
                if (!hasDeduct) { state.tone = "ok"; }
            }
            case "SMCN" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度保密承诺书", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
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
                        state.headline = "签署率 " + rate + "%";
                        if (should == 0 || signed < should) { state.hasAlert = true; state.tone = "danger"; } else if (!hasDeduct) { state.tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); state.headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; } }
                }
                state.blocks.add(b);
            }
        }
    }

    private void buildSecurityCards(CardState state, String code, LocalDate businessDate, List<Map<String, Object>> tasks, Map<Long, Map<String, Integer>> attCounts, int year, boolean hasDeduct)
    {
        switch (code)
        {
            case "PX" -> {
                Map<String, Object> finalTask = findByPhase(tasks, "FINAL");
                if (finalTask == null)
                {
                    var b = baseBlock("年度数据安全培训", null, businessDate);
                    state.blocks.add(b);
                    state.headline = "暂未生成本年度任务";
                }
                else
                {
                    List<Map<String, Object>> recs = annualMaterials.selectRecords(lng(finalTask.get("taskId")));
                    List<Map<String, Object>> active = recs.stream().filter(r -> !truth(r.get("withdrawn"))).toList();
                    state.hasPendingFill = isOpenAndUnfrozen(finalTask, businessDate) && active.isEmpty();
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
                        state.blocks.add(b);
                    }
                    state.headline = "已完成 " + active.size() + " / 2 场" + (active.size() > 2 ? "（另有 " + (active.size() - 2) + " 场）" : "");
                    if (!hasDeduct && active.size() >= 2) { state.tone = "ok"; }
                }
            }
            case "NBDB" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("数据安全内部审计", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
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
                            state.headline = "未开展（0/9）";
                            state.hasAlert = true;
                            state.tone = "danger";
                        }
                        else if ("COMPLETED".equals(t.get("reviewStatus")))
                        {
                            int covered = nbdbReviewedCoveredCount(t.get("reviewComponentDetailJson"));
                            b.put("metric", "覆盖 " + covered + " / 9");
                            b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                            // Reviewed: green (per user spec, no self-report label).
                            b.put("tone", "ok");
                            state.headline = "覆盖 " + covered + " / 9";
                            if (!hasDeduct) { state.tone = "ok"; }
                        }
                        else
                        {
                            int covered = Math.max(0, Math.min(9, vals.getIntValue("coverage_count")));
                            b.put("metric", "覆盖 " + covered + " / 9");
                            b.put("detail", "提交日 " + effectiveSubmittedDate(t));
                            // Before review completion: yellow (per user spec, no self-report label).
                            b.put("tone", "warn");
                            state.headline = "覆盖 " + covered + " / 9";
                            if (!hasDeduct) { state.tone = "warn"; }
                        }
                    }
                    else { fillEmptyState(b, t, businessDate, false); state.headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; } }
                }
                state.blocks.add(b);
            }
            case "YJYA" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("应急预案与年度评估", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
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
                        state.headline = hasPlan && hasEval ? "提交日 " + dt : String.valueOf(b.get("metric"));
                        if (!hasPlan || !hasEval) { state.hasAlert = true; state.tone = "danger"; } else if (!hasDeduct) { state.tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); state.headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; } }
                }
                state.blocks.add(b);
            }
            case "LXRQD" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("应急联系人清单", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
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
                        state.headline = String.valueOf(b.get("metric"));
                        if (!hasList || !hasShot) { state.hasAlert = true; state.tone = "danger"; } else if (!hasDeduct) { state.tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); state.headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; } }
                }
                state.blocks.add(b);
            }
            case "YL" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("年度应急/容灾演练", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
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
                        state.headline = "已演练（" + dt + "）";
                        if (!hasDeduct) { state.tone = "ok"; }
                    }
                    else
                    {
                        b.put("metric", vals != null ? "未开展演练" : (t.get("freezeId") != null ? "缺报" : "尚未开展"));
                        b.put("tone", (inQ4 || t.get("freezeId") != null || vals != null) ? "danger" : "info");
                        state.headline = String.valueOf(b.get("metric"));
                        if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; }
                    }
                }
                state.blocks.add(b);
            }
            case "SLCS" -> {
                Map<String, Object> t = firstTask(tasks);
                Map<String, Object> b = baseBlock("漏洞扫描与渗透测试", t, businessDate);
                if (Boolean.TRUE.equals(b.get("unopened"))) { state.allUnopened = true; state.headline = "未开启（距开启 " + b.get("daysUntilOpen") + " 天）"; }
                else if (t == null) { state.headline = "暂未生成本年度任务"; }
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
                        state.headline = "未闭环 " + openVulns + " · 闭环记录" + (hasClosed ? "已传" : "未传");
                        if (openVulns > 0) { state.hasAlert = true; state.tone = "danger"; } else if (!hasDeduct) { state.tone = "ok"; }
                    }
                    else { fillEmptyState(b, t, businessDate, false); state.headline = String.valueOf(b.get("stateLabel")); if ("danger".equals(b.get("tone"))) { state.hasAlert = true; state.tone = "danger"; } }
                }
                state.blocks.add(b);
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
            }
        }
    }

    private void buildSpecialChannelCards(CardState state, String code, LocalDate businessDate, List<Map<String, Object>> tasks, List<Map<String, Object>> zgzlObligations)
    {
        switch (code)
        {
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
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
                    state.blocks.add(b);
                }
                state.headline = quarterHeadline(state.blocks);
                if (anyTone(state.blocks, "danger")) { state.hasAlert = true; state.tone = "danger"; }
                state.allUnopened = allBlocksUnopened(state.blocks);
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
                        state.hasPendingFill = true;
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
                    state.blocks.add(b);
                    state.headline = "全部闭环且无超期";
                    state.tone = "ok";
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
                    state.blocks.add(b1);
                    state.blocks.add(b2);
                    state.headline = "待整改 " + pendingYellow + " · 即将超期 " + dueSoonRed + "（已超期 " + overdueRed + "）";
                    state.hasAlert = true;
                    state.tone = (dueSoonRed > 0 || overdueRed > 0) ? "danger" : "warn";
                }
            }
        }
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
}
