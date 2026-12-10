package com.ca.report.it.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.exception.ServiceException;

/** Pure V3 score policy/fact calculator. No database access or implicit live-year budget. */
public final class QcScoreComponents
{
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal MAX_POINTS = new BigDecimal("9999.99");
    private static final Set<String> ROOT_KEYS = Set.of("version", "scorePolicy", "missing_submission", "checks");
    private static final Set<String> FACT_KEYS = Set.of("componentId", "ruleId", "factCode", "points", "reason", "op",
            "field", "fields", "actual", "expected", "missing", "per", "num", "den", "numerator", "denominator",
            "zeroDenominator", "fullPoints", "conditionMet", "threshold", "previousField", "previous", "months");
    private static final Set<String> OPS = Set.of("bool_false", "count_lt", "count_gt", "row_count_lt", "attachment_count_lt", "rate", "all_attachments_missing", "any_attachments_missing", "natural_months_lt");

    /** Namespace comes from the trusted caller's task or exact annual record/submission identity. */
    public record Contribution(String namespace, String detailJson) { }
    private record Component(String id, String label, BigDecimal cap, String aggregation,String zeroDenominatorPolicy) { }
    private record Policy(JSONObject json, BigDecimal itemCap, Map<String,Component> components) { }
    private record Rule(Policy policy, JSONArray missing, JSONArray checks) { }

    private QcScoreComponents() { }

    /** Parsing errors continue through the original V2 validator, retaining its error behavior. */
    public static boolean isV3(String ruleJson)
    {
        try
        {
            JSONObject rule = JSON.parseObject(ruleJson);
            return rule != null && rule.get("version") instanceof Number n
                    && new BigDecimal(n.toString()).compareTo(BigDecimal.valueOf(3)) == 0;
        }
        catch (RuntimeException ignored) { return false; }
    }

    /** Normalized policy snapshot, useful to services validating a common annual component policy. */
    public static JSONObject scorePolicy(String ruleJson, BigDecimal fullScore)
    { return copy(parseRule(ruleJson, fullScore).policy().json()); }

    /** Invoked by QcInitialScoring when version=3; material quality is never inferred from content. */
    public static QcInitialScoring.Result evaluate(String ruleJson, BigDecimal fullScore, JSONObject values, boolean hasSubmission)
    {
        Rule rule = parseRule(ruleJson, fullScore);
        List<JSONObject> facts = new ArrayList<>();
        if (!hasSubmission)
        {
            for (Object raw : rule.missing())
            {
                JSONObject fact = copy((JSONObject) raw);
                fact.put("op", "missing_submission");
                facts.add(normalizeFact(fact, rule.policy()));
            }
        }
        else
        {
            if (values == null) { throw invalid("冻结材料须为有效对象"); }
            for (Object raw : rule.checks())
            {
                JSONObject check = (JSONObject) raw;
                Component component = rule.policy().components().get(check.getString("componentId"));
                JSONObject fact = baseFact(check.getString("componentId"), check.getString("id"),
                        check.getString("id"), check.getString("desc"), check.getString("op"));
                if (!conditionMatches(check.getJSONObject("when"), values)
                        || isSkippedByParentFalse(rule.policy(), check, values))
                {
                    // A non-applicable weighted contribution cannot supply an invented rate denominator.
                    if ("WEIGHTED_RATE".equals(component.aggregation()))
                    { throw invalid("加权报送率条件未满足，缺少可计算的真实应报量"); }
                    fact.put("points", ZERO);fact.put("conditionMet", false);facts.add(fact);continue;
                }
                String op = check.getString("op");
                if ("rate".equals(op))
                {
                    long numerator = count(values.get(check.getString("num")), "报送率分子");
                    long denominator = count(values.get(check.getString("den")), "报送率分母");
                    if (numerator > denominator) { throw invalid("报送率分子不能大于分母"); }
                    if (denominator == 0 && "WEIGHTED_RATE".equals(component.aggregation()) && !"ZERO_RATE".equals(component.zeroDenominatorPolicy()))
                    { throw invalid("加权报送率应报量为0的业务口径尚未确定，不能默认满分或零分"); }
                    BigDecimal points = money(check.get("points"), "报送率分项分值");
                    fact.put("points", rateDeduct(points, numerator, denominator, true));
                    fact.put("numerator", numerator);fact.put("denominator", denominator);
                    fact.put("num", check.getString("num"));fact.put("den", check.getString("den"));
                    fact.put("zeroDenominator", denominator == 0);fact.put("fullPoints", points);
                }
                else if ("all_attachments_missing".equals(op) || "any_attachments_missing".equals(op))
                {
                    JSONArray fields = check.getJSONArray("fields");boolean allMissing = true,anyMissing=false;
                    JSONArray actual = new JSONArray();
                    for (Object rawField : fields)
                    {
                        String field = (String) rawField;long amount = attachmentCount(values, field);
                        actual.add(JSONObject.of("field", field, "count", amount));allMissing &= amount == 0;anyMissing |= amount == 0;
                    }
                    fact.put("fields", fields);fact.put("actual", actual);
                    boolean deduct="all_attachments_missing".equals(op)?allMissing:anyMissing;
                    fact.put("points", deduct ? money(check.get("points"), "附件缺漏扣分") : ZERO);
                }
                else if ("natural_months_lt".equals(op))
                {
                    String field=check.getString("field"),previousField=check.getString("previousField");
                    LocalDate current=businessDate(values.get(field),"本次实际执行日期");Object rawPrevious=values.get(previousField);
                    LocalDate previous=rawPrevious==null || (rawPrevious instanceof String text && text.isBlank())?null:businessDate(rawPrevious,"前次有效执行日期");
                    long months=count(check.get("months"),"自然月间隔");boolean tooSoon=previous!=null && current.isBefore(previous.plusMonths(months));
                    fact.put("field",field);fact.put("actual",current.toString());fact.put("previousField",previousField);
                    fact.put("previous",previous==null?null:previous.toString());fact.put("months",months);
                    fact.put("points",tooSoon?money(check.get("per"),"间隔不足扣分"):ZERO);
                }
                else
                {
                    String field = check.getString("field");fact.put("field", field);
                    long expected, missing;Object actual;
                    if ("bool_false".equals(op))
                    {
                        actual = values.get(field);
                        if (!(actual instanceof Boolean)) { throw invalid(check.getString("desc") + "：必须明确回答是或否"); }
                        expected = 1;missing = Boolean.FALSE.equals(actual) ? 1 : 0;
                    }
                    else
                    {
                        expected = count(check.get("count_gt".equals(op)?"threshold":"expected"), "count_gt".equals(op)?"数量阈值":"应交数量");
                        long actualCount = switch (op)
                        {
                            case "count_lt", "count_gt" -> count(values.get(field), "实际数量");
                            case "row_count_lt" -> "missing_quarter_reports".equals(check.getString("id"))
                                && "2026.PPL".equals(rule.policy().json().getString("policyId"))
                                ? countPplQuarterReports(values) : rowCount(values.get(field));
                            case "attachment_count_lt" -> attachmentCount(values, field);
                            default -> throw invalid("不支持的分项检查类型");
                        };
                        actual = actualCount;missing = "count_gt".equals(op)?Math.max(0, actualCount-expected):Math.max(0, expected-actualCount);
                    }
                    BigDecimal per = money(check.get("per"), "单位扣分");
                    fact.put("actual", actual);fact.put("expected", expected);fact.put("missing", missing);fact.put("per", per);
                    if("count_gt".equals(op))fact.put("threshold",expected);
                    fact.put("points", per.multiply(BigDecimal.valueOf(missing)));
                }
                facts.add(normalizeFact(fact, rule.policy()));
            }
        }
        addZeroComponents(rule.policy(), facts);
        return detail(rule.policy(), facts, hasSubmission ? "submitted" : "missing_submission");
    }

    /** Full final facts replace a decision scope; a scalar total cannot identify component budgets. */
    public static QcInitialScoring.Result normalizeDecision(String ruleJson, BigDecimal fullScore, JSONArray finalFacts)
    {
        Policy policy = parseRule(ruleJson, fullScore).policy();
        List<JSONObject> facts = normalizeFacts(finalFacts, policy, true);
        return detail(policy, facts, "manual_final");
    }

    /** Select current effective task/record decisions before calling this pure annual aggregation. */
    public static QcInitialScoring.Result aggregate(JSONObject scorePolicy, List<Contribution> contributions)
    {
        Policy policy = parsePolicy(scorePolicy, null);
        if (contributions == null) { throw invalid("须明确提供有效计分贡献，无贡献时提供空列表"); }
        Map<String,JSONObject> unique = new LinkedHashMap<>();
        for (Contribution contribution : contributions)
        {
            if (contribution == null || contribution.namespace() == null
                    || !contribution.namespace().matches("[A-Za-z0-9_.:/-]{1,200}"))
            { throw invalid("每份计分贡献须有任务或材料版本命名空间"); }
            JSONObject source;
            try { source = JSON.parseObject(contribution.detailJson()); }
            catch (RuntimeException e) { throw invalid("计分贡献明细不是有效JSON"); }
            if (source == null || !(source.get("version") instanceof Number version)
                    || new BigDecimal(version.toString()).compareTo(BigDecimal.valueOf(3)) != 0)
            { throw invalid("分项年度汇总不能静默采用缺明细的旧版总扣分"); }
            Policy sourcePolicy = parsePolicy(source.getJSONObject("scorePolicy"), policy.itemCap());
            if (!canonical(policy.json()).equals(canonical(sourcePolicy.json())))
            { throw invalid("同年度同事项的分项政策快照不一致"); }
            List<JSONObject> facts = normalizeFacts(source.getJSONArray("facts"), policy, true);
            for (JSONObject fact : facts)
            {
                String identity = contribution.namespace() + "\u0000" + fact.getString("factCode");
                JSONObject old = unique.putIfAbsent(identity, fact);
                if (old != null && !canonical(old).equals(canonical(fact)))
                { throw invalid("同一来源事实有互相冲突的有效裁定，不得自动重复或择高计分"); }
            }
        }
        List<JSONObject> namespaced = new ArrayList<>();
        for (var entry : unique.entrySet())
        {
            JSONObject fact = copy(entry.getValue());
            fact.put("namespace", entry.getKey().substring(0, entry.getKey().indexOf('\u0000')));namespaced.add(fact);
        }
        return detail(policy, namespaced, "effective_contributions");
    }

    private static Rule parseRule(String json, BigDecimal fullScore)
    {
        JSONObject rule;
        try { rule = JSON.parseObject(json); }
        catch (RuntimeException e) { throw invalid("规则不是有效JSON对象"); }
        if (rule == null || !ROOT_KEYS.containsAll(rule.keySet()) || !(rule.get("version") instanceof Number version)
                || new BigDecimal(version.toString()).compareTo(BigDecimal.valueOf(3)) != 0)
        { throw invalid("须显式使用version=3及规定的分项规则字段"); }
        Policy policy = parsePolicy(rule.getJSONObject("scorePolicy"), fullScore);
        JSONObject missing = rule.getJSONObject("missing_submission");
        if (missing == null || !Set.of("facts").containsAll(missing.keySet()) || !(missing.get("facts") instanceof JSONArray allocations))
        { throw invalid("缺报须显式声明分项facts数组，可为空但不能凭总额猜分项"); }
        // Missing declarations use the same fact validator, while omitted SUM components receive explicit zero facts.
        List<JSONObject> missingFacts = normalizeFacts(allocations, policy, false);
        if (!(rule.get("checks") instanceof JSONArray checks)) { throw invalid("须显式声明checks数组"); }
        Set<String> ids = new HashSet<>();
        for (Object raw : checks)
        {
            if (!(raw instanceof JSONObject check)) { throw invalid("检查规则须为对象"); }
            String op = text(check.get("op"), "检查类型", 64);
            if (!OPS.contains(op)) { throw invalid("包含不支持的检查类型"); }
            String id = identifier(check.get("id"), "规则ID");
            if (!ids.add(id)) { throw invalid("规则ID不能重复"); }
            String componentId = identifier(check.get("componentId"), "分项ID");
            Component component = policy.components().get(componentId);
            if (component == null) { throw invalid("检查引用未知分项"); }
            text(check.get("desc"), "扣分说明", 1000);
            Set<String> allowed = new HashSet<>(Set.of("id", "componentId", "op", "desc", "when"));
            if ("rate".equals(op))
            {
                allowed.addAll(Set.of("num", "den", "points"));
                String num = text(check.get("num"), "分子字段", 128), den = text(check.get("den"), "分母字段", 128);
                if (num.equals(den)) { throw invalid("分子分母字段不能相同"); }
                BigDecimal points = money(check.get("points"), "报送率分值");
                if ("WEIGHTED_RATE".equals(component.aggregation()) && points.compareTo(component.cap()) != 0)
                { throw invalid("加权报送率检查分值必须等于该分项年度额度"); }
            }
            else
            {
                if ("WEIGHTED_RATE".equals(component.aggregation())) { throw invalid("加权报送率分项仅接受rate检查"); }
                if ("all_attachments_missing".equals(op) || "any_attachments_missing".equals(op))
                {
                    allowed.addAll(Set.of("fields", "points"));
                    fields(check.get("fields"));money(check.get("points"), "全缺扣分");
                }
                else if("natural_months_lt".equals(op))
                {
                    allowed.addAll(Set.of("field","previousField","months","per"));
                    String field=text(check.get("field"),"本次执行日期字段",128),previous=text(check.get("previousField"),"前次日期上下文字段",128);
                    if(field.equals(previous) || !previous.startsWith("_qc_"))throw invalid("前次有效日期须使用独立的服务端_qc_上下文字段");
                    long months=count(check.get("months"),"自然月间隔");if(months<1 || months>1200)throw invalid("自然月间隔须为1至1200");
                    money(check.get("per"),"间隔不足扣分");
                }
                else
                {
                    allowed.addAll(Set.of("field", "per"));text(check.get("field"), "检查字段", 128);money(check.get("per"), "单位扣分");
                    if (!"bool_false".equals(op))
                    {String quantityKey="count_gt".equals(op)?"threshold":"expected";allowed.add(quantityKey);count(check.get(quantityKey), "数量阈值或应交数量");}
                }
            }
            if (!allowed.containsAll(check.keySet())) { throw invalid("检查含未定义字段"); }
            if (check.containsKey("when")) { validateCondition(check.get("when")); }
        }
        JSONArray normalizedMissing = new JSONArray();normalizedMissing.addAll(missingFacts);
        return new Rule(policy, normalizedMissing, checks);
    }

    private static Policy parsePolicy(JSONObject raw, BigDecimal fullScore)
    {
        if (raw == null || !Set.of("policyId", "revision", "itemCap", "components", "missingRecordComponentId").containsAll(raw.keySet()))
        { throw invalid("分项政策字段缺失或含未定义字段"); }
        String policyId = identifier(raw.get("policyId"), "政策ID");long revision = count(raw.get("revision"), "政策版本");
        if (revision < 1) { throw invalid("政策版本须为正整数"); }
        BigDecimal itemCap = money(raw.get("itemCap"), "事项上限");
        if (fullScore != null && itemCap.compareTo(money(fullScore, "事项满分")) != 0)
        { throw invalid("分项政策事项上限与任务满分快照不一致"); }
        if (!(raw.get("components") instanceof JSONArray rawComponents) || rawComponents.isEmpty())
        { throw invalid("须至少定义一个分项"); }
        Map<String,Component> components = new TreeMap<>();
        for (Object value : rawComponents)
        {
            if (!(value instanceof JSONObject component) || !Set.of("id", "label", "cap", "aggregation","zeroDenominatorPolicy").containsAll(component.keySet()))
            { throw invalid("分项定义含未定义字段"); }
            String id = identifier(component.get("id"), "分项ID"), label = text(component.get("label"), "分项名称", 200);
            String aggregation = text(component.get("aggregation"), "分项累计方式", 32);
            if (!Set.of("SUM", "WEIGHTED_RATE").contains(aggregation)) { throw invalid("不支持的分项累计方式"); }
            String zeroPolicy=component.getString("zeroDenominatorPolicy");
            if(zeroPolicy!=null && (!"WEIGHTED_RATE".equals(aggregation)||!"ZERO_RATE".equals(zeroPolicy)))throw invalid("零应报量政策仅支持已明确的加权零报送率");
            BigDecimal cap = money(component.get("cap"), "分项上限");
            if (cap.compareTo(itemCap) > 0 || components.putIfAbsent(id, new Component(id, label, cap, aggregation,zeroPolicy)) != null)
            { throw invalid("分项ID重复或额度大于事项满分"); }
        }
        JSONArray normalized = new JSONArray();
        for (Component component : components.values())
        { var row=JSONObject.of("id", component.id(), "label", component.label(), "cap", component.cap(), "aggregation", component.aggregation());
            if(component.zeroDenominatorPolicy()!=null)row.put("zeroDenominatorPolicy",component.zeroDenominatorPolicy());normalized.add(row); }
        JSONObject snapshot = JSONObject.of("policyId", policyId, "revision", revision, "itemCap", itemCap, "components", normalized);
        if(raw.containsKey("missingRecordComponentId"))
        {
            String missingComponent=identifier(raw.get("missingRecordComponentId"),"年度缺量分项ID");
            if(!components.containsKey(missingComponent))throw invalid("年度缺量分项未在政策中定义");
            if(!"SUM".equals(components.get(missingComponent).aggregation()))throw invalid("年度缺量必须归入SUM分项");
            snapshot.put("missingRecordComponentId",missingComponent);
        }
        return new Policy(snapshot, itemCap, components);
    }

    private static List<JSONObject> normalizeFacts(JSONArray raw, Policy policy, boolean requireComplete)
    {
        if (raw == null) { throw invalid("须提交完整最终facts数组"); }
        List<JSONObject> facts = new ArrayList<>();Set<String> codes = new HashSet<>(), covered = new HashSet<>();
        for (Object value : raw)
        {
            if (!(value instanceof JSONObject object)) { throw invalid("计分事实须为对象"); }
            JSONObject fact = normalizeFact(object, policy);
            if (!codes.add(fact.getString("factCode"))) { throw invalid("同一裁定范围的factCode不能重复"); }
            covered.add(fact.getString("componentId"));facts.add(fact);
        }
        if (requireComplete && !covered.equals(policy.components().keySet()))
        { throw invalid("完整最终裁定须覆盖每个分项，无扣分分项也须明确提供0分事实"); }
        return facts;
    }

    private static JSONObject normalizeFact(JSONObject raw, Policy policy)
    {
        if (!FACT_KEYS.containsAll(raw.keySet())) { throw invalid("计分事实含未定义字段"); }
        JSONObject fact = copy(raw);
        String componentId = identifier(fact.get("componentId"), "事实分项ID");Component component = policy.components().get(componentId);
        if (component == null) { throw invalid("计分事实引用未知分项"); }
        fact.put("componentId", componentId);fact.put("ruleId", identifier(fact.get("ruleId"), "事实规则ID"));
        fact.put("factCode", identifier(fact.get("factCode"), "事实代码"));fact.put("reason", text(fact.get("reason"), "事实原因", 1000));
        BigDecimal points = rawMoney(fact.get("points"), "事实扣分");fact.put("points", points);
        fact.put("op", fact.containsKey("op") ? text(fact.get("op"), "事实类型", 64) : "manual");
        if ("WEIGHTED_RATE".equals(component.aggregation()))
        {
            long numerator = count(fact.get("numerator"), "加权报送率分子"), denominator = count(fact.get("denominator"), "加权报送率分母");
            if (numerator > denominator) { throw invalid("加权报送率分子不能大于分母"); }
            if (denominator == 0 && !"ZERO_RATE".equals(component.zeroDenominatorPolicy())) { throw invalid("加权报送率应报量为0的业务口径尚未确定"); }
            BigDecimal expected = rateDeduct(component.cap(), numerator, denominator, "ZERO_RATE".equals(component.zeroDenominatorPolicy()));
            if (points.compareTo(expected) != 0) { throw invalid("加权报送率扣分须与认定的分子分母一致"); }
            fact.put("numerator", numerator);fact.put("denominator", denominator);
        }
        else if (fact.containsKey("numerator") || fact.containsKey("denominator"))
        {
            long numerator = count(fact.get("numerator"), "报送率分子"), denominator = count(fact.get("denominator"), "报送率分母");
            if (numerator > denominator) { throw invalid("报送率分子不能大于分母"); }
            fact.put("numerator", numerator);fact.put("denominator", denominator);
        }
        return fact;
    }

    private static void addZeroComponents(Policy policy, List<JSONObject> facts)
    {
        Set<String> covered = new HashSet<>(), codes = new HashSet<>();
        for (JSONObject fact : facts)
        {
            covered.add(fact.getString("componentId"));
            if (!codes.add(fact.getString("factCode"))) { throw invalid("同一初判范围事实代码冲突"); }
        }
        for (Component component : policy.components().values())
        {
            if (covered.contains(component.id())) { continue; }
            if ("WEIGHTED_RATE".equals(component.aggregation()))
            { throw invalid("加权报送率缺少真实计数事实，不能补造0分明细"); }
            JSONObject zero = baseFact(component.id(), "zero." + component.id(), "zero." + component.id(), "本轮该分项无已确定扣分", "no_deduction");
            zero.put("points", ZERO);facts.add(zero);
        }
    }

    private static QcInitialScoring.Result detail(Policy policy, List<JSONObject> facts, String basis)
    {
        JSONArray components = new JSONArray();BigDecimal rawTotal = ZERO, cappedTotal = ZERO;
        for (Component component : policy.components().values())
        {
            BigDecimal raw = ZERO, numerator = BigDecimal.ZERO, denominator = BigDecimal.ZERO;int weightedFacts=0;
            for (JSONObject fact : facts)
            {
                if (!component.id().equals(fact.getString("componentId"))) { continue; }
                if ("SUM".equals(component.aggregation())) { raw = raw.add(fact.getBigDecimal("points")); }
                else { numerator = numerator.add(fact.getBigDecimal("numerator"));denominator = denominator.add(fact.getBigDecimal("denominator"));weightedFacts++; }
            }
            JSONObject row = JSONObject.of("componentId", component.id(), "label", component.label(), "cap", component.cap(), "aggregation", component.aggregation());
            if ("WEIGHTED_RATE".equals(component.aggregation()))
            {
                // An empty year has no current contribution, unlike an explicitly submitted 0/0 fact.
                raw = denominator.signum() == 0 ? weightedFacts>0 && "ZERO_RATE".equals(component.zeroDenominatorPolicy()) ? component.cap() : ZERO
                    : component.cap().multiply(denominator.subtract(numerator)).divide(denominator, 2, RoundingMode.HALF_UP);
                row.put("numerator", numerator);row.put("denominator", denominator);
            }
            BigDecimal capped = raw.min(component.cap()).setScale(2, RoundingMode.UNNECESSARY);
            row.put("rawDeduct", raw);row.put("deductAmount", capped);components.add(row);rawTotal = rawTotal.add(raw);cappedTotal = cappedTotal.add(capped);
        }
        BigDecimal deduction = cappedTotal.min(policy.itemCap()).setScale(2, RoundingMode.UNNECESSARY);
        JSONArray factArray = new JSONArray();factArray.addAll(facts);
        JSONObject output = JSONObject.of("version", 3, "basis", basis, "scorePolicy", policy.json(), "facts", factArray,
                "componentTotals", components, "rawDeduct", rawTotal, "componentCappedDeduct", cappedTotal, "deductAmount", deduction,
                "fullScore", policy.itemCap(), "materialContentReviewed", "manual_final".equals(basis));
        return new QcInitialScoring.Result(deduction, output.toJSONString());
    }

    private static JSONObject baseFact(String component, String rule, String code, String reason, String op)
    { return JSONObject.of("componentId", component, "ruleId", rule, "factCode", code, "reason", reason, "op", op); }
    private static BigDecimal rateDeduct(BigDecimal cap, long numerator, long denominator, boolean zeroMeansNoCoverage)
    {
        if (denominator == 0)
        { if (zeroMeansNoCoverage) { return cap; }throw invalid("报送率分母不能为0"); }
        return cap.multiply(BigDecimal.valueOf(denominator - numerator)).divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }
    private static void validateCondition(Object value)
    {
        if (!(value instanceof JSONObject condition) || !Set.of("field", "equals").containsAll(condition.keySet()))
        { throw invalid("when仅支持field与equals"); }
        text(condition.get("field"), "条件字段", 128);Object expected = condition.get("equals");
        if (!(expected instanceof Boolean) && !(expected instanceof String)) { throw invalid("when.equals仅支持布尔或文本"); }
    }
    private static boolean conditionMatches(JSONObject condition, JSONObject values)
    {
        if (condition == null) { return true; }
        String field = condition.getString("field");Object actual = values.get(field);
        if (!(actual instanceof Boolean) && !(actual instanceof String)) { throw invalid("条件字段" + field + "缺失或类型无效"); }
        return actual.equals(condition.get("equals"));
    }
    private static void fields(Object value)
    {
        if (!(value instanceof JSONArray fields) || fields.isEmpty()) { throw invalid("须明确非空附件字段列表"); }
        Set<String> unique = new HashSet<>();
        for (Object raw : fields) { if (!unique.add(text(raw, "附件字段", 128))) { throw invalid("附件字段列表不能重复"); } }
    }
    private static long count(Object value, String label)
    {
        try
        {
            if (!(value instanceof Number)) { throw new NumberFormatException(); }
            long count = new BigDecimal(value.toString()).longValueExact();
            if (count < 0 || count > Integer.MAX_VALUE) { throw new NumberFormatException(); }
            return count;
        }
        catch (NumberFormatException | ArithmeticException e) { throw invalid(label + "须为非负整数"); }
    }
    private static LocalDate businessDate(Object value,String label)
    {
        try{if(!(value instanceof String text))throw new IllegalArgumentException();return LocalDate.parse(text);}
        catch(RuntimeException e){throw invalid(label+"须为有效ISO自然日期");}
    }
    private static boolean isSkippedByParentFalse(Policy policy, JSONObject check, JSONObject values)
    {
        if (values == null) { return false; }
        String policyId = policy.json().getString("policyId");
        String checkId = check.getString("id");
        if (policyId == null || checkId == null) { return false; }
        if (policyId.endsWith(".FLFJ") && "false_updated".equals(checkId))
        { return Boolean.FALSE.equals(values.getBoolean("reviewed")); }
        if (policyId.endsWith(".NBDB") && "missing_coverage".equals(checkId))
        { return Boolean.FALSE.equals(values.getBoolean("conducted")); }
        if (policyId.endsWith(".YJYA") && "false_evaluated".equals(checkId))
        { return Boolean.FALSE.equals(values.getBoolean("has_plan")); }
        if (policyId.endsWith(".YL") && !"false_performed".equals(checkId))
        { return Boolean.FALSE.equals(values.getBoolean("performed")); }
        return false;
    }

    private static long countPplQuarterReports(JSONObject values)
    {
        var rows = values.getJSONArray("rows");
        if (rows == null) return 0;
        // Pending submissions created with the previous five-column form have no quarter attachment references.
        return rows.stream().filter(raw -> raw instanceof JSONArray row && row.size() == 6
                && row.get(5) instanceof String ids && !ids.isBlank()).count();
    }

    private static long rowCount(Object value)
    {
        if (!(value instanceof JSONArray rows)) { throw invalid("记录行须为数组，无记录明确提供空数组"); }
        for (Object raw : rows)
        {
            if (!(raw instanceof JSONArray row) || row.isEmpty()) { throw invalid("记录行格式无效"); }
            boolean nonempty = false;
            for (Object cell : row)
            { if (!(cell instanceof String text)) { throw invalid("记录单元格须为文本"); }nonempty |= !text.isBlank(); }
            if (!nonempty) { throw invalid("空白行不能计为有效记录"); }
        }
        return rows.size();
    }
    private static long attachmentCount(Object value)
    {
        if (!(value instanceof JSONArray ids)) { throw invalid("附件须为编号数组，无附件明确提供空数组"); }
        Set<Long> unique = new HashSet<>();
        for (Object raw : ids)
        {
            try
            {
                if (!(raw instanceof Number)) { throw new NumberFormatException(); }
                long id = new BigDecimal(raw.toString()).longValueExact();
                if (id <= 0 || !unique.add(id)) { throw new NumberFormatException(); }
            }
            catch (NumberFormatException | ArithmeticException e) { throw invalid("附件编号须为不重复正整数"); }
        }
        return ids.size();
    }
    private static long attachmentCount(JSONObject values,String field)
    {return values.containsKey(field)?attachmentCount(values.get(field)):0;}
    private static BigDecimal money(Object value, String label)
    {
        BigDecimal amount = rawMoney(value, label);
        if (amount.compareTo(MAX_POINTS) > 0) { throw invalid(label + "超过允许分值范围"); }
        return amount;
    }
    private static BigDecimal rawMoney(Object value, String label)
    {
        try
        {
            if (!(value instanceof Number)) { throw new NumberFormatException(); }
            BigDecimal amount = new BigDecimal(value.toString());
            if (amount.signum() < 0 || amount.scale() > 2 || amount.precision() > 30) { throw new NumberFormatException(); }
            return amount.setScale(2, RoundingMode.UNNECESSARY);
        }
        catch (NumberFormatException | ArithmeticException e) { throw invalid(label + "须为非负数值且最多两位小数"); }
    }
    private static String identifier(Object value, String label)
    {
        String id = text(value, label, 160);
        if (!id.matches("[A-Za-z0-9_][A-Za-z0-9_.:/-]{0,159}")) { throw invalid(label + "格式无效"); }
        return id;
    }
    private static String text(Object value, String label, int max)
    { if (!(value instanceof String text) || text.isBlank() || text.length() > max) { throw invalid(label + "不能为空且长度须有效"); }return text.trim(); }
    private static JSONObject copy(JSONObject source) { return JSON.parseObject(source.toJSONString()); }
    private static String canonical(Object value) { return JSON.toJSONString(sorted(value)); }
    private static Object sorted(Object value)
    {
        if (value instanceof Map<?,?> map)
        { Map<String,Object> result = new TreeMap<>();for (var row : map.entrySet()) { result.put(String.valueOf(row.getKey()), sorted(row.getValue())); }return result; }
        if (value instanceof List<?> list) { List<Object> result = new ArrayList<>();for (Object row : list) { result.add(sorted(row)); }return result; }
        return value;
    }
    private static ServiceException invalid(String message) { return new ServiceException("分项计分无效：" + message); }
}
