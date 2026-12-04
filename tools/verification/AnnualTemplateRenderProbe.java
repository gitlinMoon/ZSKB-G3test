import java.nio.file.*;
import java.util.*;
import java.math.BigDecimal;
import java.util.regex.Pattern;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.*;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import com.alibaba.fastjson2.*;

/** Actual templates/includes with fixture servlet data; no app, database or browser is started. */
public class AnnualTemplateRenderProbe extends FillTemplateRenderProbe {
    static final String HOSTILE="</script><script>window.__annualInjection=1</script><img src=x onerror=alert(1)>&\"'";
    static final List<Map<String,Object>> checks=new ArrayList<>();
    static void verify(String name,boolean ok){checks.add(Map.of("check",name,"passed",ok));System.out.println((ok?"PASS ":"FAIL ")+name);if(!ok)throw new AssertionError(name);}
    static String schema(){return JSONObject.of("fields",JSONArray.of(
        JSONObject.of("key","answer","label","是否符合"+HOSTILE,"type","boolean","required",true),
        JSONObject.of("key","count","label","人数","type","number"),
        JSONObject.of("key","note","label","说明","type","text"),
        JSONObject.of("key","proof","label","证明材料","type","file"))).toJSONString();}
    static String recordValues(){return JSONObject.of("answer",false,"count",0,"note",HOSTILE,"proof",JSONArray.of(601)).toJSONString();}
    static Map<String,Object> record(long id,boolean locked,boolean editable,boolean inherited){
        return values("recordId",id,"subId",id+100,"recordRevision",2,"collectionTaskId",92,"formJson",schema(),"formSnapshotJson",schema(),
            "valuesJson",recordValues(),"initialDeduct",new BigDecimal("0.25"),"effectiveDeduct",inherited?new BigDecimal("0.10"):new BigDecimal("0.25"),
            "withdrawn",false,"locked",locked,"pendingReview",false,"canEdit",editable,"inherited",inherited,"canReview",editable,"awaitingSourceReview",false,
            "priorVerdict",inherited?Map.of("reviewerName","复核员"+HOSTILE,"reason","原材料结论"+HOSTILE):null,
            "attachments",List.of(Map.of("attId",601,"fieldKey","proof","fileName","证明"+HOSTILE+".pdf",
                "url","/qc/review/task/501/freeze/401/att/601","previewUrl","/qc/review/task/501/freeze/401/att/601/preview")));
    }
    static Map<String,Object> collectionData(String scenario){
        boolean writable="collection-writable".equals(scenario);
        boolean snapshot="collection-snapshot-pending".equals(scenario);
        var first=record(701,!snapshot,false,false);var second=record(702,false,writable,false);
        if(snapshot){first.put("pendingReview",true);first.put("awaitingSourceReview",true);}
        return values("task",Map.of("taskId",92,"rowRevision",2,"orgName","年度机构"+HOSTILE,"itemName","培训"+HOSTILE),
            "collection",Map.of("requiredCount",2),"canWrite",writable,"requestKey","annual-template-request-20261204",
            "writeUnavailableReason",writable?"":"collection-operator".equals(scenario)?"运维仅供查看":"材料已冻结，仅供查看",
            "assessmentCoverageStart","2097-11-05","assessmentCoverageEnd","2098-11-04","frozenSnapshot",snapshot,
            "formJson",schema(),"records",List.of(first,second));
    }
    static Map<String,Object> reviewData(String scenario){
        boolean annual=!"review-batch".equals(scenario),frozen="review-frozen".equals(scenario),stage="review-stage".equals(scenario);
        boolean inherited="review-inherited".equals(scenario);
        boolean pendingInherited="review-pending-inherited".equals(scenario);
        Map<String,Object> data=values("task",Map.of("taskId",92,"orgName","年度机构"+HOSTILE,"itemName","培训"+HOSTILE,"batch","收口批次"),
            "workflow",Map.of("fullScoreSnapshot",new BigDecimal("3.00")),"freeze",Map.of("initialDeduct",new BigDecimal("0.50")),
            "formJson",schema(),"valuesJson",recordValues(),"periodLabel","2098年度",
            "reviewTask",values("reviewTaskId",501,"rowRevision",2,"status",frozen?"COMPLETED":"PENDING","effectiveDeduct",frozen?BigDecimal.ZERO:null),
            "requestKey","annual-template-request-20261204","initialDetailJson","{\"entries\":[]}","historical",false,"scoreFrozen",frozen,
            "canDecide",!frozen,"annual",annual,"annualPhase",stage?"STAGE":"FINAL","awaitingSourceReview",pendingInherited,"attachments",List.of(),"history",List.of(),"verdicts",List.of());
        if(annual){
            data.put("annualResult",Map.of("effectiveDeduct",new BigDecimal("0.35"),"countMissingDeduct",BigDecimal.ZERO));
            var first=record(701,!pendingInherited,false,inherited||pendingInherited);
            if(pendingInherited){
                first.put("awaitingSourceReview",true);first.put("pendingReview",true);first.put("priorVerdict",null);
                first.put("effectiveDeduct",first.get("initialDeduct"));
            }
            data.put("annualRecords",List.of(first,record(702,false,!frozen,false)));
        }
        return data;
    }
    static Map<String,Object> scoreData(String scenario){
        boolean configured=!"score-unconfigured".equals(scenario),frozen="score-frozen".equals(scenario);
        Map<String,Object> item=Map.of("itemId",25,"itemName","培训"+HOSTILE,"fullScore",new BigDecimal("3.00"),"effectiveDeduct",BigDecimal.ZERO,"frozenScoredTasks",1,"expectedScoredTasks",1,"confirmed",frozen);
        Map<String,Object> org=values("orgId",11,"orgCode","CA011","orgName","年度机构"+HOSTILE,"fullScore",new BigDecimal("3.00"),"tentativeScore",new BigDecimal("3.00"),
            "confirmedScore",frozen?new BigDecimal("3.00"):BigDecimal.ZERO,"confirmedFullScore",frozen?new BigDecimal("3.00"):BigDecimal.ZERO,"items",List.of(item));
        return values("year",2098,"scoreFrozen",frozen,"manifestSealed",configured,"blockingReasons",frozen?List.of():List.of("年度尚未完成"+HOSTILE),"orgs",configured?List.of(org):List.of());
    }
    static boolean control(String html,String id){return html.contains("id=\""+id+"\"");}
    public static void main(String[] args)throws Exception {
        var root=Path.of("").toAbsolutePath();var output=root.resolve(".local/annual-template-render");Files.createDirectories(output);
        var engine=new SpringTemplateEngine();int order=1;
        for(String module:List.of("report-it","ruoyi-admin")){
            var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates").toString()+"/");resolver.setSuffix(".html");
            resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");resolver.setCacheable(false);resolver.setCheckExistence(true);resolver.setOrder(order++);engine.addTemplateResolver(resolver);
        }
        var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
        var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/annual/collection/92","getServletPath","/qc/annual/collection/92","getScheme","http","getServerName","127.0.0.1","getServerPort",8089,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));
        var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());var app=JakartaServletWebApplication.buildApplication(servlet);
        List<String> modes=List.of("collection-writable","collection-operator","collection-frozen","collection-snapshot-pending","review-stage","review-final","review-inherited","review-pending-inherited","review-frozen","review-batch","score-unconfigured","score-pending","score-frozen");
        try{
            for(String mode:modes){
                boolean collection=mode.startsWith("collection"),review=mode.startsWith("review");
                Map<String,Object> data=collection?collectionData(mode):review?reviewData(mode):scoreData(mode);
                String template=collection?"qc/annual/collection":review?"qc/review/material":"qc/score/workflow";
                String html=engine.process(template,new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",data)));
                Files.writeString(output.resolve(mode+".html"),html);
                verify(mode+" resolves source template and real includes",!html.contains("th:inline=")&&!html.contains("[[${")&&html.contains("/js/jquery.min.js"));
                String markup=Pattern.compile("<script\\b[^>]*>.*?</script\\s*>",Pattern.CASE_INSENSITIVE|Pattern.DOTALL).matcher(html).replaceAll("");
                verify(mode+" hostile data does not create markup",!markup.contains("<img src=x")&&!markup.contains("<script>window.__annualInjection")&&!markup.contains(HOSTILE));
                String variable=collection?"annualMaterialData":review?"sampleReviewData":"workflowYearData";
                var script=Pattern.compile("window\\."+variable+"=(.*?);(?:</script>|\\r?\\n)",Pattern.DOTALL).matcher(html);
                if(!script.find())throw new AssertionError("Serialized page data missing "+mode);
                var roundtrip=JSON.parseObject(script.group(1));
                verify(mode+" round-trips flags and typed zero values",collection?roundtrip.getBooleanValue("canWrite")==Boolean.TRUE.equals(data.get("canWrite")):
                    review?roundtrip.getBooleanValue("canDecide")==Boolean.TRUE.equals(data.get("canDecide")):roundtrip.getIntValue("year")==2098);
                if(collection){
                    verify(mode+" add button follows actual write permission",control(html,"annualAdd")==Boolean.TRUE.equals(data.get("canWrite")));
                    var first=roundtrip.getJSONArray("records").getJSONObject(0);
                    verify(mode+" archived materials retain independent record versions",roundtrip.getJSONArray("records").size()==2&&first.getLongValue("recordId")==701&&first.getLongValue("subId")==801&&!first.getBooleanValue("canEdit")
                        &&(first.getBooleanValue("locked")||("collection-snapshot-pending".equals(mode)&&first.getBooleanValue("pendingReview"))));
                    verify(mode+" cross-year coverage dates survive template serialization","2097-11-05".equals(roundtrip.getString("assessmentCoverageStart"))&&"2098-11-04".equals(roundtrip.getString("assessmentCoverageEnd")));
                    verify(mode+" material script and immutable notice present",html.contains("/qc/js/annual-material.js")&&html.contains("不能撤回、补传或替换"));
                    verify(mode+" values false/zero and hostile text survive serialization",JSON.parseObject(roundtrip.getJSONArray("records").getJSONObject(1).getString("valuesJson")).getIntValue("count")==0&&HOSTILE.equals(JSON.parseObject(roundtrip.getJSONArray("records").getJSONObject(1).getString("valuesJson")).getString("note")));
                    if("collection-snapshot-pending".equals(mode))verify("pending snapshot keeps exact record readonly without a new-record control",roundtrip.getBooleanValue("frozenSnapshot")&&!roundtrip.getBooleanValue("canWrite")&&!control(html,"annualAdd")
                        &&first.getBooleanValue("awaitingSourceReview")&&roundtrip.getJSONArray("records").stream().allMatch(r->!((JSONObject)r).getBooleanValue("canEdit")));
                }else if(review){
                    boolean annual=Boolean.TRUE.equals(data.get("annual")),can=Boolean.TRUE.equals(data.get("canDecide"));
                    verify(mode+" annual and batch decision sections stay separate",control(html,"annualCorrectionReason")== (annual&&can)&&control(html,"totalDeduct")==(!annual&&can));
                    verify(mode+" annual renderer is loaded only for annual data",html.contains("/qc/js/annual-review.js")==annual);
                    if("review-stage".equals(mode))verify("stage explicitly avoids early annual shortfall penalty",html.contains("本阶段不处罚全年尚未完成的次数")&&html.contains("本阶段材料暂评"));
                    if("review-final".equals(mode))verify("final view identifies annual closeout",html.contains("年度累计材料收口"));
                    if("review-inherited".equals(mode))verify("inherited record keeps original verdict and cannot be edited",roundtrip.getJSONArray("annualRecords").getJSONObject(0).getBooleanValue("inherited")&&!roundtrip.getJSONArray("annualRecords").getJSONObject(0).getBooleanValue("canReview")&&roundtrip.getJSONArray("annualRecords").getJSONObject(0).getJSONObject("priorVerdict")!=null);
                    if("review-pending-inherited".equals(mode)){
                        var first=roundtrip.getJSONArray("annualRecords").getJSONObject(0);var second=roundtrip.getJSONArray("annualRecords").getJSONObject(1);
                        verify("pending inherited review serializes exact readonly record version without inventing a completed verdict",roundtrip.getBooleanValue("awaitingSourceReview")&&first.getLongValue("recordId")==701&&first.getLongValue("subId")==801
                            &&first.getBooleanValue("inherited")&&first.getBooleanValue("awaitingSourceReview")&&!first.getBooleanValue("canReview")&&!first.getBooleanValue("canEdit")&&first.get("priorVerdict")==null
                            &&first.getBigDecimal("effectiveDeduct").compareTo(first.getBigDecimal("initialDeduct"))==0);
                        verify("pending inherited record does not suppress review of different new material",second.getLongValue("recordId")==702&&second.getLongValue("subId")==802&&second.getBooleanValue("canReview")&&!second.getBooleanValue("awaitingSourceReview")&&roundtrip.getBooleanValue("canDecide"));
                    }
                    if("review-frozen".equals(mode))verify("annual frozen view hides both save paths",!control(html,"annualCorrectionReason")&&!control(html,"totalDeduct")&&!html.contains("onclick=\"decideAnnualRecords()\"")&&html.contains("本年度分数已冻结，裁定仅供查看"));
                    if("review-batch".equals(mode))verify("ordinary pending review retains original total-deduction controls",control(html,"totalDeduct")&&control(html,"deductReason")&&control(html,"correctionReason")&&!html.contains("id=\"annualRecordReview\""));
                }else{
                    verify(mode+" score data does not add a manual score mutation control",html.contains("刷新结果")&&!html.contains("/qc/review/decide")&&!html.contains("重算全部"));
                    if("score-unconfigured".equals(mode))verify("unconfigured inventory never displays confirmed totals",html.contains("暂不显示已确认总分")&&roundtrip.getJSONArray("orgs").isEmpty());
                    if("score-pending".equals(mode))verify("pending score retains separate confirmed denominator",roundtrip.getJSONArray("orgs").getJSONObject(0).getBigDecimal("confirmedFullScore").signum()==0&&html.contains("阶段结果"));
                    if("score-frozen".equals(mode))verify("frozen score explicitly shows final state",html.contains("年度结果已封分")&&!html.contains("暂不显示已确认总分")&&roundtrip.getBooleanValue("scoreFrozen"));
                }
            }
        }finally{Files.writeString(output.resolve("results.json"),JSON.toJSONString(Map.of("checks",checks,"modes",modes,"databaseWrites",false,"browserLayoutClaimed",false),JSONWriter.Feature.PrettyFormat));}
        System.out.println("SUMMARY "+checks.size()+" actual annual Thymeleaf checks across "+modes.size()+" modes passed; no DB/browser writes");
    }
}
