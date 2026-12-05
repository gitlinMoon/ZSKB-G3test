import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.math.BigDecimal;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.*;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import com.alibaba.fastjson2.*;

/** Actual score and BF templates/includes, all-items fixture models and hostile literal strings.
 * No database, network, browser layout or every-form acceptance claim. */
public class ProgressTemplateProbe extends FillTemplateRenderProbe {
    static final String HOSTILE="<script>window.scoreInjected=1</script><img src=x onerror=bad()>";
    static final List<Map<String,Object>> checks=new ArrayList<>();
    static void check(String name,boolean passed){checks.add(Map.of("check",name,"passed",passed));if(!passed)throw new AssertionError(name);System.out.println("PASS "+name);}
    static Map<String,Object> batch(boolean canView,boolean stage){return values("taskId",991L,"periodLabel","2026第一批"+HOSTILE,"batch",stage?"阶段检查":"独立批次","status","未开放"+HOSTILE,"normalDue","2026-04-10","finalDue","2026-04-25","initialDeduct",null,"effectiveDeduct",null,"countsTowardYear",!stage,"canViewMaterial",canView);}
    static Map<String,Object> item(String code,int index){return values("itemCode",code,"itemName","事项"+index+HOSTILE,"fullScore",new BigDecimal("3"),"currentScore",new BigDecimal("2.50"),"effectiveDeduct",new BigDecimal("0.50"),"completedBatches",1,"expectedBatches",4,"unopenedBatches",2,"awaitingFreeze",1,"pendingReviews",0,"status","待完成","deductionFacts",List.of(values("component","缺漏"+HOSTILE,"reason","真实问题"+HOSTILE,"points",new BigDecimal("0.50"))),"batches",List.of(batch(false,false)),"manualRules",List.of("材料真实性由人工抽样"+HOSTILE));}
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();var engine=new SpringTemplateEngine();int order=1;
        for(String module:List.of("report-it","ruoyi-admin")){var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates").toString()+"/");resolver.setSuffix(".html");resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");resolver.setCacheable(false);resolver.setCheckExistence(true);resolver.setOrder(order++);engine.addTemplateResolver(resolver);}
        var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
        var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/score/progress","getServletPath","/qc/score/progress","getScheme","http","getServerName","127.0.0.1","getServerPort",8090,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());var app=JakartaServletWebApplication.buildApplication(servlet);
        var output=root.resolve(".local/progress-template-render");Files.createDirectories(output);
        String source=Files.readString(root.resolve("report-it/src/main/resources/qc/catalog/2026/items.json"));var catalog=JSON.parseObject(source).getJSONArray("items");var all=new ArrayList<Map<String,Object>>();for(int i=0;i<catalog.size();i++)all.add(item(catalog.getJSONObject(i).getString("code"),i));
        try{
            for(String mode:List.of("score-complete-list","score-incomplete","score-empty","score-sealed")){
                var org=values("orgId",11L,"orgCode","CA011","orgName","测试机构"+HOSTILE,"status",mode.equals("score-sealed")?"年度已封分":"年度进行中","tentativeScore",new BigDecimal("98.50"),"confirmedScore",new BigDecimal("2.50"),"confirmedFullScore",new BigDecimal("3"),"totalDeduct",new BigDecimal("1.50"),"completedBatches",1,"expectedBatches",114,"pendingReviews",2,"unconfiguredItems",mode.equals("score-incomplete")?4:0,"items",all);
                var data=values("year",2026,"notice","未到期不扣分"+HOSTILE,"businessDate","2026-03-05","orgs",mode.equals("score-empty")?List.of():List.of(org));String html=engine.process("qc/score/progress",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",data)));
                check(mode+" resolves actual standard includes and expressions",html.contains("jquery.min.js")&&!html.contains("[[${")&&!html.contains("th:text="));
                check(mode+" hostile names and notices are escaped literal text",!html.contains(HOSTILE)&&html.contains("&lt;script&gt;window.scoreInjected=1"));
                check(mode+" all thirty-seven rows remain present without pagination",mode.equals("score-empty")?html.contains("暂无可查看"):Pattern.compile("/qc/score/progress/item\\?").matcher(html).results().count()==37);
                check(mode+" score detail has no fixed-height nested vertical scrolling",!html.matches("(?s).*overflow-y\\s*:\\s*(?:auto|scroll).*?")&&!html.matches("(?s).*max-height\\s*:.*?"));
                check(mode+" temporary and confirmed ranges are labelled separately",html.contains("已确认得分")&&html.contains("待审")&&html.contains("未到期不扣分"));
                Files.writeString(output.resolve(mode+".html"),html);
            }
            for(String mode:List.of("item-own","item-other-assignee","item-stage","item-no-facts")){
                var data=item("MM",1);data.put("batches",List.of(batch(mode.equals("item-own"),mode.equals("item-stage"))));if(mode.equals("item-no-facts"))data.put("deductionFacts",List.of());
                String html=engine.process("qc/score/progress-item",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",data)));
                check(mode+" actual item template renders safely",html.contains("jquery.min.js")&&!html.contains(HOSTILE)&&!html.contains("th:text="));
                check(mode+" material link respects independent task access",html.contains("href=\"/qc/task/view/991\"")==mode.equals("item-own"));
                check(mode+" pending ungraded batches use labels rather than fake numeric deductions",html.contains("尚未初判")&&html.contains("尚未裁定")&&html.contains("未完成进度不作为扣分"));
                check(mode+" raw clauses explain annual component caps",html.contains("封顶后的当前总扣分")&&html.contains("阶段检查不叠加年度分"));Files.writeString(output.resolve(mode+".html"),html);
            }
            var mail=values("mailId",81,"taskId",991,"subject",HOSTILE,"stateLabel","已收报","receivedAt","2026-02-03T10:00:00+08:00","plainText",HOSTILE,"stateReason","正常"+HOSTILE,"parts",List.of(values("partId",82,"fileName",HOSTILE+".txt")));
            var taskData=values("task",values("orgName","测试机构"+HOSTILE),"subjectTemplate","【顾连IT合规】-CA011-BF-202601-月度","effective",mail,"messages",List.of(mail),
                "quarantines",List.of(values("quarantineId",85,"receivedAt","2026-02-03T10:00:00+08:00","subject",HOSTILE,"declaredSize",25000000,"stateReason","未保存原件"+HOSTILE,"rawAvailable",false)));
            String taskHtml=engine.process("qc/bf/task",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",taskData)));
            check("BF task original text file labels and metadata-only quarantine remain literal",!taskHtml.contains(HOSTILE)&&taskHtml.contains("&lt;script&gt;window.scoreInjected=1")&&taskHtml.contains("未保存原件")&&!taskHtml.contains("/qc/bf/mail/85/raw"));
            check("BF task presents readonly original and MIME evidence routes without manual upload",taskHtml.contains("/qc/bf/mail/81/raw")&&taskHtml.contains("/qc/bf/part/82")&&!taskHtml.contains("type=\"file\""));Files.writeString(output.resolve("bf-task.html"),taskHtml);
            var review=new HashMap<>(mail);review.put("reviewTaskId",83);review.put("freezeId",84);String reviewHtml=engine.process("qc/bf/review",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",review)));
            check("BF review evidence links retain owned review and freeze identifiers",reviewHtml.contains("reviewTaskId=83")&&reviewHtml.contains("freezeId=84")&&!reviewHtml.contains(HOSTILE));Files.writeString(output.resolve("bf-review.html"),reviewHtml);
            String operator=engine.process("qc/bf/operator",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("status",values("successThrough","2026-02-03T10:00:00+08:00","lastError",""))));check("BF operator explains readonly receive and contains no secret configuration",operator.contains("不删除、不发送邮件")&&!operator.contains("auth-code"));Files.writeString(output.resolve("bf-operator.html"),operator);
        }finally{Files.writeString(output.resolve("results.json"),JSONObject.of("checks",checks,"databaseWrites",false,"browserLayoutClaimed",false).toJSONString(JSONWriter.Feature.PrettyFormat));}
        System.out.println("SUMMARY "+checks.size()+" score/BF actual template checks passed; no DB/browser");
    }
}
