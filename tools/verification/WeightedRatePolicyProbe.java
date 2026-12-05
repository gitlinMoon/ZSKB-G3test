import java.math.*;
import java.nio.file.*;
import java.util.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.util.*;
import com.ruoyi.common.exception.ServiceException;
/** Explicit optional zero-rate policy; existing policies retain their refusal until approved. */
public class WeightedRatePolicyProbe {
 static final List<Map<String,Object>> results=new ArrayList<>();
 static void check(String name,boolean pass){results.add(Map.of("check",name,"passed",pass));if(!pass)throw new AssertionError(name);System.out.println("PASS "+name);}
 static boolean denied(Runnable r){try{r.run();return false;}catch(ServiceException e){return true;}}
 static JSONObject policy(boolean approved){var component=JSONObject.of("id","rate","label","真实按期率","cap",2,"aggregation","WEIGHTED_RATE");if(approved)component.put("zeroDenominatorPolicy","ZERO_RATE");return JSONObject.of("policyId","approved.test","revision",1,"itemCap",4,"components",JSONArray.of(component,JSONObject.of("id","closure","label","闭环","cap",2,"aggregation","SUM")));}
 static String rule(boolean approved){return JSONObject.of("version",3,"scorePolicy",policy(approved),"missing_submission",JSONObject.of("facts",JSONArray.of(fact(0,1,"2"),JSONObject.of("componentId","closure","ruleId","missing_closure","factCode","missing_closure","points",0,"reason","不虚构具体闭环问题"))),"checks",JSONArray.of(JSONObject.of("id","report_rate","componentId","rate","op","rate","desc","按期率","num","on","den","all","points",2))).toJSONString();}
 static JSONObject fact(int num,int den,String points){return JSONObject.of("componentId","rate","ruleId","rate","factCode","rate","reason","真实计数","points",new BigDecimal(points),"numerator",num,"denominator",den,"op","rate","fullPoints",2);}
 public static void main(String[] args)throws Exception{
  try {
   check("WR01 prior policy still refuses an unapproved zero denominator",denied(()->QcInitialScoring.evaluate(rule(false),new BigDecimal("4"),JSONObject.of("on",0,"all",0),true)));
   var zero=QcInitialScoring.evaluate(rule(true),new BigDecimal("4"),JSONObject.of("on",0,"all",0),true);
   check("WR02 explicit zero-rate policy deducts the two-point rate component",zero.deductAmount().compareTo(new BigDecimal("2"))==0);
   var eight=QcInitialScoring.evaluate(rule(true),new BigDecimal("4"),JSONObject.of("on",8,"all",10),true);
   check("WR03 regular eight-of-ten counts deduct exactly zero point forty",eight.deductAmount().compareTo(new BigDecimal("0.40"))==0);
   var weighted=QcScoreComponents.aggregate(policy(true),List.of(new QcScoreComponents.Contribution("one",eight.detailJson()),new QcScoreComponents.Contribution("zero",zero.detailJson())));
   check("WR04 zero-required batch adds no invented denominator when other real reports exist",weighted.deductAmount().compareTo(new BigDecimal("0.40"))==0);
   check("WR05 empty ongoing year has no current deduction or invented count fact",QcScoreComponents.aggregate(policy(true),List.of()).deductAmount().signum()==0);
   var facts=JSONArray.of(fact(0,0,"2"),JSONObject.of("componentId","closure","ruleId","close","factCode","close","reason","已核实无闭环缺漏","points",0));
   check("WR06 explicit zero-rate final review preserves real zero counts",QcScoreComponents.normalizeDecision(rule(true),new BigDecimal("4"),facts).deductAmount().compareTo(new BigDecimal("2"))==0);
   var forged=JSON.parseArray(facts.toJSONString());forged.getJSONObject(0).put("points",0);
   check("WR07 a forged full score cannot replace zero-denominator policy",denied(()->QcScoreComponents.normalizeDecision(rule(true),new BigDecimal("4"),forged)));
   check("WR08 approved marker cannot appear on a SUM component",denied(()->{var p=policy(true);p.getJSONArray("components").getJSONObject(1).put("zeroDenominatorPolicy","ZERO_RATE");QcScoreComponents.aggregate(p,List.of());}));
   check("WR09 unknown zero-denominator policy is rejected",denied(()->{var p=policy(true);p.getJSONArray("components").getJSONObject(0).put("zeroDenominatorPolicy","FULL");QcScoreComponents.aggregate(p,List.of());}));
   check("WR10 impossible numerator cannot be accepted",denied(()->QcInitialScoring.evaluate(rule(true),new BigDecimal("4"),JSONObject.of("on",1,"all",0),true)));
   check("WR11 policy snapshot retains explicit marker",JSON.parseObject(zero.detailJson()).getJSONObject("scorePolicy").getJSONArray("components").getJSONObject(1).getString("zeroDenominatorPolicy").equals("ZERO_RATE"));
  }finally{Files.writeString(Path.of(".local/weighted-rate-policy-results-20261205.json"),JSONObject.of("checks",results,"businessPolicyActivated",false).toJSONString(JSONWriter.Feature.PrettyFormat));}
  System.out.println("SUMMARY "+results.size()+" explicit weighted-rate policy checks passed; no business policy activation");
 }
}
