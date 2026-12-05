package com.ca.report.it.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.exception.ServiceException;

/**
 * V2冻结材料的初判纯计算。只执行显式选否、数量缺漏及覆盖率规则，不读取数据库，
 * 不检查证明内容真实性，不进入旧A/B分流，不写年度得分。
 */
public final class QcInitialScoring
{
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    /** 与新冻结记录/任务快照的DECIMAL(6,2)范围一致。 */
    private static final BigDecimal MAX_POINTS = new BigDecimal("9999.99");
    private static final Set<String> ROOT_KEYS = Set.of("version", "missing_submission", "checks");
    private static final Set<String> COUNT_OPS = Set.of("count_lt", "row_count_lt", "attachment_count_lt");

    private QcInitialScoring() { }

    /** detailJson包含原始事实及未封顶扣分；deductAmount才是事项上限内的本次扣分。 */
    public record Result(BigDecimal deductAmount, String detailJson) { }

    private record Check(String op, String field, int expected, BigDecimal per, String reason,
                         String numeratorField, String denominatorField) { }
    private record Rule(BigDecimal missingPoints, String missingReason, List<Check> checks) { }

    /**
     * 规则必须明确version=2、missing_submission和checks（允许显式空数组）。
     * 无材料时只计算整次缺报，不再按每个字段重复处罚；仍先验证整份配置。
     * 调用方须先完成表单结构及附件权限校验，附件数量不等于真实性已核实。
     */
    public static Result evaluate(String ruleJson, BigDecimal fullScore, JSONObject values, boolean hasSubmission)
    {
        // Rule version is independent of workflow version. Preserve the strict V2 path
        // for existing tasks; component rules opt into their explicit V3 contract.
        if (QcScoreComponents.isV3(ruleJson))
        { return QcScoreComponents.evaluate(ruleJson, fullScore, values, hasSubmission); }
        BigDecimal full = points(fullScore, "事项分值");
        Rule rule = parseRule(ruleJson);
        JSONArray entries = new JSONArray();
        BigDecimal raw = ZERO;
        if (!hasSubmission)
        {
            raw = rule.missingPoints();
            entries.add(JSONObject.of("op", "missing_submission", "reason", rule.missingReason(),
                    "missing", 1, "points", raw));
        }
        else
        {
            if (values == null) { throw invalidValues("材料必须为有效对象"); }
            for (Check check : rule.checks())
            {
                if ("rate".equals(check.op()))
                {
                    int numerator = count(values.get(check.numeratorField()), false,
                            check.reason() + "：分子数量必须为非负整数");
                    int denominator = count(values.get(check.denominatorField()), false,
                            check.reason() + "：分母数量必须为非负整数");
                    if (numerator > denominator)
                    { throw invalidValues(check.reason() + "：分子数量不能大于分母数量"); }
                    // 应签0的覆盖率按已确认规则视为0；不要将0/0默认成满分或技术异常。
                    BigDecimal deduction = denominator == 0 ? check.per()
                            : check.per().multiply(BigDecimal.valueOf(denominator - numerator))
                                    .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
                    entries.add(JSONObject.of("op", check.op(), "num", check.numeratorField(),
                            "den", check.denominatorField(), "reason", check.reason(),
                            "actualNumerator", numerator, "actualDenominator", denominator,
                            "zeroDenominator", denominator == 0, "fullPoints", check.per(), "points", deduction));
                    raw = raw.add(deduction);
                    continue;
                }
                Object actual;
                int missing;
                if ("bool_false".equals(check.op()))
                {
                    Object value = values.get(check.field());
                    if (!(value instanceof Boolean)) { throw invalidValues(check.reason() + "：必须明确回答是或否"); }
                    actual = value;
                    missing = Boolean.FALSE.equals(value) ? 1 : 0;
                }
                else
                {
                    int count = switch (check.op())
                    {
                        case "count_lt" -> count(values.get(check.field()), false,
                                check.reason() + "：数量必须为非负整数");
                        case "row_count_lt" -> rowCount(values.get(check.field()), check.reason());
                        case "attachment_count_lt" -> attachmentCount(values.get(check.field()), check.reason());
                        default -> throw invalidRule("包含不支持的检查类型");
                    };
                    actual = count;
                    missing = Math.max(0, check.expected() - count);
                }
                BigDecimal deduction = check.per().multiply(BigDecimal.valueOf(missing));
                entries.add(JSONObject.of("op", check.op(), "field", check.field(), "reason", check.reason(),
                        "actual", actual, "expected", "bool_false".equals(check.op()) ? Boolean.TRUE : check.expected(),
                        "missing", missing, "per", check.per(), "points", deduction));
                raw = raw.add(deduction);
            }
        }
        BigDecimal deduction = raw.min(full).setScale(2, RoundingMode.UNNECESSARY);
        JSONObject details = JSONObject.of("version", 2, "basis", hasSubmission ? "submitted" : "missing_submission",
                "fullScore", full, "rawDeduct", raw, "deductAmount", deduction,
                "capped", raw.compareTo(full) > 0, "materialContentReviewed", false, "entries", entries);
        return new Result(deduction, details.toJSONString());
    }

    private static Rule parseRule(String json)
    {
        if (json == null || json.isBlank()) { throw invalidRule("未配置V2初判规则"); }
        JSONObject rule;
        try { rule = JSON.parseObject(json); }
        catch (RuntimeException e) { throw invalidRule("配置必须为有效JSON对象"); }
        if (rule == null || !ROOT_KEYS.containsAll(rule.keySet())) { throw invalidRule("配置包含不支持的属性"); }
        if (count(rule.get("version"), true, "版本必须为整数2") != 2) { throw invalidRule("版本必须为整数2"); }
        if (!(rule.get("missing_submission") instanceof JSONObject missing))
        { throw invalidRule("须明确配置整次缺报扣分"); }
        if (!Set.of("points", "reason").containsAll(missing.keySet()))
        { throw invalidRule("整次缺报配置包含不支持的属性"); }
        BigDecimal missingPoints = points(missing.get("points"), "整次缺报扣分");
        String missingReason = text(missing.get("reason"), "整次缺报原因");
        if (!(rule.get("checks") instanceof JSONArray checks)) { throw invalidRule("checks须为显式检查数组，可为空"); }
        List<Check> parsed = new ArrayList<>();
        Set<String> fields = new HashSet<>();
        for (int i = 0; i < checks.size(); i++)
        {
            if (!(checks.get(i) instanceof JSONObject check)) { throw invalidRule("第" + (i + 1) + "条检查须为对象"); }
            String op = text(check.get("op"), "检查类型");
            if ("rate".equals(op))
            {
                if (!Set.of("op", "num", "den", "points", "desc").containsAll(check.keySet()))
                { throw invalidRule("第" + (i + 1) + "条覆盖率检查包含不支持的属性"); }
                String numerator = text(check.get("num"), "覆盖率分子字段");
                String denominator = text(check.get("den"), "覆盖率分母字段");
                if (numerator.equals(denominator)) { throw invalidRule("覆盖率分子和分母不能使用同一字段"); }
                if (!fields.add(numerator) || !fields.add(denominator))
                { throw invalidRule("同一字段不能重复配置初判扣分"); }
                BigDecimal fullPoints = points(check.get("points"), "覆盖率分项满分");
                String reason = text(check.get("desc"), "检查说明");
                parsed.add(new Check(op, null, 0, fullPoints, reason, numerator, denominator));
                continue;
            }
            boolean booleanCheck = "bool_false".equals(op);
            if (!booleanCheck && !COUNT_OPS.contains(op)) { throw invalidRule("第" + (i + 1) + "条检查类型不受支持"); }
            Set<String> allowed = booleanCheck ? Set.of("op", "field", "per", "desc")
                    : Set.of("op", "field", "per", "desc", "expected");
            if (!allowed.containsAll(check.keySet())) { throw invalidRule("第" + (i + 1) + "条检查包含不支持的属性"); }
            String field = text(check.get("field"), "检查字段");
            if (!fields.add(field)) { throw invalidRule("同一字段不能重复配置初判扣分"); }
            int expected = booleanCheck ? 1 : count(check.get("expected"), true, "应交数量须为非负整数");
            BigDecimal per = points(check.get("per"), "单位扣分");
            String reason = text(check.get("desc"), "检查说明");
            parsed.add(new Check(op, field, expected, per, reason, null, null));
        }
        return new Rule(missingPoints, missingReason, List.copyOf(parsed));
    }

    private static String text(Object value, String name)
    {
        if (!(value instanceof String text) || text.isBlank()) { throw invalidRule(name + "不能为空"); }
        return text;
    }

    private static BigDecimal points(Object value, String name)
    {
        if (!(value instanceof Number)) { throw invalidRule(name + "须为非负数值，最多两位小数"); }
        try
        {
            BigDecimal amount = new BigDecimal(value.toString());
            if (amount.signum() < 0 || amount.scale() > 2 || amount.compareTo(MAX_POINTS) > 0)
            { throw new NumberFormatException(); }
            return amount.setScale(2, RoundingMode.UNNECESSARY);
        }
        catch (NumberFormatException | ArithmeticException e)
        { throw invalidRule(name + "须为0至9999.99的数值，最多两位小数"); }
    }

    private static int count(Object value, boolean configuration, String message)
    {
        try
        {
            if (!(value instanceof Number)) { throw new NumberFormatException(); }
            int count = new BigDecimal(value.toString()).intValueExact();
            if (count < 0) { throw new NumberFormatException(); }
            return count;
        }
        catch (NumberFormatException | ArithmeticException e)
        { throw configuration ? invalidRule(message) : invalidValues(message); }
    }

    private static int rowCount(Object value, String reason)
    {
        if (!(value instanceof JSONArray rows)) { throw invalidValues(reason + "：须提供记录数组，无记录时明确填空数组"); }
        for (Object raw : rows)
        {
            if (!(raw instanceof JSONArray row) || row.isEmpty()) { throw invalidValues(reason + "：记录行格式无效"); }
            boolean filled = false;
            for (Object cell : row)
            {
                if (!(cell instanceof String text)) { throw invalidValues(reason + "：记录单元格须为文本"); }
                filled |= !text.isBlank();
            }
            if (!filled) { throw invalidValues(reason + "：空白行不能计为有效记录"); }
        }
        return rows.size();
    }

    private static int attachmentCount(Object value, String reason)
    {
        if (!(value instanceof JSONArray ids)) { throw invalidValues(reason + "：须提供附件编号数组，无附件时明确填空数组"); }
        Set<Long> unique = new HashSet<>();
        for (Object raw : ids)
        {
            try
            {
                if (!(raw instanceof Number)) { throw new NumberFormatException(); }
                long id = new BigDecimal(raw.toString()).longValueExact();
                if (id <= 0 || !unique.add(id)) { throw new NumberFormatException(); }
            }
            catch (NumberFormatException | ArithmeticException e)
            { throw invalidValues(reason + "：附件编号须为不重复的正整数"); }
        }
        return ids.size();
    }

    private static ServiceException invalidRule(String message) { return new ServiceException("初判规则无效：" + message); }
    private static ServiceException invalidValues(String message) { return new ServiceException("冻结材料数据无效：" + message); }
}
