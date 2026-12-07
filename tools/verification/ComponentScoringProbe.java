import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.util.QcInitialScoring;
import com.ca.report.it.util.QcScoreComponents;
import com.ruoyi.common.exception.ServiceException;

/** Pure calculator regression. No Spring context, database, server, fixtures or Maven needed. */
public class ComponentScoringProbe {
    static final List<String> results=new ArrayList<>();
    interface Action {void run();}
    static void check(String name,boolean okay){if(!okay)throw new AssertionError(name);results.add(name);System.out.println("PASS "+name);}
    static void rejects(String name,Action action){try{action.run();}catch(ServiceException expected){check(name,true);return;}throw new AssertionError("Not rejected: "+name);}
    static BigDecimal d(String value){return new BigDecimal(value);}
    static JSONObject component(String id,String cap){return JSONObject.of("id",id,"label",id,"cap",d(cap),"aggregation","SUM");}
    static JSONObject policy(String id,String cap,JSONObject...components){return JSONObject.of("policyId",id,"revision",1,"itemCap",d(cap),"components",JSONArray.of((Object[])components));}
    static JSONObject rule(JSONObject policy,JSONArray missing,JSONObject...checks){return JSONObject.of("version",3,"scorePolicy",policy,"missing_submission",JSONObject.of("facts",missing),"checks",JSONArray.of((Object[])checks));}
    static JSONObject fact(String component,String code,String points){return JSONObject.of("componentId",component,"ruleId",code,"factCode",code,"points",d(points),"reason","明确事实 "+code);}
    static JSONObject absence(String component,String field){return JSONObject.of("id",field+".missing","componentId",component,"op","attachment_count_lt","field",field,"expected",1,"per",1,"desc","缺材料 "+field);}
    static QcInitialScoring.Result initial(JSONObject rule,JSONObject values,boolean present){return QcInitialScoring.evaluate(rule.toJSONString(),rule.getJSONObject("scorePolicy").getBigDecimal("itemCap"),values,present);}
    static QcInitialScoring.Result manual(JSONObject rule,JSONObject...facts){return QcScoreComponents.normalizeDecision(rule.toJSONString(),rule.getJSONObject("scorePolicy").getBigDecimal("itemCap"),JSONArray.of((Object[])facts));}
    static boolean points(QcInitialScoring.Result result,String value){return result.deductAmount().compareTo(d(value))==0;}
    static QcScoreComponents.Contribution contribution(String namespace,QcInitialScoring.Result result){return new QcScoreComponents.Contribution(namespace,result.detailJson());}
    static JSONObject copy(JSONObject value){return JSON.parseObject(value.toJSONString());}

    public static void main(String[] args)throws Exception{
        var oldRule=JSONObject.of("version",2,"missing_submission",JSONObject.of("points",2,"reason","缺报"),"checks",JSONArray.of(JSONObject.of("op","rate","num","signed","den","should","points",2,"desc","签署率")));
        var oldResult=QcInitialScoring.evaluate(oldRule.toJSONString(),d("2"),JSONObject.of("signed",0,"should",0),true);
        check("CP01 version2 existing zero-expected signature rule remains unchanged",points(oldResult,"2")&&JSON.parseObject(oldResult.detailJson()).getIntValue("version")==2);

        var pplPolicy=policy("PPL.components","3",component("table7","1"),component("table8","1"),component("content","1"));
        var ppl=rule(pplPolicy,JSONArray.of(fact("table7","table7.missing","1"),fact("table8","table8.missing","1"),fact("content","all.missing","1")),
            absence("table7","file7"),absence("table8","file8"),JSONObject.of("id","both.missing","componentId","content","op","all_attachments_missing","fields",JSONArray.of("file7","file8"),"points",1,"desc","两份材料全无，内容无评定依据"));
        check("CP02 absent optional attachment keys count zero and whole missing scores zero",points(initial(ppl,new JSONObject(),true),"3")&&points(initial(ppl,null,false),"3"));
        check("CP03 both required lists present have zero deduction",points(initial(ppl,JSONObject.of("file7",JSONArray.of(1),"file8",JSONArray.of(2)),true),"0"));
        check("CP04 one missing list retains only its own one-point deduction",points(initial(ppl,JSONObject.of("file7",new JSONArray(),"file8",JSONArray.of(2)),true),"1"));
        check("CP05 manual final facts retain missing-list initial plus one independent quality point",points(manual(ppl,fact("table7","table7.missing","1"),fact("table8","table8.okay","0"),fact("content","content.bad","1")),"2"));
        rejects("CP06 explicit invalid optional attachment types are refused",()->initial(ppl,JSONObject.of("file7","not-array"),true));
        rejects("CP07 explicit null attachment value is not a fabricated empty array",()->initial(ppl,JSONObject.of("file7",null),true));
        rejects("CP08 repeated attachment identifiers are refused",()->initial(ppl,JSONObject.of("file7",JSONArray.of(1,1)),true));
        rejects("CP09 final decision must include every component including zero",()->manual(ppl,fact("table7","missing","1")));
        rejects("CP10 unknown component cannot consume another budget",()->manual(ppl,fact("unknown","unknown","1"),fact("table7","a","0"),fact("table8","b","0"),fact("content","c","0")));
        rejects("CP11 duplicate fact code across components is not double-counted",()->manual(ppl,fact("table7","same","1"),fact("table8","same","1"),fact("content","content","0")));
        rejects("CP12 negative facts are refused",()->manual(ppl,fact("table7","a","-1"),fact("table8","b","0"),fact("content","c","0")));
        rejects("CP13 three-decimal facts are refused",()->manual(ppl,fact("table7","a","0.001"),fact("table8","b","0"),fact("content","c","0")));
        var noReason=fact("table7","a","1");noReason.put("reason"," ");
        rejects("CP14 unexplained manual facts are refused",()->manual(ppl,noReason,fact("table8","b","0"),fact("content","c","0")));

        var cxbg=rule(policy("CXBG.components","5",component("list","1"),component("sample","3"),component("access","1")),new JSONArray());
        var cxbgResult=manual(cxbg,fact("list","list","0"),fact("sample","sample","4"),fact("access","access","0"));
        check("CP15 sample raw four caps at its three-point component before item cap",points(cxbgResult,"3")&&JSON.parseObject(cxbgResult.detailJson()).getBigDecimal("rawDeduct").compareTo(d("4"))==0);
        var overlap=rule(policy("overlap","3",component("quantity","3"),component("quality","3")),new JSONArray());
        check("CP16 component caps may overlap and exceed total item cap",points(manual(overlap,fact("quantity","quantity","2"),fact("quality","quality","2")),"3"));

        var zcmx=rule(policy("ZCMX.components","3",component("types","1.5"),component("accuracy","0.5"),component("reconcile","1")),new JSONArray());
        var quarter=manual(zcmx,fact("types","missing.type","0.5"),fact("accuracy","accuracy","0"),fact("reconcile","reconcile","0"));
        var four=new ArrayList<QcScoreComponents.Contribution>();for(int i=1;i<=4;i++)four.add(contribution("TASK:"+i,quarter));
        check("CP17 four distinct quarterly losses share one annual component cap",points(QcScoreComponents.aggregate(zcmx.getJSONObject("scorePolicy"),four),"1.5"));
        check("CP18 identical same-source contribution retries are idempotent",points(QcScoreComponents.aggregate(zcmx.getJSONObject("scorePolicy"),List.of(contribution("TASK:1",quarter),contribution("TASK:1",quarter))),"0.5"));
        var different=manual(zcmx,fact("types","missing.type","1"),fact("accuracy","accuracy","0"),fact("reconcile","reconcile","0"));
        rejects("CP19 conflicting same-source facts fail closed instead of choosing a higher loss",()->QcScoreComponents.aggregate(zcmx.getJSONObject("scorePolicy"),List.of(contribution("TASK:1",quarter),contribution("TASK:1",different))));
        var revisedPolicy=copy(zcmx.getJSONObject("scorePolicy"));revisedPolicy.put("revision",2);
        rejects("CP20 changed annual component policy cannot be mixed into old snapshots",()->QcScoreComponents.aggregate(revisedPolicy,List.of(contribution("TASK:1",quarter))));
        rejects("CP21 scalar version2 results cannot silently enter component aggregation",()->QcScoreComponents.aggregate(zcmx.getJSONObject("scorePolicy"),List.of(contribution("TASK:1",oldResult))));

        var weightedComponent=component("timeliness","2");weightedComponent.put("aggregation","WEIGHTED_RATE");
        var weighted=rule(policy("weighted.test.only","4",weightedComponent,component("closure","2")),new JSONArray(),JSONObject.of("id","report.rate","componentId","timeliness","op","rate","num","on_time","den","expected","points",2,"desc","按真实批次计数计算"));
        var rateA=initial(weighted,JSONObject.of("on_time",1,"expected",1),true);
        var rateB=initial(weighted,JSONObject.of("on_time",0,"expected",9),true);
        var weightedAnnual=QcScoreComponents.aggregate(weighted.getJSONObject("scorePolicy"),List.of(contribution("TASK:1",rateA),contribution("TASK:2",rateB)));
        check("CP22 weighted rates use sum numerators over sum denominators rather than mean of batch losses",points(weightedAnnual,"1.80"));
        rejects("CP23 weighted zero-denominator policy is explicitly unresolved",()->initial(weighted,JSONObject.of("on_time",0,"expected",0),true));
        var weightedFact=fact("timeliness","report.rate","1");weightedFact.put("numerator",0);weightedFact.put("denominator",9);
        rejects("CP24 manual weighted points cannot disagree with recognised actual counts",()->manual(weighted,weightedFact,fact("closure","closure","0")));
        var sumRate=rule(policy("SMCN.components","2",component("coverage","2")),JSONArray.of(fact("coverage","missing","2")),JSONObject.of("id","coverage.rate","componentId","coverage","op","rate","num","signed","den","should","points",2,"desc","签署率"));
        check("CP25 ordinary SUM signature rate keeps approved zero-denominator zero coverage",points(initial(sumRate,JSONObject.of("signed",0,"should",0),true),"2"));

        var counted=rule(policy("SLCS.components","2",component("report","1.5"),component("open","0.5")),new JSONArray(),JSONObject.of("id","open.count","componentId","open","op","count_gt","field","open_vulnerabilities","threshold",0,"per",d("0.5"),"desc","明确未闭环漏洞数量"));
        check("CP26 explicit issue count multiplies loss then respects component cap",points(initial(counted,JSONObject.of("open_vulnerabilities",3),true),"0.5"));
        rejects("CP27 explicit issue counts reject fractions rather than counting file contents",()->initial(counted,JSONObject.of("open_vulnerabilities",0.5),true));
        var conditional=rule(policy("conditional.components","2",component("audit","2")),new JSONArray(),JSONObject.of("id","training.absent","componentId","audit","op","bool_false","field","has_training","per",d("0.4"),"desc","重大变化且缺培训","when",JSONObject.of("field","major_change","equals",true)));
        check("CP28 conditional false branch does not impose an unrelated absence deduction",points(initial(conditional,JSONObject.of("major_change",false),true),"0"));
        check("CP29 conditional true branch deducts the explicit declared negative",points(initial(conditional,JSONObject.of("major_change",true,"has_training",false),true),"0.4"));
        rejects("CP30 absent conditional control field is rejected instead of silently hiding a deduction",()->initial(conditional,new JSONObject(),true));
        var badRule=copy(conditional);badRule.getJSONArray("checks").getJSONObject(0).put("silent_extra",true);
        rejects("CP31 unknown rule fields are not silently ignored",()->initial(badRule,JSONObject.of("major_change",false),true));
        check("CP32 an explicitly empty annual contribution set creates no premature deduction",points(QcScoreComponents.aggregate(zcmx.getJSONObject("scorePolicy"),List.of()),"0"));
        var interval=rule(policy("QXSC.interval","3",component("rounds","3")),new JSONArray(),JSONObject.of("id","round.interval","componentId","rounds","op","natural_months_lt","field","review_date","previousField","_qc_previous_date","months",6,"per",d("1.5"),"desc","不足六自然月仅认一次"));
        check("CP33 exactly six natural months passes without an extra penalty",points(initial(interval,JSONObject.of("review_date","2026-07-31","_qc_previous_date","2026-01-31"),true),"0"));
        check("CP34 one day short of six natural months deducts one invalid round",points(initial(interval,JSONObject.of("review_date","2026-07-30","_qc_previous_date","2026-01-31"),true),"1.5"));
        check("CP35 month-end clamp follows LocalDate plusMonths rather than180 days",points(initial(interval,JSONObject.of("review_date","2027-02-28","_qc_previous_date","2026-08-31"),true),"0"));
        check("CP36 leap-day six-month boundary is reproducible",points(initial(interval,JSONObject.of("review_date","2024-08-29","_qc_previous_date","2024-02-29"),true),"0"));
        check("CP37 no previous effective date imposes no interval deduction",points(initial(interval,JSONObject.of("review_date","2026-07-01"),true),"0")&&points(initial(interval,JSONObject.of("review_date","2026-07-01","_qc_previous_date",""),true),"0"));
        check("CP38 reversed actual dates remain insufficient interval rather than becoming valid",points(initial(interval,JSONObject.of("review_date","2026-01-01","_qc_previous_date","2026-07-01"),true),"1.5"));
        rejects("CP39 interval rejects invalid dates rather than treating them as a first round",()->initial(interval,JSONObject.of("review_date","2026-02-30"),true));
        var untrusted=copy(interval);untrusted.getJSONArray("checks").getJSONObject(0).put("previousField","caller_editable_date");
        rejects("CP40 interval context must use a reserved server field",()->initial(untrusted,JSONObject.of("review_date","2026-01-01"),true));
        var anyMissing=rule(policy("CJXJ.components","2",component("quarters","2")),new JSONArray(),JSONObject.of("id","quarter.record.missing","componentId","quarters","op","any_attachments_missing","fields",JSONArray.of("register","patrol"),"points",d("0.5"),"desc","季度出入或巡检记录缺漏只扣一次"));
        check("CP41 any-missing two absent attachments incur only one half-point loss",points(initial(anyMissing,new JSONObject(),true),"0.5"));
        check("CP42 any-missing left absent and right present incurs one half-point",points(initial(anyMissing,JSONObject.of("patrol",JSONArray.of(1)),true),"0.5"));
        check("CP43 any-missing right absent and left present incurs one half-point",points(initial(anyMissing,JSONObject.of("register",JSONArray.of(1)),true),"0.5"));
        check("CP44 any-missing both present incurs no loss",points(initial(anyMissing,JSONObject.of("register",JSONArray.of(1),"patrol",JSONArray.of(2)),true),"0"));
        var annualPolicy=policy("annual.components","3",component("quantity","3"),component("exam","3"));annualPolicy.put("missingRecordComponentId","quantity");
        var annualRule=rule(annualPolicy,new JSONArray());
        check("CP45 explicit annual missing component survives policy normalization without guessing component order","quantity".equals(QcScoreComponents.scorePolicy(annualRule.toJSONString(),d("3")).getString("missingRecordComponentId")));
        var unknownMissing=copy(annualRule);unknownMissing.getJSONObject("scorePolicy").put("missingRecordComponentId","unknown");
        rejects("CP46 annual missing component must reference an actual defined component",()->initial(unknownMissing,null,false));
        Path catalog=Path.of("report-it/src/main/resources/qc/catalog/2026/items.json");int catalogVariants=0;
        if(Files.exists(catalog)){
            JSONObject manifest=JSON.parseObject(Files.readString(catalog));int configured=0,paused=0;
            for(Object raw:manifest.getJSONArray("items")){
                JSONObject item=(JSONObject)raw;String code=item.getString("code");
                if("PAUSED".equals(item.getString("scoringStatus"))){paused++;check("CAT "+code+" paused scoring stays outside executable formula validation","RB".equals(code));continue;}
                configured++;
                for(Object rawVariant:item.getJSONArray("variants")){
                    JSONObject variant=(JSONObject)rawVariant;JSONObject configuredRule=variant.getJSONObject("initialRule");
                    QcInitialScoring.Result validated=QcInitialScoring.evaluate(configuredRule.toJSONString(),item.getBigDecimal("fullScore"),null,false);
                    JSONObject detail=JSON.parseObject(validated.detailJson());
                    check("CAT "+code+"/"+variant.getString("key")+" validates actual formal component rule",detail.getIntValue("version")==3&&detail.getJSONArray("componentTotals").size()==configuredRule.getJSONObject("scorePolicy").getJSONArray("components").size());catalogVariants++;
                }
            }
            check("CAT approved formal inventory has37 configured items and no unresolved paused score",configured==37&&paused==0);
        }
        Path evidence=Path.of(".local/component-scoring-results-20261207.json");Files.createDirectories(evidence.getParent());
        Files.writeString(evidence,JSONObject.of("checks",results.size(),"results",results,"catalogVariantsValidated",catalogVariants,"databaseOperations",false,"springStarted",false,"mavenInvoked",false,"RBFormalScoringImplemented",true).toJSONString(JSONWriter.Feature.PrettyFormat));
        System.out.println("SUMMARY "+results.size()+" component calculation checks passed; no database or application started");
    }
}
