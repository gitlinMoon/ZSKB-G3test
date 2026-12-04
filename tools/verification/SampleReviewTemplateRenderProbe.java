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

/** Actual Thymeleaf source rendering. Servlet/data are fixtures; no app/DB/login is started. */
public class SampleReviewTemplateRenderProbe extends FillTemplateRenderProbe {
    static final String HOSTILE="</script><script>window.__sampleInjection=1</script><img src=x onerror=alert(1)>&\"'";
    static final String ORG="模板机构"+HOSTILE;
    static final String ITEM="模板事项"+HOSTILE;
    static final List<Map<String,Object>> results=new ArrayList<>();
    static void check(String name,boolean passed) {
        results.add(Map.of("check",name,"passed",passed));
        System.out.println((passed?"PASS ":"FAIL ")+name);
        if(!passed)throw new AssertionError(name);
    }
    static Map<String,Object> sampleData(String scenario) {
        boolean historical="historical".equals(scenario),frozen="yearfrozen".equals(scenario);
        boolean completed=scenario.startsWith("completed")||frozen;
        String schema=JSONObject.of("fields",JSONArray.of(
            JSONObject.of("key","pass","label","是否符合"+HOSTILE,"type","boolean"),
            JSONObject.of("key","count","label","申报数量","type","number"),
            JSONObject.of("key","note","label","说明","type","text"),
            JSONObject.of("key","empty","label","未填写示例","type","text"),
            JSONObject.of("key","records","label","逐系统记录","type","table","columns",JSONArray.of("系统名称","更换日期")),
            JSONObject.of("key","proof","label","证明材料","type","photo"))).toJSONString();
        String valuesJson=JSONObject.of("pass",false,"count",0,"note",HOSTILE,"empty","",
                "records",JSONArray.of(JSONArray.of("系统甲"+HOSTILE,"2026-12-01"))).toJSONString();
        var d=new HashMap<String,Object>();
        d.put("task",values("taskId",92L,"orgName",ORG,"itemName",ITEM,"batch","普通批次"+HOSTILE));
        d.put("workflow",Map.of("assessmentYear",2026,"fullScoreSnapshot",new BigDecimal("3.00")));
        d.put("freeze",Map.of("freezeId",401L,"frozenSubId",123L,"initialDeduct",new BigDecimal("0.40")));
        d.put("reviewTask",values("reviewTaskId",501L,"freezeId",401L,"status",completed?"COMPLETED":"PENDING",
                "rowRevision",completed?2L:0L,"effectiveDeduct",completed?("completedzero".equals(scenario)?BigDecimal.ZERO:new BigDecimal("0.80")):null));
        d.put("formJson",schema);d.put("valuesJson",valuesJson);
        d.put("initialDetailJson",JSONObject.of("entries",JSONArray.of(
                JSONObject.of("reason","初判规则"+HOSTILE,"points",new BigDecimal("0.40")),
                JSONObject.of("reason","未触发规则","points",BigDecimal.ZERO))).toJSONString());
        d.put("historical",historical);d.put("scoreFrozen",frozen);d.put("canDecide",!historical&&!frozen);
        d.put("requestKey","sample-template-request-20261204");d.put("periodLabel","2026年第2批");
        d.put("attachments",List.of(Map.of("attId",601L,"fieldKey","proof","fileName","证明"+HOSTILE+".png",
                "url","/qc/review/task/501/freeze/401/att/601","previewUrl","/qc/review/task/501/freeze/401/att/601/preview")));
        d.put("history",historical?List.of():List.of(Map.of("freezeId",301L,"periodLabel","2026年第1批"+HOSTILE,"batch","普通批次")));
        d.put("verdicts",completed&&!historical?List.of(Map.of("revisionNo",1L,"reviewerName","核验人"+HOSTILE,
                "conclusion","扣分","totalDeduct",BigDecimal.ZERO,"deductReason","核验理由"+HOSTILE,
                "correctionReason","更正原因"+HOSTILE,"comment","备注"+HOSTILE)):List.of());
        return d;
    }
    static boolean hasControl(String html,String id) { return html.contains("id=\""+id+"\""); }
    static String input(String html,String id) {
        var matcher=Pattern.compile("<input\\b[^>]*\\bid=\""+id+"\"[^>]*>").matcher(html);
        if(!matcher.find())throw new AssertionError("Missing input "+id);
        var value=Pattern.compile("\\bvalue=\"([^\"]*)\"").matcher(matcher.group());
        if(!value.find())throw new AssertionError("Missing input value "+id);return value.group(1);
    }
    public static void main(String[] args)throws Exception {
        var root=Path.of("").toAbsolutePath();var output=root.resolve(".local/sample-review-template-render");Files.createDirectories(output);
        var engine=new SpringTemplateEngine();int order=1;
        for(String module:List.of("report-it","ruoyi-admin")) {
            var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates").toString()+"/");
            resolver.setSuffix(".html");resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");
            resolver.setCacheable(false);resolver.setCheckExistence(true);resolver.setOrder(order++);engine.addTemplateResolver(resolver);
        }
        var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));
        var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
        var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/review/task/501", "getServletPath","/qc/review/task/501","getScheme","http","getServerName","127.0.0.1","getServerPort",8089,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));
        var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());
        var app=JakartaServletWebApplication.buildApplication(servlet);
        try {
            for(String scenario:List.of("queue","queueempty","pending","completed","completedzero","historical","yearfrozen")) {
                boolean queue=scenario.startsWith("queue");
                var variables=new HashMap<String,Object>();Map<String,Object> data=null;
                if(queue) {
                    variables.put("orgs","queueempty".equals(scenario)?List.of():List.of(Map.of("orgCode","CA011","orgName",ORG)));
                    variables.put("items","queueempty".equals(scenario)?List.of():List.of(Map.of("code","MM","name",ITEM)));
                } else {data=sampleData(scenario);variables.put("data",data);}
                String html=engine.process(queue?"qc/review/review":"qc/review/material",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,variables));
                Files.writeString(output.resolve(scenario+".html"),html);
                check(scenario+" resolves actual template and includes",!html.contains("th:inline=")&&!html.contains("[[${")&&html.contains("/js/jquery.min.js"));
                check(scenario+" has no A/B selector or return controls",!html.contains("autoLevel")&&!html.contains("returnTpl")&&!html.contains("returnForCorrection")&&!html.contains("value=\"A\"")&&!html.contains("value=\"B\""));
                // JavaScript serialization may safely contain literal <img inside a quoted string.
                // Its closing script tags are escaped; check DOM markup separately from script data.
                String markup=Pattern.compile("<script\\b[^>]*>.*?</script\\s*>",Pattern.CASE_INSENSITIVE|Pattern.DOTALL).matcher(html).replaceAll("");
                check(scenario+" hostile markup never escapes into raw HTML",!markup.contains(HOSTILE)&&!markup.contains("<img src=x"));
                if(queue) {
                    check(scenario+" range choices are all pending completed",html.indexOf("value=\"all\"")<html.indexOf("value=\"pending\"")&&html.indexOf("value=\"pending\"")<html.indexOf("value=\"done\"")&&!html.contains("待重报"));
                    if("queue".equals(scenario))check("queue item and institution names are HTML escaped",html.contains("&lt;/script&gt;")&&html.contains("&lt;img src=x"));
                } else {
                    boolean editable=Boolean.TRUE.equals(data.get("canDecide"));
                    check(scenario+" decision controls match read-only state",hasControl(html,"totalDeduct")==editable&&hasControl(html,"deductReason")==editable&&hasControl(html,"correctionReason")==editable&&hasControl(html,"reviewComment")==editable&&html.contains("class=\"btn btn-success sample-decision\"")==editable);
                    check(scenario+" contextual renderer loads",html.contains("/qc/js/sample-review.js"));
                    var script=Pattern.compile("window\\.sampleReviewData=(.*?);</script>",Pattern.DOTALL).matcher(html);
                    if(!script.find())throw new AssertionError("Material inline data missing "+scenario);
                    var roundtrip=JSON.parseObject(script.group(1));
                    check(scenario+" serialized hostile data round-trips losslessly",ORG.equals(roundtrip.getJSONObject("task").getString("orgName"))&&HOSTILE.equals(JSON.parseObject(roundtrip.getString("valuesJson")).getString("note")));
                    if("pending".equals(scenario))check("pending uses initial deduction input",new BigDecimal(input(html,"totalDeduct")).compareTo(new BigDecimal("0.40"))==0);
                    if("completed".equals(scenario))check("completed exposes audited correction",html.contains("更正本轮裁定")&&new BigDecimal(input(html,"totalDeduct")).compareTo(new BigDecimal("0.80"))==0);
                    if("completedzero".equals(scenario))check("completed zero is retained instead of initial fallback",new BigDecimal(input(html,"totalDeduct")).signum()==0&&html.contains("更正本轮裁定"));
                    if("historical".equals(scenario))check("historical hides verdict and history sections",html.contains("此前批次材料，仅供关联查看")&&!hasControl(html,"sampleVerdicts")&&!hasControl(html,"sampleHistory"));
                    if("yearfrozen".equals(scenario))check("annual frozen notice is shown",html.contains("本年度分数已冻结，裁定仅供查看"));
                }
            }
        }finally { Files.writeString(output.resolve("results.json"),JSON.toJSONString(results,JSONWriter.Feature.PrettyFormat)); }
        System.out.println("SUMMARY "+results.size()+" actual Thymeleaf checks passed across 7 modes; no DB/browser writes");
    }
}
