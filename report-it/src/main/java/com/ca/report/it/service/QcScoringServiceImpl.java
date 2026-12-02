package com.ca.report.it.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.utils.StringUtils;
import com.ca.report.it.domain.QcItem;
import com.ca.report.it.domain.QcScoreDetail;
import com.ca.report.it.domain.QcSubmission;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.mapper.QcItemMapper;
import com.ca.report.it.mapper.QcScoreDetailMapper;
import com.ca.report.it.mapper.QcSubmissionMapper;

/**
 * A 级事项机器判分：按 qc_it_item.rule_json 对提交值扣分，
 * 落 qc_it_score_detail（机构+事项+年度），无规则或需人工认定转待复核。
 *
 * deduct_json 条目结构：{period,batch,reason,points,type}
 * type=submit 本次提交扣分（重交按期间整体替换）/ agg 年度聚合（整体替换）/ review 人工复核扣分（只追加）
 */
@Service
@org.springframework.transaction.annotation.Transactional
public class QcScoringServiceImpl implements IQcScoringService
{
    @Autowired
    private QcItemMapper itemMapper;

    @Autowired
    private QcScoreDetailMapper scoreMapper;

    @Autowired
    private QcSubmissionMapper submissionMapper;

    @Override
    public String scoreOnSubmit(QcTask task, QcSubmission sub)
    {
        QcItem item = itemMapper.selectItemForUpdate(task.getItemId());
        if (sub.getRuleSnapshotJson() != null) { item = JSON.parseObject(sub.getRuleSnapshotJson(), QcItem.class); }
        String ruleStr = item.getRuleJson();
        if (StringUtils.isEmpty(ruleStr))
        {
            // 无机器规则：A 级不静默判分转待复核，B/C 级记录提交
            return "待复核";
        }
        JSONObject rule = JSON.parseObject(ruleStr);
        JSONObject values = JSON.parseObject(sub.getValuesJson());
        String period = task.getPeriodKey();
        String batch = task.getBatch();
        int year = parseYear(period);
        boolean needReview = false;
        List<Map<String, Object>> deducts = new ArrayList<>();

        JSONArray checks = rule.getJSONArray("checks");
        if (checks != null)
        {
            for (int i = 0; i < checks.size(); i++)
            {
                JSONObject c = checks.getJSONObject(i);
                if ("rate".equals(c.getString("op")))
                {
                    BigDecimal num = rateCount(values.get(c.getString("num")));
                    BigDecimal den = rateCount(values.get(c.getString("den")));
                    if (num.compareTo(den) > 0) { throw new com.ruoyi.common.exception.ServiceException("实签人数不能大于应签人数"); }
                    if (den.signum() == 0) { needReview = true; }
                }
                Map<String, Object> d = evalCheck(c, values, period, batch, item.getScore());
                if (d != null)
                {
                    deducts.add(d);
                }
            }
        }

        JSONObject nri = rule.getJSONObject("need_review_if");
        if (nri != null && hitNeedReviewIf(nri, values))
        {
            needReview = true;
        }

        JSONObject yearRule = rule.getJSONObject("year");
        if (yearRule != null)
        {
            String type = yearRule.getString("type");
            if ("batch_count".equals(type) && !needReview && StringUtils.isEmpty(rule.getString("review")))
            {
                // 年度批次数缺口，提交时重算并整体替换年度聚合条目
                Map<String, Object> d = evalBatchCount(yearRule, task, year);
                List<Map<String, Object>> agg = new ArrayList<>();
                if (d != null)
                {
                    agg.add(d);
                }
                upsert(task, item, "agg", agg);
            }
            else if ("interval_min".equals(type))
            {
                if (!checkInterval(yearRule, task))
                {
                    needReview = true;
                }
            }
        }

        if (StringUtils.isNotEmpty(rule.getString("review")))
        {
            needReview = true;
        }

        if (needReview)
        {
            // Pending replacement never clears the previous effective verdict.
            QcSubmission us = new QcSubmission();
            us.setSubId(sub.getSubId());
            us.setStatus("待复核");
            submissionMapper.updateSubmissionStatus(us);
            return "待复核";
        }
        upsert(task, item, "submit", deducts);
        return "已计分";
    }

    @Override
    public void scoreOnReview(QcTask task, QcSubmission sub, BigDecimal amount, String reason)
    {
        QcItem item = itemMapper.selectItemForUpdate(task.getItemId());
        if (sub.getRuleSnapshotJson() != null) { item = JSON.parseObject(sub.getRuleSnapshotJson(), QcItem.class); }
        List<Map<String, Object>> entries = new ArrayList<>();
        if (amount.signum() > 0) { entries.add(deductEntry(task.getPeriodKey(), task.getBatch(), reason, amount)); }
        upsert(task, item, "review", entries);
    }

    /** 单条提交时检查，命中返回扣分条目 {period,batch,reason,points}，未命中返回 null */
    private BigDecimal rateCount(Object value)
    {
        try
        {
            BigDecimal count = new BigDecimal(String.valueOf(value));
            if (count.signum() < 0 || count.stripTrailingZeros().scale() > 0) { throw new NumberFormatException(); }
            return count;
        }
        catch (Exception e) { throw new com.ruoyi.common.exception.ServiceException("签署人数必须为非负整数"); }
    }

    private Map<String, Object> evalCheck(JSONObject c, JSONObject values, String period, String batch, BigDecimal fullScore)
    {
        String op = c.getString("op");
        if ("bool_false".equals(op))
        {
            if (Boolean.FALSE.equals(values.getBoolean(c.getString("field"))))
            {
                return deductEntry(period, batch, c.getString("desc"), c.getBigDecimal("per"));
            }
        }
        else if ("cond_missing".equals(op))
        {
            boolean condHit = false;
            Boolean condBool = values.getBoolean(c.getString("cond_field"));
            if (Boolean.TRUE.equals(c.getBoolean("cond_value")))
            {
                condHit = Boolean.TRUE.equals(condBool);
            }
            else if (c.getString("cond_value") != null)
            {
                condHit = c.getString("cond_value").equals(values.getString(c.getString("cond_field")));
            }
            if (condHit && isEmptyValue(values.get(c.getString("field"))))
            {
                return deductEntry(period, batch, c.getString("desc"), c.getBigDecimal("per"));
            }
        }
        else if ("num_lt_expr".equals(op))
        {
            BigDecimal v = toNumber(values.get(c.getString("field")));
            BigDecimal threshold = evalExpr(c.getString("expr"), values);
            if (v != null && threshold != null && v.compareTo(threshold) < 0)
            {
                return deductEntry(period, batch, c.getString("desc"), c.getBigDecimal("per"));
            }
        }
        else if ("rate".equals(op))
        {
            BigDecimal num = toNumber(values.get(c.getString("num")));
            BigDecimal den = toNumber(values.get(c.getString("den")));
            if (num != null && den != null && den.compareTo(BigDecimal.ZERO) > 0)
            {
                if (num.compareTo(den) > 0)
                {
                    // 实签大于应签等异常，转人工认定
                    return null;
                }
                BigDecimal ratio = num.divide(den, 4, RoundingMode.HALF_UP);
                BigDecimal points = fullScore.multiply(BigDecimal.ONE.subtract(ratio)).setScale(1, RoundingMode.HALF_UP);
                if (points.compareTo(BigDecimal.ZERO) > 0)
                {
                    return deductEntry(period, batch, c.getString("desc") + "（比率" + ratio + "）", points);
                }
            }
        }
        return null;
    }

    private boolean hitNeedReviewIf(JSONObject nri, JSONObject values)
    {
        JSONArray anyFalse = nri.getJSONArray("any_false");
        boolean anyFalseHit = false;
        if (anyFalse != null)
        {
            for (int i = 0; i < anyFalse.size(); i++)
            {
                if (Boolean.FALSE.equals(values.getBoolean(anyFalse.getString(i))))
                {
                    anyFalseHit = true;
                    break;
                }
            }
        }
        String fn = nri.getString("field_nonempty");
        boolean fnHit = fn != null && StringUtils.isNotEmpty(values.getString(fn));
        return anyFalseHit && fnHit;
    }

    /** MM 年度批次数缺口：普通批（含普通加批）/特权批 已提交批次不足扣分，period=年度聚合整体替换 */
    private Map<String, Object> evalBatchCount(JSONObject yearRule, QcTask task, int year)
    {
        JSONObject batches = yearRule.getJSONObject("batches");
        if (batches == null || batches.isEmpty())
        {
            return null;
        }
        List<Map<String, Object>> counts = submissionMapper.countYearBatches(task.getOrgId(), task.getItemId(), year + "%");
        int normal = 0;
        int priv = 0;
        for (Map<String, Object> row : counts)
        {
            String b = String.valueOf(row.get("batch"));
            int n = ((Number) row.get("cnt")).intValue();
            if ("特权批".equals(b))
            {
                priv += n;
            }
            else if (b != null && b.startsWith("普通"))
            {
                normal += n;
            }
        }
        BigDecimal per = yearRule.getBigDecimal("per");
        BigDecimal missing = BigDecimal.ZERO;
        int expectNormal = batches.getIntValue("普通批");
        int expectPriv = batches.getIntValue("特权批");
        if (expectNormal > 0 && normal < expectNormal)
        {
            missing = missing.add(BigDecimal.valueOf(expectNormal - normal));
        }
        if (expectPriv > 0 && priv < expectPriv)
        {
            missing = missing.add(BigDecimal.valueOf(expectPriv - priv));
        }
        if (missing.compareTo(BigDecimal.ZERO) <= 0)
        {
            return null;
        }
        String periodKey = year + "年聚合";
        return deductEntry(periodKey, "年度", yearRule.getString("desc"), per.multiply(missing).setScale(1, RoundingMode.HALF_UP));
    }

    /** HFTL 年度内两次演练日期间隔校验，不足 min 个月返回 false 转人工认定 */
    private boolean checkInterval(JSONObject yearRule, QcTask task)
    {
        int months = yearRule.getIntValue("months");
        String dateField = yearRule.getString("date_field");
        if (months <= 0 || StringUtils.isEmpty(dateField))
        {
            return true;
        }
        List<LocalDate> dates = new ArrayList<>();
        List<String> subs = submissionMapper.selectYearSubValues(task.getOrgId(), task.getItemId(), parseYear(task.getPeriodKey()) + "%");
        for (String vj : subs)
        {
            try
            {
                String d = JSON.parseObject(vj).getString(dateField);
                if (StringUtils.isNotEmpty(d))
                {
                    dates.add(LocalDate.parse(d, DateTimeFormatter.ofPattern("yyyy-MM-dd")));
                }
            }
            catch (Exception ignored)
            {
            }
        }
        if (dates.size() < 2)
        {
            return true;
        }
        dates.sort(LocalDate::compareTo);
        long minGap = Long.MAX_VALUE;
        for (int i = 1; i < dates.size(); i++)
        {
            long gap = java.time.temporal.ChronoUnit.DAYS.between(dates.get(i - 1), dates.get(i));
            if (gap < minGap)
            {
                minGap = gap;
            }
        }
        return minGap >= (long) (months * 30.4);
    }

    /**
     * 写入扣分并重算年度分。
     * type=submit：先移除同期间旧 submit 条目（重交重算），再追加；
     * type=agg：移除全部旧 agg 条目再追加；
     * type=review：只追加。
     */
    private void upsert(QcTask task, QcItem item, String type, List<Map<String, Object>> entries)
    {
        int year = parseYear(task.getPeriodKey());
        QcScoreDetail sd = scoreMapper.selectByOrgItemYear(task.getOrgId(), task.getItemId(), year);
        JSONArray arr;
        if (sd == null || StringUtils.isEmpty(sd.getDeductJson()))
        {
            arr = new JSONArray();
        }
        else
        {
            arr = JSON.parseArray(sd.getDeductJson());
        }
        for (int i = arr.size() - 1; i >= 0; i--)
        {
            JSONObject e = arr.getJSONObject(i);
            String et = StringUtils.isEmpty(e.getString("type")) ? "submit" : e.getString("type");
            if (("submit".equals(type) || "review".equals(type)) && java.util.Set.of("submit", "review", "period").contains(et)
                    && task.getPeriodKey().equals(e.getString("period")))
            {
                arr.remove(i);
            }
            if ("agg".equals(type) && "agg".equals(et))
            {
                arr.remove(i);
            }
        }
        for (Map<String, Object> d : entries)
        {
            JSONObject e = new JSONObject();
            e.put("period", d.get("period"));
            e.put("batch", d.get("batch"));
            e.put("reason", d.get("reason"));
            e.put("points", d.get("points"));
            e.put("type", type);
            arr.add(e);
        }
        BigDecimal finalScore = item.getScore().subtract(sumDeducts(arr.toJSONString())).max(BigDecimal.ZERO).setScale(1, RoundingMode.HALF_UP);
        if (sd == null)
        {
            sd = new QcScoreDetail();
            sd.setOrgId(task.getOrgId());
            sd.setItemId(task.getItemId());
            sd.setYear(year);
            sd.setDeductJson(arr.toJSONString());
            sd.setFinalScore(finalScore);
            sd.setStatus("进行中");
            sd.setSource("review".equals(type) ? "review" : "auto");
            scoreMapper.insertScoreDetail(sd);
        }
        else
        {
            sd.setDeductJson(arr.toJSONString());
            sd.setFinalScore(finalScore);
            scoreMapper.updateScoreDetail(sd);
        }
    }

    @Override
    public void appendDeduct(Long orgId, Long itemId, Integer year, String period, String batch,
                             String reason, BigDecimal points, String source, String type)
    {
        QcItem item = itemMapper.selectItemForUpdate(itemId);
        QcScoreDetail sd = scoreMapper.selectByOrgItemYear(orgId, itemId, year);
        JSONArray arr;
        if (sd == null || StringUtils.isEmpty(sd.getDeductJson()))
        {
            arr = new JSONArray();
        }
        else
        {
            arr = JSON.parseArray(sd.getDeductJson());
        }
        // 同 period+type 幂等替换（逾期扫描重跑不重复累计）
        for (int i = arr.size() - 1; i >= 0; i--)
        {
            JSONObject e = arr.getJSONObject(i);
            String et = StringUtils.isEmpty(e.getString("type")) ? "submit" : e.getString("type");
            if (type.equals(et) && period.equals(e.getString("period")))
            {
                arr.remove(i);
            }
        }
        JSONObject e = new JSONObject();
        e.put("period", period);
        e.put("batch", batch);
        e.put("reason", reason);
        e.put("points", points == null ? BigDecimal.ZERO : points);
        e.put("type", type);
        arr.add(e);
        BigDecimal finalScore = item.getScore().subtract(sumDeducts(arr.toJSONString())).max(BigDecimal.ZERO).setScale(1, RoundingMode.HALF_UP);
        if (sd == null)
        {
            sd = new QcScoreDetail();
            sd.setOrgId(orgId);
            sd.setItemId(itemId);
            sd.setYear(year);
            sd.setDeductJson(arr.toJSONString());
            sd.setFinalScore(finalScore);
            sd.setStatus("进行中");
            sd.setSource(source);
            scoreMapper.insertScoreDetail(sd);
        }
        else
        {
            sd.setDeductJson(arr.toJSONString());
            sd.setFinalScore(finalScore);
            scoreMapper.updateScoreDetail(sd);
        }
    }

    @Override
    public void removePeriodDeduct(Long orgId, Long itemId, String period, String type)
    {
        QcItem item = itemMapper.selectItemForUpdate(itemId);
        QcScoreDetail sd = scoreMapper.selectByOrgItemYear(orgId, itemId, parseYear(period));
        if (sd == null || StringUtils.isEmpty(sd.getDeductJson()))
        {
            return;
        }
        JSONArray arr = JSON.parseArray(sd.getDeductJson());
        boolean changed = false;
        for (int i = arr.size() - 1; i >= 0; i--)
        {
            JSONObject e = arr.getJSONObject(i);
            String et = StringUtils.isEmpty(e.getString("type")) ? "submit" : e.getString("type");
            if (type.equals(et) && period.equals(e.getString("period")))
            {
                arr.remove(i);
                changed = true;
            }
        }
        if (!changed)
        {
            return;
        }
        sd.setDeductJson(arr.toJSONString());
        sd.setFinalScore(item.getScore().subtract(sumDeducts(arr.toJSONString())).max(BigDecimal.ZERO).setScale(1, RoundingMode.HALF_UP));
        scoreMapper.updateScoreDetail(sd);
    }

    @Override
    public BigDecimal sumDeducts(String deductJson)
    {
        BigDecimal sum = BigDecimal.ZERO;
        if (StringUtils.isNotEmpty(deductJson))
        {
            for (Object o : JSON.parseArray(deductJson))
            {
                JSONObject e = (JSONObject) o;
                BigDecimal p = e.getBigDecimal("points");
                if (p != null)
                {
                    sum = sum.add(p);
                }
            }
        }
        return sum;
    }

    @Override
    public void upsertLedger(Long orgId, Integer year, List<Map<String, Object>> entries, String source)
    {
        QcItem item = itemMapper.selectItemByCode("ZGZL");
        if (item == null)
        {
            throw new com.ruoyi.common.exception.ServiceException("台账事项 ZGZL 不存在");
        }
        item = itemMapper.selectItemForUpdate(item.getItemId());
        QcScoreDetail sd = scoreMapper.selectByOrgItemYear(orgId, item.getItemId(), year);
        JSONArray arr;
        if (sd == null || StringUtils.isEmpty(sd.getDeductJson()))
        {
            arr = new JSONArray();
        }
        else
        {
            arr = JSON.parseArray(sd.getDeductJson());
        }
        for (int i = arr.size() - 1; i >= 0; i--)
        {
            JSONObject e = arr.getJSONObject(i);
            if ("ledger".equals(e.getString("type")))
            {
                arr.remove(i);
            }
        }
        for (Map<String, Object> d : entries)
        {
            JSONObject e = new JSONObject();
            e.put("period", d.get("period"));
            e.put("batch", d.get("batch"));
            e.put("reason", d.get("reason"));
            e.put("points", d.get("points"));
            e.put("type", "ledger");
            arr.add(e);
        }
        BigDecimal finalScore = item.getScore().subtract(sumDeducts(arr.toJSONString())).max(BigDecimal.ZERO).setScale(1, RoundingMode.HALF_UP);
        if (sd == null)
        {
            sd = new QcScoreDetail();
            sd.setOrgId(orgId);
            sd.setItemId(item.getItemId());
            sd.setYear(year);
            sd.setDeductJson(arr.toJSONString());
            sd.setFinalScore(finalScore);
            sd.setStatus("进行中");
            sd.setSource(source);
            scoreMapper.insertScoreDetail(sd);
        }
        else
        {
            sd.setDeductJson(arr.toJSONString());
            sd.setFinalScore(finalScore);
            scoreMapper.updateScoreDetail(sd);
        }
    }

    private Map<String, Object> deductEntry(String period, String batch, String reason, BigDecimal points)
    {
        Map<String, Object> m = new HashMap<>();
        m.put("period", period);
        m.put("batch", batch);
        m.put("reason", reason);
        m.put("points", points == null ? BigDecimal.ZERO : points);
        return m;
    }

    private boolean isEmptyValue(Object v)
    {
        return v == null || (v instanceof JSONArray && ((JSONArray) v).isEmpty())
                || (v instanceof String && ((String) v).isEmpty());
    }

    /** 简单表达式：支持 "0.1*field" 形式 */
    private BigDecimal evalExpr(String expr, JSONObject values)
    {
        if (StringUtils.isEmpty(expr))
        {
            return null;
        }
        try
        {
            if (expr.contains("*"))
            {
                String[] parts = expr.split("\\*", 2);
                BigDecimal a = new BigDecimal(parts[0].trim());
                BigDecimal b = toNumber(values.get(parts[1].trim()));
                return b == null ? null : a.multiply(b);
            }
            return new BigDecimal(expr.trim());
        }
        catch (Exception e)
        {
            return null;
        }
    }

    private BigDecimal toNumber(Object v)
    {
        if (v == null)
        {
            return null;
        }
        if (v instanceof Number)
        {
            return new BigDecimal(String.valueOf(v));
        }
        try
        {
            return new BigDecimal(String.valueOf(v).trim());
        }
        catch (Exception e)
        {
            return null;
        }
    }

    private int parseYear(String periodKey)
    {
        return Integer.parseInt(periodKey.substring(0, 4));
    }
}
