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

/** V2 initial assessment contract checks; no application, database or existing material is touched. */
public class InitialScoringProbe
{
    private static final List<JSONObject> results = new ArrayList<>();
    private static final BigDecimal FULL = new BigDecimal("3.00");

    private static void check(String name, boolean pass)
    {
        results.add(JSONObject.of("check", name, "passed", pass));
        if (!pass) { throw new AssertionError(name); }
        System.out.println("PASS " + name);
    }

    private static void rejects(String name, Runnable action)
    {
        try { action.run(); }
        catch (ServiceException e) { check(name, true); return; }
        throw new AssertionError(name);
    }

    private static JSONObject rule(JSONObject... checks)
    {
        return JSONObject.of("version", 2, "missing_submission",
                JSONObject.of("points", new BigDecimal("0.50"), "reason", "本期未提交"),
                "checks", JSONArray.of((Object[]) checks));
    }

    private static JSONObject bool(String key, String per)
    { return JSONObject.of("op", "bool_false", "field", key, "per", new BigDecimal(per), "desc", key + "未满足"); }

    private static JSONObject count(String op, int expected, String per)
    { return JSONObject.of("op", op, "field", "samples", "expected", expected, "per", new BigDecimal(per), "desc", "样本不足"); }

    private static QcInitialScoring.Result run(JSONObject rule, JSONObject values)
    { return QcInitialScoring.evaluate(rule.toJSONString(), FULL, values, true); }

    private static JSONObject details(QcInitialScoring.Result result) { return JSON.parseObject(result.detailJson()); }
    private static boolean equalsAmount(QcInitialScoring.Result result, String amount)
    { return result.deductAmount().equals(new BigDecimal(amount)); }

    public static void main(String[] args) throws Exception
    {
        try
        {
            JSONObject complete = rule();
            check("I01 explicit complete submission config scores zero", equalsAmount(run(complete, new JSONObject()), "0.00"));
            JSONObject flags = rule(bool("normal", "0.50"), bool("privileged", "0.25"));
            var yes = run(flags, JSONObject.of("normal", true, "privileged", true));
            check("I02 affirmative declarations incur no deductions", equalsAmount(yes, "0.00"));
            var no = run(flags, JSONObject.of("normal", false, "privileged", false));
            check("I03 ordinary and privileged no preserve 0.50 and 0.25", equalsAmount(no, "0.75"));
            JSONArray noEntries = details(no).getJSONArray("entries");
            check("I04 detail preserves raw declaration facts and per-item money",
                    noEntries.size() == 2 && Boolean.FALSE.equals(noEntries.getJSONObject(0).get("actual"))
                    && noEntries.getJSONObject(0).getBigDecimal("per").compareTo(new BigDecimal("0.50")) == 0
                    && noEntries.getJSONObject(1).getBigDecimal("points").compareTo(new BigDecimal("0.25")) == 0);
            var missing = QcInitialScoring.evaluate(flags.toJSONString(), FULL, null, false);
            check("I05 missing submission only incurs configured whole-period shortage", equalsAmount(missing, "0.50")
                    && details(missing).getJSONArray("entries").size() == 1
                    && "missing_submission".equals(details(missing).getString("basis")));
            JSONObject manyFlags = rule(bool("a", "0.50"), bool("b", "0.50"), bool("c", "0.50"),
                    bool("d", "0.50"), bool("e", "0.50"), bool("f", "0.50"), bool("g", "0.50"));
            var capped = run(manyFlags, JSONObject.of("a", false, "b", false, "c", false, "d", false,
                    "e", false, "f", false, "g", false));
            check("I06 aggregate deduction caps at full score without hiding raw amount", equalsAmount(capped, "3.00")
                    && details(capped).getBooleanValue("capped")
                    && details(capped).getBigDecimal("rawDeduct").compareTo(new BigDecimal("3.50")) == 0);
            JSONObject quantity = rule(count("count_lt", 5, "0.80"));
            var fewer = run(quantity, JSONObject.of("samples", 3));
            check("I07 two missing samples deduct 1.60", equalsAmount(fewer, "1.60")
                    && details(fewer).getJSONArray("entries").getJSONObject(0).getIntValue("missing") == 2);
            check("I08 enough or excess samples never grant bonus", equalsAmount(run(quantity, JSONObject.of("samples", 5)), "0.00")
                    && equalsAmount(run(quantity, JSONObject.of("samples", 9)), "0.00"));
            check("I09 explicit zero samples deducts and caps correctly", equalsAmount(run(quantity, JSONObject.of("samples", 0)), "3.00"));
            JSONObject explanation = JSONObject.of("normal", false, "privileged", false,
                    "nsup", "说明不代表初判免扣", "date", "1900-01-01", "proof", "<script>not examined</script>");
            check("I10 content and unsupported explanation never invoke old review exceptions", equalsAmount(run(flags, explanation), "0.75")
                    && !details(run(flags, explanation)).getBooleanValue("materialContentReviewed"));
            String flagsBefore = flags.toJSONString(), valuesBefore = explanation.toJSONString();
            run(flags, explanation);
            check("I11 source rules and submitted values remain unchanged", flagsBefore.equals(flags.toJSONString())
                    && valuesBefore.equals(explanation.toJSONString()));
            check("I12 table record count supports shortage",
                    equalsAmount(run(rule(count("row_count_lt", 3, "0.50")),
                            JSONObject.of("samples", JSONArray.of(JSONArray.of("甲", "证明"), JSONArray.of("乙", "证明")))), "0.50"));
            check("I13 explicit empty record array is a valid zero declaration",
                    equalsAmount(run(rule(count("row_count_lt", 2, "0.50")), JSONObject.of("samples", new JSONArray())), "1.00"));
            check("I14 attachment count uses unique valid IDs without examining content",
                    equalsAmount(run(rule(count("attachment_count_lt", 5, "0.80")), JSONObject.of("samples", JSONArray.of(10L, 11L, 12L))), "1.60"));
            check("I15 zero full score is valid and preserves uncapped facts",
                    QcInitialScoring.evaluate(quantity.toJSONString(), new BigDecimal("0.00"), JSONObject.of("samples", 0), true)
                            .deductAmount().equals(new BigDecimal("0.00")));

            rejects("E01 null rules cannot silently become full score", () -> QcInitialScoring.evaluate(null, FULL, new JSONObject(), true));
            rejects("E02 blank rules rejected", () -> QcInitialScoring.evaluate("  ", FULL, new JSONObject(), true));
            rejects("E03 malformed JSON rejected", () -> QcInitialScoring.evaluate("{", FULL, new JSONObject(), true));
            rejects("E04 JSON null rejected", () -> QcInitialScoring.evaluate("null", FULL, new JSONObject(), true));
            rejects("E05 legacy or wrong rule version rejected", () -> QcInitialScoring.evaluate("{\"version\":1}", FULL, new JSONObject(), true));
            JSONObject stringVersion = rule(); stringVersion.put("version", "2");
            rejects("E06 string version cannot be coerced", () -> run(stringVersion, new JSONObject()));
            JSONObject noMissing = rule(); noMissing.remove("missing_submission");
            rejects("E07 shortage rule must be explicit", () -> run(noMissing, new JSONObject()));
            JSONObject noChecks = rule(); noChecks.remove("checks");
            rejects("E08 empty checks must be explicit", () -> run(noChecks, new JSONObject()));
            JSONObject unknown = rule(JSONObject.of("op", "future_rule", "field", "a", "per", 1, "desc", "未知规则"));
            rejects("E09 unknown operation rejected for submitted material", () -> run(unknown, new JSONObject()));
            rejects("E10 missing submission still validates unknown configured operation",
                    () -> QcInitialScoring.evaluate(unknown.toJSONString(), FULL, null, false));
            JSONObject unknownProperty = rule(); unknownProperty.put("complete_submission", true);
            rejects("E11 unsupported config switch cannot be ignored", () -> run(unknownProperty, new JSONObject()));
            rejects("E12 duplicate deduction fields rejected", () -> run(rule(bool("a", "0.50"), bool("a", "0.25")), JSONObject.of("a", false)));
            rejects("E13 absent boolean cannot bypass no deduction", () -> run(flags, JSONObject.of("normal", true)));
            rejects("E14 string false cannot bypass declaration scoring", () -> run(flags, JSONObject.of("normal", "false", "privileged", true)));
            rejects("E15 numeric false cannot bypass declaration scoring", () -> run(flags, JSONObject.of("normal", 0, "privileged", true)));
            rejects("E16 null submitted object rejected", () -> run(complete, null));
            rejects("E17 missing sample count is not zero or complete", () -> run(quantity, new JSONObject()));
            rejects("E18 negative count rejected", () -> run(quantity, JSONObject.of("samples", -1)));
            rejects("E19 decimal count rejected", () -> run(quantity, JSONObject.of("samples", new BigDecimal("1.5"))));
            rejects("E20 string count rejected by frozen input contract", () -> run(quantity, JSONObject.of("samples", "3")));
            rejects("E21 count cannot accept an array via coercion", () -> run(quantity, JSONObject.of("samples", JSONArray.of(1, 2, 3))));
            rejects("E22 count outside configured integer range rejected", () -> run(quantity, JSONObject.of("samples", Long.MAX_VALUE)));
            JSONObject negativeExpected = rule(count("count_lt", -1, "0.80"));
            rejects("E23 negative expected quantity rejected", () -> run(negativeExpected, JSONObject.of("samples", 0)));
            JSONObject negativeMoney = rule(bool("normal", "-0.25"));
            rejects("E24 negative unit points rejected", () -> run(negativeMoney, JSONObject.of("normal", false)));
            JSONObject extraPrecision = rule(bool("normal", "0.250"));
            rejects("E25 more than two monetary decimal places rejected", () -> run(extraPrecision, JSONObject.of("normal", false)));
            JSONObject stringMoney = rule(bool("normal", "0.25"));
            stringMoney.getJSONArray("checks").getJSONObject(0).put("per", "0.25");
            rejects("E26 textual money config cannot be coerced", () -> run(stringMoney, JSONObject.of("normal", false)));
            rejects("E27 null full score rejected", () -> QcInitialScoring.evaluate(complete.toJSONString(), null, new JSONObject(), true));
            rejects("E28 negative full score rejected", () -> QcInitialScoring.evaluate(complete.toJSONString(), new BigDecimal("-1"), new JSONObject(), true));
            rejects("E29 huge exponent amount rejected before scale expansion",
                    () -> QcInitialScoring.evaluate(complete.toJSONString(), new BigDecimal("1E+1000000"), new JSONObject(), true));
            JSONObject tooLarge = rule(bool("normal", "10000"));
            rejects("E30 points beyond freeze decimal capacity rejected", () -> run(tooLarge, JSONObject.of("normal", false)));
            rejects("E31 blank table row cannot inflate sample count",
                    () -> run(rule(count("row_count_lt", 1, "0.50")), JSONObject.of("samples", JSONArray.of(JSONArray.of(" ", "")))));
            rejects("E32 table object instead of row rejected",
                    () -> run(rule(count("row_count_lt", 1, "0.50")), JSONObject.of("samples", JSONArray.of(JSONObject.of("a", "x")))));
            rejects("E33 malformed table cell rejected",
                    () -> run(rule(count("row_count_lt", 1, "0.50")), JSONObject.of("samples", JSONArray.of(JSONArray.of(1, "x")))));
            rejects("E34 duplicate attachment ID cannot inflate sample count",
                    () -> run(rule(count("attachment_count_lt", 2, "0.50")), JSONObject.of("samples", JSONArray.of(10L, 10L))));
            rejects("E35 negative attachment ID rejected",
                    () -> run(rule(count("attachment_count_lt", 1, "0.50")), JSONObject.of("samples", JSONArray.of(-1L))));
            rejects("E36 non-integer attachment ID rejected",
                    () -> run(rule(count("attachment_count_lt", 1, "0.50")), JSONObject.of("samples", JSONArray.of(new BigDecimal("1.5")))));
            rejects("E37 string attachment ID rejected",
                    () -> run(rule(count("attachment_count_lt", 1, "0.50")), JSONObject.of("samples", JSONArray.of("1"))));
            check("I16 largest expected count uses exact decimal math before capping",
                    equalsAmount(run(rule(count("count_lt", Integer.MAX_VALUE, "9999.99")), JSONObject.of("samples", 0)), "3.00"));
            JSONObject missingReason = rule(); missingReason.getJSONObject("missing_submission").put("reason", " ");
            rejects("E38 missing audit reason rejected", () -> run(missingReason, new JSONObject()));
            JSONObject wrongCheck = rule(); wrongCheck.put("checks", JSONArray.of("not an object"));
            rejects("E39 malformed check rejected", () -> run(wrongCheck, new JSONObject()));
            JSONObject zeroMissing = rule(); zeroMissing.getJSONObject("missing_submission").put("points", 0);
            check("I17 explicit zero whole-period deduction is permitted",
                    equalsAmount(QcInitialScoring.evaluate(zeroMissing.toJSONString(), FULL, null, false), "0.00"));
            System.out.println("SUMMARY " + results.size() + " initial scoring checks passed; no database writes");
        }
        finally
        {
            Path output = Path.of(".local/initial-scoring-results-20261204.json");
            Files.createDirectories(output.getParent());
            Files.writeString(output, JSON.toJSONString(JSONObject.of("checks", results,
                    "passed", results.stream().filter(x -> x.getBooleanValue("passed")).count(),
                    "scope", "pure V2 rule evaluation; no database, attachment ownership or production integration")));
        }
    }
}
