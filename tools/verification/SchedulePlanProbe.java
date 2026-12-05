import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.util.QcSchedulePlan;

/** Approved business dates and grouping boundary tests; no database, scheduler or system-clock writes. */
public class SchedulePlanProbe
{
    private static final List<JSONObject> results = new ArrayList<>();
    private static QcSchedulePlan plan;

    private static void check(String name, boolean passed)
    {
        results.add(JSONObject.of("check", name, "passed", passed));
        if (!passed) { throw new AssertionError(name); }
        System.out.println("PASS " + name);
    }

    private static LocalDate date(String value) { return LocalDate.parse(value); }
    private static QcSchedulePlan.Batch batch(String code, String variant, String period)
    { return plan.batch("2026:" + code + ":" + variant + ":" + period); }
    private static boolean due(QcSchedulePlan.Batch value, String normal, String last)
    { return value.normalDue().equals(date(normal)) && value.finalDueInclusive().equals(date(last)); }
    private static JSONObject raw() throws Exception
    { return JSON.parseObject(Files.readString(Path.of("report-it/src/main/resources/qc/catalog/2026/schedule.json"))); }
    private static JSONObject find(JSONObject root, String key)
    {
        for (Object value : root.getJSONArray("batches"))
        {
            JSONObject row = (JSONObject) value;
            if (key.equals(row.getString("key"))) { return row; }
        }
        throw new AssertionError(key);
    }
    private static void rejects(String name, JSONObject proposed)
    {
        try { new QcSchedulePlan(proposed.toJSONString()); }
        catch (IllegalArgumentException expected) { check(name, true); return; }
        throw new AssertionError(name + " did not reject invalid calendar");
    }

    public static void main(String[] args) throws Exception
    {
        plan = new QcSchedulePlan();
        try
        {
            check("SP01 explicit plan covers 33 ordinary items and 96 unique task batches",
                plan.assessmentYear() == 2026 && plan.batches().size() == 96
                && plan.batches().stream().map(QcSchedulePlan.Batch::code).distinct().count() == 33
                && plan.batches().stream().map(QcSchedulePlan.Batch::key).distinct().count() == 96);
            check("SP02 four paused or adapter items stay blockers without pretend form tasks",
                plan.blockers().stream().map(QcSchedulePlan.Blocker::code).collect(java.util.stream.Collectors.toSet())
                    .equals(Set.of("RB", "BF", "SJXH", "ZGZL"))
                && plan.hasAnnualSealBlockers() && plan.batches("RB").isEmpty() && plan.batches("BF").isEmpty()
                && plan.batches("SJXH").isEmpty() && plan.batches("ZGZL").isEmpty());
            int[] openingMonths = {3, 6, 9, 10};
            for (int quarter = 1; quarter <= 4; quarter++)
            {
                var value = batch("RQJS", "DEFAULT", "Q" + quarter);
                check("SP03." + quarter + " current-year quarter opens in its approved month, without previous-year Q4 mapping",
                    value.openDate().equals(LocalDate.of(2026, openingMonths[quarter - 1], 1))
                    && value.materialPeriodStart().equals(LocalDate.of(2026, (quarter - 1) * 3 + 1, 1)));
            }
            check("SP04 P1 package overrides the individual asset fifteenth-day source",
                due(batch("ZCMX", "DEFAULT", "Q1"), "2026-03-10", "2026-03-25")
                && batch("ZCMX", "DEFAULT", "Q1").packageKey().equals(batch("RQJS", "DEFAULT", "Q1").packageKey()));
            check("SP05 P4 first three quarters retain tenth-day deadline",
                due(batch("PLDC", "DEFAULT", "Q1"), "2026-03-10", "2026-03-25")
                && due(batch("DWTG", "QUARTER", "Q2"), "2026-06-10", "2026-06-25")
                && due(batch("QXQD", "QUARTER", "Q3"), "2026-09-10", "2026-09-25"));
            var p4 = plan.batches().stream().filter(row -> "2026-P4-Q4".equals(row.packageKey())).toList();
            check("SP06 P4 final batch groups three ledgers, annual audit and publicity by October twentieth",
                p4.size() == 5 && p4.stream().allMatch(row -> due(row, "2026-10-20", "2026-11-04"))
                && p4.stream().anyMatch(row -> "ANNUAL_AUDIT".equals(row.variant()))
                && p4.stream().anyMatch(row -> "ANNUAL_PUBLICITY".equals(row.variant())));
            check("SP07 P4 variants remain separate task keys even for the same item and quarter",
                !batch("DWTG", "QUARTER", "Q4").key().equals(batch("DWTG", "ANNUAL_AUDIT", "Q4").key())
                && !batch("QXQD", "QUARTER", "Q4").key().equals(batch("QXQD", "ANNUAL_PUBLICITY", "Q4").key()));
            check("SP08 realtime destruction is linked into P4 without manufactured quarterly submissions",
                plan.packages().stream().filter(row -> row.code().equals("P4")).findFirst().orElseThrow().linkedCodes().equals(List.of("SJXH"))
                && plan.batches("SJXH").isEmpty());
            check("SP09 P3 retains four independent photo packages",
                plan.batches("JFHP").size() == 4 && plan.batches("CJXJ").size() == 4 && plan.batches("FWQY").size() == 4);
            var p5 = plan.batches().stream().filter(row -> "P5".equals(row.packageCode())).toList();
            check("SP10 P5 preserves October thirty-first normal date and clamps grace at November tenth",
                p5.size() == 5 && p5.stream().allMatch(row -> due(row, "2026-10-31", "2026-11-10") && row.graceDays() == 10)
                && plan.batches("FJBS").size() == 1);
            check("SP11 MM has four ordinary and five privileged independent batches",
                plan.batches("MM").stream().filter(row -> row.variant().equals("ORDINARY")).count() == 4
                && plan.batches("MM").stream().filter(row -> row.variant().equals("PRIVILEGED")).count() == 5
                && plan.batches("MM").stream().allMatch(row -> row.packageKey() == null && row.collectionKey() == null));
            check("SP12 all MM privileged batches now use next-month fifth, including February to March",
                due(batch("MM", "PRIVILEGED", "M02"), "2026-03-05", "2026-03-20")
                && due(batch("MM", "PRIVILEGED", "M04"), "2026-05-05", "2026-05-20"));
            check("SP13 both MM October batches keep November fifth plus five days",
                due(batch("MM", "ORDINARY", "M10"), "2026-11-05", "2026-11-10")
                && due(batch("MM", "PRIVILEGED", "M10"), "2026-11-05", "2026-11-10")
                && batch("MM", "ORDINARY", "M10").graceDays() == 5);
            for (String code : List.of("PX", "ZHLC", "LZDG"))
            {
                var annual = batch(code, "FINAL", "FINAL");
                var stage = batch(code, "PHASE", "STAGE");
                check("SP14." + code + " annual continuous collection opens last November and closes only on November fourth",
                    annual.openDate().equals(date("2025-11-05")) && annual.materialPeriodStart().equals(date("2025-11-05"))
                    && due(annual, "2026-10-20", "2026-11-04") && stage.collectionKey().equals(annual.collectionKey())
                    && "STAGE".equals(stage.phase()) && "FINAL".equals(annual.phase()));
            }
            check("SP15 training stage closes May thirty-first and account stage June thirtieth",
                due(batch("PX", "PHASE", "STAGE"), "2026-05-16", "2026-05-31")
                && due(batch("ZHLC", "PHASE", "STAGE"), "2026-06-15", "2026-06-30")
                && due(batch("LZDG", "PHASE", "STAGE"), "2026-06-15", "2026-06-30"));
            check("SP16 P2 is an annual account combination, never the retired four-quarter package",
                plan.packages().stream().anyMatch(row -> row.code().equals("P2") && row.type().equals("ANNUAL_COLLECTION"))
                && plan.batches("ZHLC").size() == 2 && plan.batches("LZDG").size() == 2
                && batch("ZHLC", "FINAL", "FINAL").packageKey().equals(batch("LZDG", "FINAL", "FINAL").packageKey()));
            check("SP17 annual reminders in February April June August October do not generate five scored tasks",
                batch("ZHLC", "FINAL", "FINAL").remindDates().equals(List.of(date("2026-02-01"), date("2026-04-01"),
                    date("2026-06-01"), date("2026-08-01"), date("2026-10-01"))) && plan.batches("ZHLC").size() == 2);
            check("SP18 PPL uses one full-cycle annual window, October twentieth plus fifteen days",
                plan.batches("PPL").size() == 1 && batch("PPL", "DEFAULT", "YEAR").openDate().equals(date("2026-10-01"))
                && due(batch("PPL", "DEFAULT", "YEAR"), "2026-10-20", "2026-11-04")
                && batch("PPL", "DEFAULT", "YEAR").materialPeriodStart().equals(date("2025-11-05")));
            check("SP19 SJXG ten business months remain distinct from submission months",
                plan.batches("SJXG").stream().filter(row -> row.variant().equals("MONTHLY")).count() == 10
                && batch("SJXG", "MONTHLY", "M01").openDate().equals(date("2026-02-01"))
                && batch("SJXG", "MONTHLY", "M01").materialPeriodStart().equals(date("2026-01-01"))
                && due(batch("SJXG", "MONTHLY", "M10"), "2026-11-01", "2026-11-04"));
            check("SP20 SJXG three annual samples stay independent at November tenth without grace",
                due(batch("SJXG", "ANNUAL_SAMPLES", "YEAR"), "2026-11-10", "2026-11-10")
                && !batch("SJXG", "ANNUAL_SAMPLES", "YEAR").lateEnabled());
            check("SP21 late November budget and change normal dates remain November tenth with zero grace",
                due(batch("YSXM", "DEFAULT", "ROUND2"), "2026-11-10", "2026-11-10")
                && due(batch("CXBG", "DEFAULT", "YEAR"), "2026-11-10", "2026-11-10")
                && due(batch("YSXM", "DEFAULT", "ROUND1"), "2026-02-20", "2026-03-07"));
            check("SP22 all material windows end by November tenth and use exclusive next-midnight boundaries",
                plan.batches().stream().allMatch(row -> !row.finalDueInclusive().isAfter(date("2026-11-10"))
                    && row.finalEndAt().equals(row.finalDueInclusive().plusDays(1).atStartOfDay())));
            var quarter4 = batch("RQJS", "DEFAULT", "Q4");
            check("SP23 Q4 retains December thirty-first period label while evidence stops at actual material cutoff",
                quarter4.materialPeriodEnd().equals(date("2026-12-31")) && quarter4.reportThrough().equals(date("2026-10-25"))
                && batch("PLDC", "DEFAULT", "Q4").reportThrough().equals(date("2026-11-04")));
            check("SP24 March first QA profile opens Q1 without changing OS time",
                plan.profile("Q1_OPEN").referenceDate().equals(date("2026-03-01"))
                && plan.profile("Q1_OPEN").openingKeys().contains(quarter4.key().replace("Q4", "Q1")));
            check("SP25 final material day remains grace for P5 and next day classifies all 96 batches frozen",
                plan.profileAt(date("2026-11-10")).graceKeys().contains(batch("FLFJ", "DEFAULT", "YEAR").key())
                && plan.profile("ALL_MATERIAL_FROZEN").frozenKeys().size() == 96);
            check("SP26 profile buckets have no normal-open and grace overlap",
                java.util.Collections.disjoint(plan.profileAt(date("2026-03-11")).openKeys(),
                    plan.profileAt(date("2026-03-11")).graceKeys()));
            boolean immutable = false;
            try { plan.batches().clear(); } catch (UnsupportedOperationException expected) { immutable = true; }
            check("SP27 loaded batch lists are immutable", immutable);

            var bad = raw(); bad.getJSONArray("batches").add(bad.getJSONArray("batches").get(0));
            rejects("SP28 duplicate batch cannot be silently installed", bad);
            bad = raw(); find(bad, quarter4.key()).put("normalDue", "2026-11-11");
            rejects("SP29 task normal deadline cannot pass the global cutoff", bad);
            bad = raw(); find(bad, "2026:ZCMX:DEFAULT:Q1").put("normalDue", "2026-03-15");
            rejects("SP30 individual asset deadline cannot split its package", bad);
            bad = raw(); find(bad, "2026:PX:FINAL:FINAL").put("openDate", "2026-10-01");
            rejects("SP31 October reminder cannot replace the continuous annual opening", bad);
            bad = raw(); find(bad, "2026:PX:PHASE:STAGE").put("collectionKey", "2026:PX:ORPHAN");
            rejects("SP32 annual stage cannot lose its unique collection linkage", bad);
            bad = raw(); find(bad, quarter4.key()).put("reportThrough", "2026-12-31");
            rejects("SP33 future-quarter evidence cannot be demanded after material freeze", bad);
            bad = raw(); bad.getJSONArray("blockers").remove(0);
            rejects("SP34 paused RB cannot disappear to permit false complete annual activation", bad);
            bad = raw(); find(bad, "2026:MM:ORDINARY:M10").put("graceDays", 0);
            rejects("SP35 positive grace switch cannot retain zero days", bad);
            JSONObject catalog = JSON.parseObject(Files.readString(Path.of("report-it/src/main/resources/qc/catalog/2026/items.json")));
            java.util.Map<String, JSONObject> definitions = new java.util.HashMap<>();
            for (Object rawItem : catalog.getJSONArray("items"))
            {
                JSONObject item = (JSONObject) rawItem; definitions.put(item.getString("code"), item);
            }
            check("SP36 every executable scheduled batch references an actual formal catalog variant", plan.batches().stream().allMatch(row ->
                definitions.get(row.code()).getJSONArray("variants").stream().anyMatch(rawVariant ->
                    row.variant().equals(((JSONObject) rawVariant).getString("key")))));
            for (String code : List.of("PLDC", "DWTG", "QXQD"))
            {
                JSONObject schedule = definitions.get(code).getJSONObject("schedule");
                check("SP37." + code + " catalog P4 metadata agrees with all four real deadlines",
                    schedule.getJSONArray("quarterNormalDueDays").toJavaList(Integer.class).equals(List.of(10, 10, 10, 20))
                    && "2026-10-20".equals(schedule.getString("lastNormalDue"))
                    && "2026-11-04".equals(schedule.getString("lastFinalDueInclusive"))
                    && !schedule.containsKey("normalDueDay"));
            }
            JSONObject mmSchedule = definitions.get("MM").getJSONObject("schedule");
            check("SP38 catalog MM ordinary and privileged next-month fifth match approved explicit batches",
                mmSchedule.getIntValue("ordinaryNextMonthDueDay") == 5 && mmSchedule.getIntValue("privilegedNextMonthDueDay") == 5
                && "2026-11-05".equals(mmSchedule.getString("lastNormalDue")) && mmSchedule.getIntValue("lastGraceDays") == 5);
            JSONObject pplSchedule = definitions.get("PPL").getJSONObject("schedule");
            check("SP39 catalog PPL annual metadata agrees with its real executable window",
                "2026-10-01".equals(pplSchedule.getString("opening")) && "2026-10-20".equals(pplSchedule.getString("normalDue"))
                && pplSchedule.getIntValue("graceDays") == 15 && "2026-11-04".equals(pplSchedule.getString("finalDueInclusive")));
            check("SP40 all ninety-six task period keys fit the real thirty-two-character column and remain unique",
                plan.batches().stream().allMatch(row -> QcSchedulePlan.taskPeriod(row).length() <= 32)
                && plan.batches().stream().map(QcSchedulePlan::taskPeriod).distinct().count() == 96);
            check("SP41 long annual variants have explicit unambiguous period aliases",
                QcSchedulePlan.taskPeriod(batch("QXQD", "ANNUAL_PUBLICITY", "Q4")).equals("2026-N05-QXQD-PUBLICITY-Q4")
                && QcSchedulePlan.taskPeriod(batch("SJXG", "ANNUAL_SAMPLES", "YEAR")).equals("2026-N05-SJXG-SAMPLES-YEAR"));
            System.out.println("SUMMARY " + results.size() + " schedule checks passed; no database writes or OS clock changes");
        }
        finally
        {
            Path output = Path.of(".local/schedule-plan-results-20261205.json");
            Files.createDirectories(output.getParent());
            Files.writeString(output, JSON.toJSONString(JSONObject.of("checks", results,
                "passed", results.stream().filter(row -> row.getBooleanValue("passed")).count(),
                "scope", "approved immutable schedule calendar and manual QA profiles only; no database or clock writes")));
        }
    }
}
