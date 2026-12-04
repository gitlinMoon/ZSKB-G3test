import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import com.ca.report.it.util.QcSamplingPolicy;
import com.ca.report.it.util.QcWorkflowWindow;
import com.ca.report.it.util.QcWorkflowWindow.State;

/** Pure workflow boundary checks. No Spring application, database or existing task is touched. */
public class WorkflowPolicyProbe
{
    private static final List<String> passed = new ArrayList<>();
    private static void check(String name, boolean value)
    {
        if (!value) { throw new AssertionError(name); }
        passed.add(name);
        System.out.println("PASS " + name);
    }
    private static void rejects(String name, Runnable action)
    {
        try { action.run(); }
        catch (IllegalArgumentException e) { check(name, true); return; }
        throw new AssertionError(name);
    }
    private static Instant time(String value) { return Instant.parse(value); }

    public static void main(String[] args) throws Exception
    {
        Path output = Path.of(".local/workflow-policy-results-20261204.json");
        Files.createDirectories(output.getParent());
        var normal = LocalDate.of(2026, 3, 31);
        var window = QcWorkflowWindow.of(LocalDate.of(2026, 3, 1), normal, true,
                QcWorkflowWindow.DEFAULT_GRACE_DAYS);
        check("W01 default grace is 15 days ending across month", window.getEffectiveGraceDays() == 15
                && window.getFinalDeadlineDate().equals(LocalDate.of(2026, 4, 15)));
        check("W02 opening is inclusive in Beijing time", window.stateAt(time("2026-02-28T15:59:59.999Z")) == State.NOT_OPEN
                && window.stateAt(time("2026-02-28T16:00:00Z")) == State.OPEN);
        check("W03 normal deadline includes final millisecond and then enters grace",
                window.stateAt(time("2026-03-31T15:59:59.999Z")) == State.OPEN
                && window.stateAt(time("2026-03-31T16:00:00Z")) == State.GRACE);
        check("W04 final deadline includes final millisecond and closes at exact instant",
                window.stateAt(time("2026-04-15T15:59:59.999Z")) == State.GRACE
                && window.stateAt(time("2026-04-15T16:00:00Z")) == State.CLOSED);
        check("W05 exclusive instants use Beijing midnight", window.getNormalEndExclusive().equals(time("2026-03-31T16:00:00Z"))
                && window.getFinalEndExclusive().equals(time("2026-04-15T16:00:00Z")));
        var off = QcWorkflowWindow.of(null, normal, false, 15);
        check("W06 disabled grace ends at normal deadline", off.getEffectiveGraceDays() == 0
                && off.getFinalDeadlineDate().equals(normal)
                && off.stateAt(time("2026-03-31T16:00:00Z")) == State.CLOSED);
        var zeroOn = QcWorkflowWindow.of(null, normal, true, 0);
        var zeroOff = QcWorkflowWindow.of(null, normal, false, 0);
        check("W07 zero grace ignores switch without restoring default", zeroOn.getEffectiveGraceDays() == 0
                && zeroOn.getFinalEndExclusive().equals(zeroOff.getFinalEndExclusive())
                && zeroOn.getFinalEndExclusive().equals(off.getFinalEndExclusive()));
        rejects("W08 negative grace rejected even when disabled", () -> QcWorkflowWindow.of(null, normal, false, -1));
        rejects("W09 missing normal deadline rejected", () -> QcWorkflowWindow.of(null, null, true, 15));
        rejects("W10 opening after final deadline rejected", () -> QcWorkflowWindow.of(LocalDate.of(2026, 4, 16), normal, true, 15));
        rejects("W16 opening after normal deadline rejected even inside grace", () -> QcWorkflowWindow.of(LocalDate.of(2026, 4, 1), normal, true, 15));
        var leap = QcWorkflowWindow.of(null, LocalDate.of(2024, 2, 28), true, 1);
        check("W11 leap-day grace crosses into March correctly", leap.getFinalDeadlineDate().equals(LocalDate.of(2024, 2, 29))
                && leap.getFinalEndExclusive().equals(time("2024-02-29T16:00:00Z")));
        var year = QcWorkflowWindow.of(null, LocalDate.of(2026, 12, 31), true, 15);
        check("W12 grace can cross year and is not silently cut by annual deadline", year.getFinalDeadlineDate().equals(LocalDate.of(2027, 1, 15)));
        var utcClock = Clock.fixed(time("2026-03-31T16:00:00Z"), ZoneOffset.UTC);
        var westClock = Clock.fixed(utcClock.instant(), ZoneOffset.ofHours(-10));
        check("W13 caller clock zone does not alter business boundary", window.stateAt(utcClock) == State.GRACE
                && window.stateAt(westClock) == State.GRACE);
        check("W14 exact final instant always closed on repeated calls", window.stateAt(window.getFinalEndExclusive()) == State.CLOSED
                && window.stateAt(Clock.fixed(window.getFinalEndExclusive(), ZoneOffset.UTC)) == State.CLOSED);
        rejects("W15 unrepresentable deadline rejected", () -> QcWorkflowWindow.of(null, LocalDate.MAX, false, 0));
        check("S01 empty pool selects zero", QcSamplingPolicy.sampleSize(0) == 0
                && QcSamplingPolicy.selectTaskIds(List.of(), 19L).isEmpty());
        check("S02 small pools round 60 percent up", QcSamplingPolicy.sampleSize(1) == 1
                && QcSamplingPolicy.sampleSize(2) == 2 && QcSamplingPolicy.sampleSize(3) == 2
                && QcSamplingPolicy.sampleSize(5) == 3);
        check("S03 100 tasks selects 60", QcSamplingPolicy.sampleSize(100) == 60);
        check("S04 largest int count does not overflow", QcSamplingPolicy.sampleSize(Integer.MAX_VALUE) == 1288490189);
        rejects("S05 negative population count rejected", () -> QcSamplingPolicy.sampleSize(-1));
        List<Long> ids = new ArrayList<>();
        for (long id = 1; id <= 100; id++) { ids.add(id); }
        List<Long> original = List.copyOf(ids);
        List<Long> selected = QcSamplingPolicy.selectTaskIds(ids, 912345L);
        check("S06 sample has exact count without replacement", selected.size() == 60
                && new HashSet<>(selected).size() == 60 && ids.containsAll(selected));
        check("S07 source task pool is unchanged", ids.equals(original));
        check("S08 same batch seed reproduces selection", selected.equals(QcSamplingPolicy.selectTaskIds(ids, 912345L)));
        Collections.reverse(ids);
        check("S09 query order does not change seeded selection", selected.equals(QcSamplingPolicy.selectTaskIds(ids, 912345L)));
        check("S10 different batch seed changes this fixture selection", !selected.equals(QcSamplingPolicy.selectTaskIds(ids, 912346L)));
        rejects("S11 duplicate task IDs rejected rather than undercounted", () -> QcSamplingPolicy.selectTaskIds(List.of(3L, 3L), 1L));
        rejects("S12 null task ID rejected", () -> QcSamplingPolicy.selectTaskIds(Arrays.asList(1L, null), 1L));
        rejects("S13 zero task ID rejected", () -> QcSamplingPolicy.selectTaskIds(List.of(0L), 1L));
        rejects("S14 negative task ID rejected", () -> QcSamplingPolicy.selectTaskIds(List.of(-1L), 1L));
        rejects("S15 missing task pool rejected", () -> QcSamplingPolicy.selectTaskIds(null, 1L));
        boolean immutable = false;
        try { selected.add(101L); }
        catch (UnsupportedOperationException e) { immutable = true; }
        check("S16 selection cannot be mutated after calculation", immutable);
        String checks = passed.stream().map(name -> "{\"check\":\"" + name + "\",\"passed\":true}")
                .collect(java.util.stream.Collectors.joining(",\n"));
        String result = "{\"passed\":" + passed.size() + ",\"scope\":\"pure date/sample calculations; no database, jobs or production integration\",\"checks\":[\n" + checks + "\n]}";
        Files.writeString(output, result, StandardCharsets.UTF_8);
        System.out.println("SUMMARY " + passed.size() + " workflow policy checks passed; no database writes");
    }
}
