import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.util.QcInitialScoring;
import com.ruoyi.common.exception.ServiceException;

/** Pure coverage-rate policy checks. No Spring application, database or existing material is touched. */
public class WorkflowRateProbe
{
    private static final BigDecimal FULL = new BigDecimal("2.00");
    private static final List<JSONObject> results = new ArrayList<>();

    private static void check(String name, boolean passed)
    {
        results.add(JSONObject.of("check", name, "passed", passed));
        if (!passed) { throw new AssertionError(name); }
        System.out.println("PASS " + name);
    }

    private static void rejects(String name, Runnable action)
    {
        try { action.run(); }
        catch (ServiceException expected) { check(name, true); return; }
        throw new AssertionError(name);
    }

    private static JSONObject rate(String numerator, String denominator, Object fullPoints)
    { return JSONObject.of("op", "rate", "num", numerator, "den", denominator, "points", fullPoints, "desc", "签署覆盖不足"); }

    private static JSONObject rate()
    { return rate("signed", "should", FULL); }

    private static JSONObject rule(JSONObject... checks)
    {
        return JSONObject.of("version", 2, "missing_submission", JSONObject.of("points", FULL, "reason", "本期未提交"),
                "checks", JSONArray.of((Object[]) checks));
    }

    private static JSONObject values(Object numerator, Object denominator)
    { return JSONObject.of("signed", numerator, "should", denominator); }

    private static QcInitialScoring.Result run(JSONObject configured, JSONObject values)
    { return QcInitialScoring.evaluate(configured.toJSONString(), FULL, values, true); }

    private static boolean amount(QcInitialScoring.Result result, String expected)
    { return result.deductAmount().equals(new BigDecimal(expected)); }

    private static JSONObject details(QcInitialScoring.Result result)
    { return JSON.parseObject(result.detailJson()); }

    private static JSONObject entry(QcInitialScoring.Result result)
    { return details(result).getJSONArray("entries").getJSONObject(0); }

    public static void main(String[] args) throws Exception
    {
        try
        {
            JSONObject configured = rule(rate());
            var zero = run(configured, values(0, 0));
            check("WR01 zero expected and zero signed explicitly deduct the full two points", amount(zero, "2.00"));
            check("WR02 zero-denominator audit facts remain explicit and do not claim material review",
                    entry(zero).getBooleanValue("zeroDenominator") && entry(zero).getIntValue("actualNumerator") == 0
                    && entry(zero).getIntValue("actualDenominator") == 0
                    && !details(zero).getBooleanValue("materialContentReviewed"));
            check("WR03 all expected staff signed deduct zero", amount(run(configured, values(10, 10)), "0.00"));
            check("WR04 seven of ten deduct exactly sixty hundredths", amount(run(configured, values(7, 10)), "0.60"));
            check("WR05 positive expected count without signatures deducts full amount", amount(run(configured, values(0, 10)), "2.00"));
            check("WR06 one of three rounds final missing proportion only once", amount(run(configured, values(1, 3)), "1.33"));
            check("WR07 two of three rounds final missing proportion only once", amount(run(configured, values(2, 3)), "0.67"));
            check("WR08 exact half-cent deduction rounds HALF_UP", amount(run(configured, values(399, 400)), "0.01"));
            check("WR09 below half-cent rounds down without a prior ratio rounding", amount(run(configured, values(400, 401)), "0.00"));
            check("WR10 largest supported integer counts do not overflow or use floating point",
                    amount(run(configured, values(0, Integer.MAX_VALUE)), "2.00")
                    && amount(run(configured, values(Integer.MAX_VALUE - 1, Integer.MAX_VALUE)), "0.00"));
            check("WR11 integral numeric decimals remain valid counts",
                    amount(run(configured, values(new BigDecimal("7.0"), new BigDecimal("10.00"))), "0.60"));
            var missing = QcInitialScoring.evaluate(configured.toJSONString(), FULL, null, false);
            check("WR12 missing submission takes only its explicit shortage rule",
                    amount(missing, "2.00") && details(missing).getJSONArray("entries").size() == 1
                    && "missing_submission".equals(entry(missing).getString("op")));
            var smaller = QcInitialScoring.evaluate(configured.toJSONString(), new BigDecimal("1.00"), values(0, 0), true);
            check("WR13 item score caps rate without erasing raw deduction",
                    amount(smaller, "1.00") && details(smaller).getBooleanValue("capped")
                    && details(smaller).getBigDecimal("rawDeduct").compareTo(FULL) == 0);
            check("WR14 zero-valued rate budget is explicit and valid",
                    amount(run(rule(rate("signed", "should", BigDecimal.ZERO)), values(0, 0)), "0.00"));
            JSONObject different = rule(rate(), rate("passed", "expected", new BigDecimal("1.00")));
            var combined = run(different, JSONObject.of("signed", 1, "should", 2, "passed", 0, "expected", 2));
            check("WR15 independent numerator denominator pairs combine with item cap", amount(combined, "2.00"));
            JSONObject bool = JSONObject.of("op", "bool_false", "field", "policy", "per", new BigDecimal("0.25"), "desc", "策略未满足");
            check("WR16 existing boolean operation combines without coercing false",
                    amount(run(rule(rate(), bool), JSONObject.of("signed", 7, "should", 10, "policy", false)), "0.85"));
            JSONObject rateFacts = values(7, 10); String beforeRule = configured.toJSONString(), beforeValues = rateFacts.toJSONString();
            run(configured, rateFacts);
            check("WR17 evaluation preserves source values and configuration", beforeRule.equals(configured.toJSONString())
                    && beforeValues.equals(rateFacts.toJSONString()));
            JSONObject exact = entry(run(configured, values(7, 10)));
            check("WR18 audit uses named fields and original integer counts",
                    "signed".equals(exact.getString("num")) && "should".equals(exact.getString("den"))
                    && exact.getIntValue("actualNumerator") == 7 && exact.getIntValue("actualDenominator") == 10
                    && exact.getBigDecimal("fullPoints").compareTo(FULL) == 0);

            rejects("WR19 signed greater than expected is rejected", () -> run(configured, values(11, 10)));
            rejects("WR20 nonzero signed with zero expected is rejected", () -> run(configured, values(1, 0)));
            rejects("WR21 negative signed is rejected", () -> run(configured, values(-1, 10)));
            rejects("WR22 negative expected is rejected", () -> run(configured, values(0, -1)));
            rejects("WR23 fractional signed is rejected", () -> run(configured, values(new BigDecimal("0.5"), 10)));
            rejects("WR24 fractional expected is rejected", () -> run(configured, values(0, new BigDecimal("1.5"))));
            rejects("WR25 string signed count is not coerced", () -> run(configured, values("7", 10)));
            rejects("WR26 string expected count is not coerced", () -> run(configured, values(7, "10")));
            rejects("WR27 missing signed is not inferred as zero", () -> run(configured, JSONObject.of("should", 0)));
            rejects("WR28 missing expected is not inferred as zero", () -> run(configured, JSONObject.of("signed", 0)));
            rejects("WR29 signed count outside supported integer range is rejected", () -> run(configured, values(Long.MAX_VALUE, Long.MAX_VALUE)));
            rejects("WR30 array cannot be coerced to a numerator", () -> run(configured, values(JSONArray.of(0), 1)));

            rejects("WR31 repeated rate cannot double deduct the same inputs", () -> run(rule(rate(), rate()), values(0, 1)));
            rejects("WR32 numerator denominator aliases are rejected", () -> run(rule(rate("same", "same", FULL)), JSONObject.of("same", 1)));
            rejects("WR33 shared numerator across rate checks is rejected", () -> run(rule(rate(), rate("signed", "other", FULL)),
                    JSONObject.of("signed", 0, "should", 1, "other", 1)));
            rejects("WR34 shared denominator across rate checks is rejected", () -> run(rule(rate(), rate("other", "should", FULL)),
                    JSONObject.of("signed", 0, "should", 1, "other", 0)));
            JSONObject sameField = JSONObject.of("op", "count_lt", "field", "signed", "expected", 1, "per", 1, "desc", "重复签署人数");
            rejects("WR35 rate and quantity may not reuse a deduction input", () -> run(rule(rate(), sameField), values(0, 1)));
            rejects("WR36 quantity before rate still rejects reused input", () -> run(rule(sameField, rate()), values(0, 1)));
            rejects("WR37 absent rate budget cannot silently use full item points", () -> {
                JSONObject noBudget = rate(); noBudget.remove("points"); run(rule(noBudget), values(0, 1));
            });
            rejects("WR38 textual rate budget is rejected", () -> run(rule(rate("signed", "should", "2")), values(0, 1)));
            rejects("WR39 negative rate budget is rejected", () -> run(rule(rate("signed", "should", -1)), values(0, 1)));
            rejects("WR40 unsupported money precision is rejected", () -> run(rule(rate("signed", "should", new BigDecimal("0.001"))), values(0, 1)));
            rejects("WR41 unsupported rate behavior switch is rejected", () -> {
                JSONObject wrong = rate(); wrong.put("zeroAsFull", true); run(rule(wrong), values(0, 0));
            });
            rejects("WR42 legacy per property cannot replace explicit rate points", () -> {
                JSONObject wrong = rate(); wrong.remove("points"); wrong.put("per", 2); run(rule(wrong), values(0, 1));
            });
            rejects("WR43 blank numerator field is rejected", () -> run(rule(rate(" ", "should", FULL)), values(0, 1)));
            rejects("WR44 blank denominator field is rejected", () -> run(rule(rate("signed", " ", FULL)), values(0, 1)));
            rejects("WR45 empty description is rejected", () -> {
                JSONObject wrong = rate(); wrong.put("desc", " "); run(rule(wrong), values(0, 1));
            });
            rejects("WR46 missing submission still rejects an invalid rate configuration", () -> {
                JSONObject wrong = rate(); wrong.put("unexpected", 1);
                QcInitialScoring.evaluate(rule(wrong).toJSONString(), FULL, null, false);
            });
            check("WR47 zero item score still preserves rate audit basis",
                    amount(QcInitialScoring.evaluate(configured.toJSONString(), BigDecimal.ZERO, values(0, 0), true), "0.00"));
            System.out.println("SUMMARY " + results.size() + " V2 rate checks passed; no database writes");
        }
        finally
        {
            Path output = Path.of(".local/workflow-rate-results-20261204.json");
            Files.createDirectories(output.getParent());
            Files.writeString(output, JSON.toJSONString(JSONObject.of("checks", results,
                    "passed", results.stream().filter(x -> x.getBooleanValue("passed")).count(),
                    "scope", "pure V2 rate rule evaluation; no database, application or production task activation")));
        }
    }
}
