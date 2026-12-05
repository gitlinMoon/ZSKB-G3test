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
        boolean writable="collection-writable".equals(scenario)||"collection-zh-declaration-editable".equals(scenario);
        boolean snapshot="collection-snapshot-pending".equals(scenario);
        var first=record(701,!snapshot,false,false);var second=record(702,false,writable,false);
        if(snapshot){first.put("pendingReview",true);first.put("awaitingSourceReview",true);}
        var data=values("task",Map.of("taskId",92,"rowRevision",2,"orgName","年度机构"+HOSTILE,"itemName","培训"+HOSTILE,"itemCode",scenario.startsWith("collection-zh-")?"ZHLC":"PX"),
            "collection",Map.of("requiredCount",2),"canWrite",writable,"requestKey","annual-template-request-20261204",
            "writeUnavailableReason",writable?"":"collection-operator".equals(scenario)?"运维仅供查看":"材料已冻结，仅供查看",
            "assessmentCoverageStart","2097-11-05","assessmentCoverageEnd","2098-11-04","frozenSnapshot",snapshot,
            "formJson",schema(),"records",List.of(first,second));
        if(scenario.startsWith("collection-zh-")&&!scenario.endsWith("missing")){
            var declaration=Map.of("types",List.of("新增","禁用"),"note",HOSTILE,"revision",3);
            if(scenario.endsWith("snapshot")){data.put("declarationSnapshot",declaration);data.put("frozenSnapshot",true);}
            else data.put("declaration",declaration);
        }
        return data;
    }
    static Map<String,Object> reviewData(String scenario){
        boolean annual=!scenario.endsWith("batch"),frozen=scenario.endsWith("frozen"),stage="review-stage".equals(scenario);
        boolean inherited="review-inherited".equals(scenario);
        boolean pendingInherited="review-pending-inherited".equals(scenario);
        Map<String,Object> data=values("task",Map.of("taskId",92,"orgName","年度机构"+HOSTILE,"itemName","培训"+HOSTILE,"batch","收口批次","itemCode","PX"),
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
        if(scenario.startsWith("review-v3")){
            String rule=componentRule(),detail=componentDetail();
            data.put("ruleJson",rule);data.put("recordRuleJson",rule);data.put("initialDetailJson",detail);
            data.put("initialComponentDetailJson",detail);data.put("effectiveComponentDetailJson",detail);
            data.put("verdicts",List.of(Map.of("revisionNo",1,"conclusion","按分项裁定","totalDeduct",0.35,"componentDetailJson",detail,"reviewerName",HOSTILE)));
            if(annual)for(Object raw:(List<?>)data.get("annualRecords")){
                @SuppressWarnings("unchecked")var row=(Map<String,Object>)raw;
                row.put("ruleJson",rule);row.put("initialComponentDetailJson",detail);row.put("effectiveComponentDetailJson",detail);
            }
            if("review-v3-annual".equals(scenario)){
                data.put("task",Map.of("taskId",92,"orgName","年度机构"+HOSTILE,"itemName","账号全生命周期","batch","年度收口","itemCode","ZHLC"));
                data.put("declarationSnapshot",Map.of("types",List.of("变更"),"note",HOSTILE,"revision",2));
            }
        }
        return data;
    }
    static String componentRule(){return JSONObject.of("version",3,"scorePolicy",JSONObject.of("policyId","2098.fixture","revision",1,"itemCap",3,
        "components",JSONArray.of(JSONObject.of("id","presence","label","材料完整性"+HOSTILE,"cap",1,"aggregation","SUM"),JSONObject.of("id","quality","label","材料问题","cap",2,"aggregation","SUM")))).toJSONString();}
    static String componentDetail(){var policy=JSON.parseObject(componentRule()).getJSONObject("scorePolicy");return JSONObject.of("version",3,"scorePolicy",policy,
        "facts",JSONArray.of(JSONObject.of("componentId","presence","ruleId","auto.presence","factCode","auto.presence","points",0,"reason","无缺件"+HOSTILE),JSONObject.of("componentId","quality","ruleId","manual.quality","factCode","manual.quality","points",0.35,"reason",HOSTILE)),
        "componentTotals",JSONArray.of(JSONObject.of("componentId","presence","deductAmount",0),JSONObject.of("componentId","quality","deductAmount",0.35)),"deductAmount",0.35).toJSONString();}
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
        List<String> modes=new ArrayList<>(List.of("collection-writable","collection-operator","collection-frozen","collection-snapshot-pending","collection-zh-declaration-editable","collection-zh-declaration-snapshot","collection-zh-declaration-missing","review-stage","review-final","review-inherited","review-pending-inherited","review-frozen","review-batch","review-v3-batch","review-v3-annual","review-v3-frozen","score-unconfigured","score-pending","score-frozen"));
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
                    verify(mode+" declaration is separate and limited to ZHLC",control(html,"annualDeclaration")==mode.startsWith("collection-zh-"));
                    if(mode.startsWith("collection-zh-")){
                        verify(mode+" declaration cannot become another counted record",html.contains("此声明不作为案例，不增加全年5例")&&roundtrip.getJSONArray("records").size()==2);
                        verify(mode+" absent declaration is not silently serialized as empty",mode.endsWith("missing")?roundtrip.get("declaration")==null&&roundtrip.get("declarationSnapshot")==null:
                            (mode.endsWith("snapshot")?roundtrip.getJSONObject("declarationSnapshot"):roundtrip.getJSONObject("declaration")).getJSONArray("types").size()==2);
                    }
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
                    if(mode.startsWith("review-v3")){
                        verify(mode+" component renderer precedes decision scripts",html.indexOf("/qc/js/component-verdict.js")>0&&html.indexOf("/qc/js/component-verdict.js")<html.indexOf("/qc/js/sample-review.js"));
                        verify(mode+" strict component policy and effective zero survive serialization",JSON.parseObject(roundtrip.getString("ruleJson")).getIntValue("version")==3
                            &&JSON.parseObject(roundtrip.getString("initialComponentDetailJson")).getJSONArray("facts").getJSONObject(0).getBigDecimal("points").signum()==0);
                        verify(mode+" frozen permissions hide editable component controls",control(html,"componentDecision")==(!annual&&can));
                        if("review-v3-annual".equals(mode))verify("ZHLC review displays immutable declaration snapshot with no save control",control(html,"annualDeclarationSnapshot")&&html.contains("冻结时的年度未发生类型声明")&&!control(html,"annualDeclarationSave"));
                    }
                }else{
                    verify(mode+" score data does not add a manual score mutation control",html.contains("刷新结果")&&!html.contains("/qc/review/decide")&&!html.contains("重算全部"));
                    if("score-unconfigured".equals(mode))verify("unconfigured inventory never displays confirmed totals",html.contains("暂不显示已确认总分")&&roundtrip.getJSONArray("orgs").isEmpty());
                    if("score-pending".equals(mode))verify("pending score retains separate confirmed denominator",roundtrip.getJSONArray("orgs").getJSONObject(0).getBigDecimal("confirmedFullScore").signum()==0&&html.contains("阶段结果"));
                    if("score-frozen".equals(mode))verify("frozen score explicitly shows final state",html.contains("年度结果已封分")&&!html.contains("暂不显示已确认总分")&&roundtrip.getBooleanValue("scoreFrozen"));
                }
            }
            var forms=JSON.parseObject(Files.readString(root.resolve("report-it/src/main/resources/qc/catalog/2026/forms.json"))).getJSONArray("forms");
            for(Object raw:forms){var form=(JSONObject)raw;String code=form.getString("code"),mode="fill-v3-"+code;modes.add(mode);
                var material=data(false,false,false);var formJson=form.getJSONObject("formJson");var submitted=new JSONObject();
                for(Object fieldRaw:formJson.getJSONArray("fields")){var field=(JSONObject)fieldRaw;Object value=switch(field.getString("type")){
                    case "boolean"->Boolean.FALSE;case "number"->0;case "date"->"2026-10-10";case "select"->field.getJSONArray("options").getString(0);
                    case "file","photo"->new JSONArray();case "table"->{var row=new JSONArray();for(Object col:field.getJSONArray("columns"))row.add(HOSTILE);yield JSONArray.of(row);}default->HOSTILE;};submitted.put(field.getString("key"),value);}
                material.put("formJson",formJson.toJSONString());material.put("valuesJson",submitted.toJSONString());
                material.put("task",Map.of("taskId",92,"rowRevision",2,"status","待填报","batch","固定批次"+HOSTILE));
                material.put("taskInfo",Map.of("orgName","模板机构"+HOSTILE,"itemName",form.getString("name"),"itemCode",code,"periodKey","2026年度","dueDate","2026-10-20","finalDeadline","2026-11-04","workflowVersion",2));
                material.put("formContext",Map.of("problem",HOSTILE,"source",HOSTILE));
                String html=engine.process("qc/task/fill-v3",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",material,"overdueAllow",false)));
                Files.writeString(output.resolve(mode+".html"),html);
                verify(mode+" resolves actual formal form and source template",html.contains("window._taskId = 92")&&!html.contains("th:inline=")&&!html.contains("[[${"));
                verify(mode+" no legacy return or review mutation controls",!control(html,"returnTpl")&&!control(html,"review-actions")&&!html.contains("qc/review/confirm"));
                verify(mode+" escaped user data never breaks script boundaries",!html.contains("<script>window.__annualInjection=1</script>")&&html.contains("请如实提报，会抽查证明材料。"));
                verify(mode+" serialized form retains explicit V3 validation",html.contains("validationProfile")&&html.contains("V3")&&html.contains("最终截止后冻结材料并初判"));
            }
        }finally{Files.writeString(output.resolve("results.json"),JSON.toJSONString(Map.of("checks",checks,"modes",modes,"databaseWrites",false,"browserLayoutClaimed",false),JSONWriter.Feature.PrettyFormat));}
        System.out.println("SUMMARY "+checks.size()+" actual annual Thymeleaf checks across "+modes.size()+" modes passed; no DB/browser writes");
    }
}
