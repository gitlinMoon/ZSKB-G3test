import java.nio.file.*;
import java.math.BigDecimal;
import java.util.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.service.QcRbService;
import com.ca.report.it.util.*;

/** Quarterly rate deductions are rounded separately and then summed with independent annual caps. */
public class RbScoringProbe {
    static final List<String> checks=new ArrayList<>();
    static void check(String name,boolean result){if(!result)throw new AssertionError(name);checks.add(name);System.out.println("PASS "+name);}
    static QcInitialScoring.Result score(int q,int present,int unclosed){return QcInitialScoring.evaluate(QcRbService.rule(2026,q),new BigDecimal("4"),JSONObject.of("present_reports",present,"expected_reports",QcRbCalendar.quarter(2026,q).expectedReports(),"major_unclosed",unclosed),true);}
    static boolean amount(QcInitialScoring.Result result,String expected){return result.deductAmount().compareTo(new BigDecimal(expected))==0;}
    public static void main(String[] args)throws Exception {
        check("RS01 a complete quarter with no real open issues has zero deduction",amount(score(1,16,0),"0"));
        check("RS02 one missing report among sixteen rounds the quarter deduction HALF_UP",amount(score(1,15,0),"0.13"));
        check("RS03 one reported period among sixteen deducts1.88",amount(score(1,1,0),"1.88"));
        check("RS04 shortened Q4 uses its seven required periods and deducts0.29 for one missing",amount(score(4,6,0),"0.29"));
        check("RS05 fully missing material does not invent a closure problem",amount(QcInitialScoring.evaluate(QcRbService.rule(2026,1),new BigDecimal("4"),null,false),"2"));
        check("RS06 a real open major issue deducts another0.50",amount(score(1,15,1),"0.63"));
        check("RS07 closure and reporting are independently capped at2 then item cap4",amount(score(1,0,100),"4"));
        var policy=QcScoreComponents.scorePolicy(QcRbService.rule(2026,1),new BigDecimal("4"));
        check("RS08 all quarter score snapshots share the same SUM component policy",policy.equals(QcScoreComponents.scorePolicy(QcRbService.rule(2026,4),new BigDecimal("4")))&&policy.getJSONArray("components").stream().allMatch(raw->"SUM".equals(((JSONObject)raw).getString("aggregation"))));
        var quarter=score(1,15,0);var year=QcScoreComponents.aggregate(policy,List.of(new QcScoreComponents.Contribution("Q1",quarter.detailJson()),new QcScoreComponents.Contribution("Q2",score(2,15,0).detailJson())));
        check("RS09 annual reporting sums independently rounded quarter deductions without reweighting",amount(year,"0.26"));
        var capped=QcScoreComponents.aggregate(policy,List.of(new QcScoreComponents.Contribution("Q1",score(1,0,1).detailJson()),new QcScoreComponents.Contribution("Q2",score(2,0,1).detailJson()),new QcScoreComponents.Contribution("Q3",score(3,0,1).detailJson()),new QcScoreComponents.Contribution("Q4",score(4,0,1).detailJson())));
        check("RS10 four missing quarters and four real unresolved issues reach4 without exceeding it",amount(capped,"4"));
        check("RS11 future unsubmitted quarters are not fabricated as contributions",amount(QcScoreComponents.aggregate(policy,List.of()),"0"));
        Files.writeString(Path.of(".local/rb-scoring-results-20261207.json"),JSONObject.of("checks",checks,"databaseWrites",false).toJSONString(JSONWriter.Feature.PrettyFormat));System.out.println("SUMMARY "+checks.size()+" approved RB quarterly scoring checks passed; no database/server");
    }
}
