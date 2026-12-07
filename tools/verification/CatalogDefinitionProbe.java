import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.service.QcRuleCatalogService;
import com.ca.report.it.util.QcInitialScoring;
import com.ca.report.it.util.QcScoreComponents;
import com.ca.report.it.util.QcRbCalendar;
import com.ruoyi.common.exception.ServiceException;

/** Resource-catalog and business arithmetic checks only. No database or task activation. */
public class CatalogDefinitionProbe
{
    private static final List<JSONObject> results = new ArrayList<>();
    private static QcRuleCatalogService catalog;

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
        throw new AssertionError(name + " did not fail closed");
    }

    private static BigDecimal full(String code) { return catalog.item(code).getBigDecimal("fullScore"); }
    private static JSONObject copy(JSONObject value) { return JSON.parseObject(value.toJSONString()); }
    private static String variant(String code) { return catalog.item(code).getJSONArray("variants").getJSONObject(0).getString("key"); }
    private static String rule(String code) { return catalog.rule(code, variant(code)); }
    private static QcInitialScoring.Result run(String code, String variant, JSONObject values, boolean submitted)
    { return QcInitialScoring.evaluate(catalog.rule(code, variant), full(code), values, submitted); }
    private static QcInitialScoring.Result run(String code, JSONObject values)
    { return run(code, variant(code), values, true); }
    private static boolean amount(QcInitialScoring.Result result, String expected)
    { return result.deductAmount().compareTo(new BigDecimal(expected)) == 0; }
    private static boolean score(String code, QcInitialScoring.Result result, String expected)
    { return full(code).subtract(result.deductAmount()).compareTo(new BigDecimal(expected)) == 0; }

    /** Plausible well-formed input; specific business examples below override real quantities explicitly. */
    private static JSONObject good(String code)
    {
        JSONObject values = new JSONObject();
        JSONArray fields = catalog.form(code).getJSONObject("formJson").getJSONArray("fields");
        long attachment = 101;
        for (Object raw : fields)
        {
            JSONObject field = (JSONObject) raw;
            if(field.getBooleanValue("serverDerived"))continue;
            String key = field.getString("key"), type = field.getString("type");
            Object value;
            switch (type)
            {
                case "boolean" -> value = true;
                case "number" -> value = 1;
                case "date" -> value = "2026-10-01";
                case "file", "photo" -> value = JSONArray.of(attachment++);
                case "select" -> {
                    JSONArray options = field.getJSONArray("options");
                    value = options == null || options.isEmpty() ? "示例" : options.get(0);
                }
                case "table" -> {
                    JSONArray row = new JSONArray();
                    JSONArray columns = field.getJSONArray("columns");
                    int width = columns == null ? 2 : columns.size();
                    for (int i = 0; i < width; i++) { row.add(i == width - 1 ? "2026-10-01" : "示例内容"); }
                    value = JSONArray.of(row);
                }
                default -> value = "真实业务示例";
            }
            values.put(key, value);
        }
        // These are counts of concrete problems, not the requested amount of business.
        for (String key : List.of("overdues", "unexplained_refusals", "open_vulnerabilities"))
        { if (values.containsKey(key)) { values.put(key, 0); } }
        return values;
    }

    /** Calculator inputs below model values derived by the server, not fields entered by a filler. */
    private static JSONObject scoringFixture(String code,String variant,boolean no)
    {
        JSONObject values=no?declaredNo(code):good(code);
        if(!"RB".equals(code))return values;
        var calendar=QcRbCalendar.quarter(2026,Integer.parseInt(variant.substring(1)));var reports=new JSONArray();var files=new JSONArray();long id=501;
        for(var period:calendar.periods()){reports.add(JSONArray.of(period.type().name(),period.periodEnd().toString(),String.valueOf(id)));files.add(id++);}
        values.put("reports",reports);values.put("report_files",files);values.put("major_expected",0);values.put("major_closed",0);
        values.put("expected_reports",calendar.expectedReports());values.put("present_reports",calendar.expectedReports());values.put("major_unclosed",0);return values;
    }

    private static JSONObject declaredNo(String code)
    {
        JSONObject values = good(code);
        for (Object raw : catalog.form(code).getJSONObject("formJson").getJSONArray("fields"))
        {
            JSONObject field = (JSONObject) raw;
            if ("boolean".equals(field.getString("type"))) { values.put(field.getString("key"), false); }
        }
        return values;
    }

    private static boolean completeComponentFacts(QcInitialScoring.Result result)
    {
        JSONObject detail = JSON.parseObject(result.detailJson());
        Set<String> policy = new HashSet<>(), facts = new HashSet<>();
        for (Object raw : detail.getJSONObject("scorePolicy").getJSONArray("components"))
        { policy.add(((JSONObject) raw).getString("id")); }
        for (Object raw : detail.getJSONArray("facts")) { facts.add(((JSONObject) raw).getString("componentId")); }
        return policy.equals(facts) && result.deductAmount().signum() >= 0
                && result.deductAmount().compareTo(detail.getBigDecimal("fullScore")) <= 0;
    }

    private static void fieldReferences(String code, JSONObject rule)
    {
        Map<String,String> fields = new HashMap<>();
        for (Object raw : catalog.form(code).getJSONObject("formJson").getJSONArray("fields"))
        { JSONObject field = (JSONObject) raw;fields.put(field.getString("key"), field.getString("type")); }
        for (Object raw : rule.getJSONArray("checks"))
        {
            JSONObject check = (JSONObject) raw;
            String op = check.getString("op"), key = check.getString("field");
            List<String> referenced = new ArrayList<>();
            if (key != null) { referenced.add(key); }
            if (check.getJSONArray("fields") != null)
            { for (Object value : check.getJSONArray("fields")) { referenced.add((String) value); } }
            if ("rate".equals(op)) { referenced.add(check.getString("num"));referenced.add(check.getString("den")); }
            JSONObject when = check.getJSONObject("when");
            if (when != null) { referenced.add(when.getString("field")); }
            for (String name : referenced)
            { if (!fields.containsKey(name)) { throw new AssertionError(code + " missing form field " + name); } }
            if ("bool_false".equals(op) && !"boolean".equals(fields.get(key)))
            { throw new AssertionError(code + " boolean check uses " + key); }
            if (Set.of("count_lt", "count_gt").contains(op) && !"number".equals(fields.get(key)))
            { throw new AssertionError(code + " quantity check uses " + key); }
            if ("natural_months_lt".equals(op) && (!"date".equals(fields.get(key))
                    || !"_qc_previous_date".equals(check.getString("previousField"))))
            { throw new AssertionError(code + " interval lacks actual/trusted dates"); }
        }
    }

    private static QcInitialScoring.Result finalDecision(String code, Map<String,BigDecimal> deductions)
    {
        JSONObject configured = JSON.parseObject(rule(code));
        JSONArray facts = new JSONArray();
        for (Object raw : configured.getJSONObject("scorePolicy").getJSONArray("components"))
        {
            String component = ((JSONObject) raw).getString("id");
            facts.add(JSONObject.of("componentId", component, "ruleId", "golden." + component,
                    "factCode", "golden." + component, "points", deductions.getOrDefault(component, BigDecimal.ZERO),
                    "reason", "独立业务算例明确的本轮最终事实"));
        }
        return QcScoreComponents.normalizeDecision(configured.toJSONString(), full(code), facts);
    }

    private static QcInitialScoring.Result aggregate(String code, QcInitialScoring.Result... scopes)
    {
        List<QcScoreComponents.Contribution> contributions = new ArrayList<>();
        for (int i = 0; i < scopes.length; i++)
        { contributions.add(new QcScoreComponents.Contribution("golden/" + code + "/" + i, scopes[i].detailJson())); }
        return QcScoreComponents.aggregate(JSON.parseObject(rule(code)).getJSONObject("scorePolicy"), contributions);
    }

    private static BigDecimal bd(String value) { return new BigDecimal(value); }
    private static JSONObject component(QcInitialScoring.Result result, String id)
    {
        for (Object raw : JSON.parseObject(result.detailJson()).getJSONArray("componentTotals"))
        { JSONObject row = (JSONObject) raw;if (id.equals(row.getString("componentId"))) { return row; } }
        throw new AssertionError("Missing component " + id);
    }

    public static void main(String[] args) throws Exception
    {
        try
        {
            catalog = new QcRuleCatalogService();
            List<JSONObject> items = catalog.items();
            Set<String> codes = new HashSet<>(), formIds = new HashSet<>();
            BigDecimal full = BigDecimal.ZERO;
            int executable = 0, variants = 0;
            for (JSONObject item : items)
            {
                String code = item.getString("code");
                if (!codes.add(code) || !formIds.add(item.getString("formId")))
                { throw new AssertionError("Duplicate code/form " + code); }
                full = full.add(item.getBigDecimal("fullScore"));
                check("CD definition " + code + " has its independent form",
                        item.getString("formId").equals(catalog.form(code).getString("formId")));
                if ("PAUSED".equals(item.getString("scoringStatus"))) { continue; }
                executable++;
                for (Object raw : item.getJSONArray("variants"))
                {
                    String key = ((JSONObject) raw).getString("key");
                    JSONObject configured = JSON.parseObject(catalog.rule(code, key));
                    fieldReferences(code, configured);
                    var missing = run(code, key, null, false);
                    var submitted = run(code, key, scoringFixture(code,key,false), true);
                    var no = run(code, key, scoringFixture(code,key,true), true);
                    check("CD variant " + code + "/" + key + " validates absence, valid material and explicit-no facts",
                            configured.getIntValue("version") == 3 && completeComponentFacts(missing)
                            && completeComponentFacts(submitted) && completeComponentFacts(no));
                    variants++;
                }
                JSONObject annual = item.getJSONObject("annual");
                if (annual != null)
                {
                    JSONObject recordRule = annual.getJSONObject("recordRule");
                    fieldReferences(code, recordRule);
                    check("CD annual " + code + " record absence never punishes future annual quantity",
                            amount(QcInitialScoring.evaluate(recordRule.toJSONString(), full(code), null, false), "0.00")
                            && completeComponentFacts(QcInitialScoring.evaluate(recordRule.toJSONString(), full(code), declaredNo(code), true)));
                }
            }
            check("CD01 exactly 37 unique items and forms, full score 100", items.size() == 37
                    && codes.size() == 37 && formIds.size() == 37 && full.compareTo(bd("100")) == 0);
            check("CD02 all37 items have executable definitions and all49 variants including read-only quarter compatibility are checked", executable == 37 && variants == 49);
            check("CD03 approved RB uses immutable new form and four quarterly SUM policies", "F_V3_2026_RB2".equals(catalog.form("RB").getString("formId"))
                && "CONFIGURED".equals(catalog.item("RB").getString("scoringStatus")) && catalog.item("RB").getJSONArray("variants").size()==4
                && JSON.parseObject(catalog.rule("RB","Q1")).getJSONObject("scorePolicy").getJSONArray("components").stream().allMatch(c->"SUM".equals(((JSONObject)c).getString("aggregation"))));
            rejects("CD03X RB abandoned DEFAULT branch cannot silently substitute for an approved quarter", () -> catalog.rule("RB", "DEFAULT"));

            JSONObject ppl = good("PPL");
            check("CD04 PPL both forms present and acceptable score three", score("PPL", run("PPL", ppl), "3.00"));
            JSONObject missingOne = copy(ppl);missingOne.put("register", new JSONArray());
            check("CD05 PPL one missing form, other acceptable score two", score("PPL", run("PPL", missingOne), "2.00"));
            check("CD06 PPL both forms with content issues score two, not per-file penalties",
                    score("PPL", finalDecision("PPL", Map.of("content", bd("1"))), "2.00"));
            check("CD07 PPL one missing form and other content issue score one",
                    score("PPL", finalDecision("PPL", Map.of("table7", bd("1"), "content", bd("1"))), "1.00"));
            JSONObject noTables = copy(ppl);noTables.put("register", new JSONArray());noTables.put("sheet", new JSONArray());
            check("CD08 PPL both absent score zero in submitted and unsubmitted paths",
                    score("PPL", run("PPL", noTables), "0.00") && score("PPL", run("PPL", variant("PPL"), null, false), "0.00"));

            JSONObject smcn = good("SMCN");smcn.put("should", 0);smcn.put("signed", 0);
            check("CD09 SMCN zero expected and zero signed deduct two without an exception review route", amount(run("SMCN", smcn), "2.00"));
            smcn.put("should", 10);smcn.put("signed", 7);
            check("CD10 SMCN seven of ten deduct exactly 0.60", amount(run("SMCN", smcn), "0.60"));
            smcn.put("signed", 11);
            rejects("CD11 SMCN signed exceeds expected fails closed", () -> run("SMCN", smcn));
            JSONObject mmsq = good("MMSQ");mmsq.put("chk_len", false);mmsq.put("nsup", "系统暂不支持，已立项商议");
            check("CD12 MMSQ unsupported explanation does not waive an explicit ordinary false", amount(run("MMSQ", mmsq), "0.50"));
            mmsq.put("chk_len", true);mmsq.put("chk_p_hist", false);
            check("CD13 MMSQ privileged false retains its quarter-point rule", amount(run("MMSQ", mmsq), "0.25"));
            check("CD14 YL not conducted keeps three-point deduction and skips all subsidiary false answers",
                    amount(run("YL", declaredNo("YL")), "3.00")
                    && amount(run("YL", variant("YL"), null, false), "3.00"));
            check("CD15 NBDB not conducted skips nine missing coverage answers", amount(run("NBDB", declaredNo("NBDB")), "2.00"));
            check("CD16 FLFJ not reviewed does not add a second adjustment penalty", amount(run("FLFJ", declaredNo("FLFJ")), "2.00"));
            check("CD17 YJYA absent plan does not add an assessment penalty", amount(run("YJYA", declaredNo("YJYA")), "2.00"));

            check("CD18 DWTG missing quarter is 0.50 and annual audit independently one",
                    amount(run("DWTG", "QUARTER", null, false), "0.50")
                    && amount(run("DWTG", "ANNUAL_AUDIT", null, false), "1.00"));
            JSONObject zero = good("DWTG");zero.put("dwtg_out", 0);zero.put("dwtg_auth", 0);zero.put("dwtg_ledger", new JSONArray());
            check("CD19 DWTG valid quarterly zero declaration has no invented missing-ledger penalty", amount(run("DWTG", "QUARTER", zero, true), "0.00"));
            JSONObject bgbd = good("BGBD");bgbd.put("bgbd_chg", 11);bgbd.put("bgbd_chk", 1);
            check("CD20 BGBD below ten percent with a record adds no unapproved automatic fine", amount(run("BGBD", bgbd), "0.00"));
            bgbd.put("bgbd_rec", new JSONArray());
            check("CD21 BGBD actually missing record deducts 0.25", amount(run("BGBD", bgbd), "0.25"));
            JSONObject request = good("QXQD");request.put("qxqd_cnt", 0);request.put("qxqd_ok", 0);request.put("qxqd_ledger", new JSONArray());
            check("CD22 QXQD active zero declaration is not a fake ledger failure", amount(run("QXQD", "QUARTER", request, true), "0.00"));
            request.put("qxqd_cnt", 3);request.put("qxqd_ok", 0);request.put("qxqd_ledger", JSONArray.of(901L));
            check("CD23 QXQD current unfinished requests do not become overdue from cnt minus ok", amount(run("QXQD", "QUARTER", request, true), "0.00"));
            request.put("overdues", 2);
            check("CD24 QXQD two explicitly overdue cases use the original half-point each", amount(run("QXQD", "QUARTER", request, true), "1.00"));
            request.put("unexplained_refusals", 3);
            check("CD25 QXQD declared case issues stop at the annual case budget", amount(run("QXQD", "QUARTER", request, true), "1.00"));
            JSONObject room = good("JFHP");room.put("jf_full", new JSONArray());
            check("CD26 absent room photo cannot fabricate fire failure or untidiness", amount(run("JFHP", room), "0.00"));
            JSONObject patrol = good("CJXJ");patrol.put("cj_register", new JSONArray());patrol.put("cj_patrol", new JSONArray());
            check("CD27 two missing patrol evidence fields represent one quarter, not two penalties", amount(run("CJXJ", patrol), "0.50"));

            var cxbg = aggregate("CXBG", finalDecision("CXBG", Map.of("annual_list", bd("1"), "sample_links", bd("2.5"))),
                    finalDecision("CXBG", Map.of("sample_links", bd("2"), "direct_production", bd("1"))));
            check("CD28 CXBG sample issues stop at three without consuming list or direct budgets",
                    amount(cxbg, "5.00") && component(cxbg, "sample_links").getBigDecimal("deductAmount").compareTo(bd("3")) == 0);
            var pzbg = aggregate("PZBG", finalDecision("PZBG", Map.of("ledger", bd("1"), "sample_links", bd("1.6"))),
                    finalDecision("PZBG", Map.of("sample_links", bd("1.6"))));
            check("CD29 PZBG sample defects stop at two plus separate ledger one", amount(pzbg, "3.00")
                    && component(pzbg, "sample_links").getBigDecimal("deductAmount").compareTo(bd("2")) == 0);
            var zcmx = aggregate("ZCMX", finalDecision("ZCMX", Map.of("asset_types", bd("2"), "accuracy", bd("1"), "reconciliation", bd("3"))));
            check("CD30 ZCMX four types, accuracy and reconciliation preserve 1.50/0.50/1 budgets", amount(zcmx, "3.00")
                    && component(zcmx, "asset_types").getBigDecimal("deductAmount").compareTo(bd("1.5")) == 0
                    && component(zcmx, "accuracy").getBigDecimal("deductAmount").compareTo(bd(".5")) == 0);
            List<QcInitialScoring.Result> monthly = new ArrayList<>();
            for (int month = 1; month <= 10; month++) { monthly.add(run("SJXG", "MONTHLY", null, false)); }
            monthly.add(finalDecision("SJXG", Map.of("annual_samples", bd("2.5"))));
            var modification = aggregate("SJXG", monthly.toArray(QcInitialScoring.Result[]::new));
            check("CD31 SJXG ten missing months stop at one while annual samples retain two", amount(modification, "3.00")
                    && component(modification, "monthly_reviews").getBigDecimal("deductAmount").compareTo(bd("1")) == 0);
            var quarter = run("DWTG", "QUARTER", null, false);
            var outsourcing = aggregate("DWTG", quarter, quarter, quarter, quarter, run("DWTG", "ANNUAL_AUDIT", null, false));
            check("CD32 DWTG four missing quarters plus missing audit total three", amount(outsourcing, "3.00"));
            check("CD33 default unknown whole-missing penalties do not fabricate quality",
                    amount(run("PZBG", variant("PZBG"), null, false), "1.00")
                    && amount(run("SLCS", variant("SLCS"), null, false), "1.50")
                    && amount(run("JFHP", variant("JFHP"), null, false), "0.70"));
            var derived=new HashSet<String>();for(Object raw:catalog.form("RB").getJSONObject("formJson").getJSONArray("fields")){var field=(JSONObject)raw;if(field.getBooleanValue("serverDerived"))derived.add(field.getString("key"));}
            check("CD34 RB counts are explicitly server-derived while input fixtures contain only actual report and issue records",
                derived.equals(Set.of("expected_reports","present_reports","major_unclosed")) && !good("RB").containsKey("expected_reports") && !good("RB").containsKey("present_reports") && !good("RB").containsKey("major_unclosed"));
            var rbQ4=QcRbCalendar.quarter(2026,4);
            check("CD35 RB final quarter contains six finished weeks and one complete month before November10", rbQ4.weeklyReports()==6 && rbQ4.monthlyReports()==1 && rbQ4.expectedReports()==7 && rbQ4.periods().stream().noneMatch(p->p.periodEnd().isAfter(java.time.LocalDate.of(2026,11,10))));
            var rbPartial=scoringFixture("RB","Q1",false);rbPartial.put("present_reports",12);var rbHalf=run("RB","Q1",rbPartial,true);
            check("CD36 RB quarter25percent shortfall deducts0.50 and annual aggregation preserves that deduction without averaging",
                amount(rbHalf,"0.50") && amount(aggregate("RB",rbHalf,run("RB","Q2",scoringFixture("RB","Q2",false),true),run("RB","Q3",scoringFixture("RB","Q3",false),true),run("RB","Q4",scoringFixture("RB","Q4",false),true)),"0.50"));
            check("CD37 RB missing quarter deducts only reporting2 and does not invent a major closure defect", amount(run("RB","Q1",null,false),"2.00") && component(run("RB","Q1",null,false),"major_issue_closure").getBigDecimal("deductAmount").signum()==0);
            check("CD38 SJXH active monthly event policy replaces fixed quarterly checks without generating absence penalties", "EVENT_DYNAMIC".equals(catalog.item("SJXH").getString("mode")) && "F_V3_2026_SJXH2".equals(catalog.form("SJXH").getString("formId")) && amount(run("SJXH","MONTHLY_LINK",null,false),"0.00"));
            System.out.println("SUMMARY " + results.size() + " catalog definition and business arithmetic checks passed; no database writes");
        }
        finally
        {
            Path output = Path.of(".local/catalog-definition-results-20261207.json");
            Files.createDirectories(output.getParent());
            Files.writeString(output, JSON.toJSONString(JSONObject.of("checks", results,
                    "passed", results.stream().filter(x -> x.getBooleanValue("passed")).count(),
                    "scope", "catalog resource syntax, form-field cross references and independently specified scoring examples; no database, channel adapter execution or task activation")));
        }
    }
}
