import java.nio.file.*;
import java.time.*;
import java.util.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.util.QcRbCalendar;
import com.ca.report.it.util.QcRbCalendar.ReportType;
import com.ruoyi.common.exception.ServiceException;

/** Pure approved RB calendar checks. No database, mailbox, server or business configuration mutation. */
public class RbCalendarProbe {
    static final List<String> checks=new ArrayList<>();
    static void check(String name,boolean okay){if(!okay)throw new AssertionError(name);checks.add(name);System.out.println("PASS "+name);}
    static boolean denied(Runnable run){try{run.run();return false;}catch(ServiceException expected){return true;}}
    public static void main(String[] args)throws Exception {
        var first=QcRbCalendar.quarter(2026,1);var last=QcRbCalendar.quarter(2026,4);
        check("RC01 first three quarters cover complete natural quarters",first.from().equals(LocalDate.of(2026,1,1))&&first.through().equals(LocalDate.of(2026,3,31))&&QcRbCalendar.quarter(2026,2).through().equals(LocalDate.of(2026,6,30))&&QcRbCalendar.quarter(2026,3).through().equals(LocalDate.of(2026,9,30)));
        check("RC02 Q4 ends inclusively on November10 without counting future reports",last.from().equals(LocalDate.of(2026,10,1))&&last.through().equals(LocalDate.of(2026,11,10))&&last.weeklyReports()==6&&last.monthlyReports()==1&&last.expectedReports()==7);
        check("RC03 Q1 expected denominator counts thirteen weekly and three monthly reports",first.weeklyReports()==13&&first.monthlyReports()==3&&first.expectedReports()==16);
        check("RC04 weekly periods always run Monday to Sunday",first.periods().stream().filter(p->p.type()==ReportType.WEEKLY).allMatch(p->p.periodStart().getDayOfWeek()==DayOfWeek.MONDAY&&p.periodEnd().getDayOfWeek()==DayOfWeek.SUNDAY&&p.periodStart().plusDays(6).equals(p.periodEnd())));
        check("RC05 cross-quarter week belongs only to the quarter containing its Sunday",QcRbCalendar.requirePeriod(first,"WEEKLY","2026-01-04").periodStart().equals(LocalDate.of(2025,12,29))&&denied(()->QcRbCalendar.requirePeriod(first,"WEEKLY","2026-04-05")));
        check("RC06 partial November and December monthly reports cannot inflate Q4 completion",denied(()->QcRbCalendar.requirePeriod(last,"MONTHLY","2026-11-30"))&&denied(()->QcRbCalendar.requirePeriod(last,"MONTHLY","2026-12-31")));
        check("RC07 every expected report identity is unique",new HashSet<>(first.periods().stream().map(QcRbCalendar.Period::key).toList()).size()==first.expectedReports());
        check("RC08 invalid types days dates and quarters are rejected",denied(()->QcRbCalendar.requirePeriod(first,"weekly","2026-03-29"))&&denied(()->QcRbCalendar.requirePeriod(first,"WEEKLY","2026-03-30"))&&denied(()->QcRbCalendar.requirePeriod(first,"MONTHLY","2026-02-29"))&&denied(()->QcRbCalendar.quarter(2026,0))&&denied(()->QcRbCalendar.quarter(1999,1)));
        var leap=QcRbCalendar.quarter(2024,1);check("RC09 leap February is counted as its true complete monthly period",QcRbCalendar.requirePeriod(leap,"MONTHLY","2024-02-29").periodStart().equals(LocalDate.of(2024,2,1)));
        check("RC10 a Sunday on November10 is counted while the following week is excluded",QcRbCalendar.quarter(2024,4).periods().stream().anyMatch(p->p.type()==ReportType.WEEKLY&&p.periodEnd().equals(LocalDate.of(2024,11,10)))&&denied(()->QcRbCalendar.requirePeriod(QcRbCalendar.quarter(2024,4),"WEEKLY","2024-11-17")));
        check("RC11 calendar snapshot includes reproducible immutable period identities",first.json().getJSONArray("periods").size()==16&&first.json().getString("version").equals(QcRbCalendar.VERSION)&&first.json().getIntValue("expectedReports")==16);
        try{first.periods().clear();throw new AssertionError("Mutable calendar");}catch(UnsupportedOperationException expected){check("RC12 exposed calendar periods cannot be mutated",true);}
        Files.writeString(Path.of(".local/rb-calendar-results-20261207.json"),JSONObject.of("checks",checks,"databaseWrites",false,"approvedPolicy",true).toJSONString(JSONWriter.Feature.PrettyFormat));
        System.out.println("SUMMARY "+checks.size()+" approved RB calendar checks passed; no database/server");
    }
}
