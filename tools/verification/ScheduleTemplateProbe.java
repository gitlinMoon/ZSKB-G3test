import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.*;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import com.alibaba.fastjson2.*;
import com.ca.report.it.util.QcSchedulePlan;

/** Real source templates/includes and approved calendar; servlet transport/business rows are fixtures. */
public class ScheduleTemplateProbe extends FillTemplateRenderProbe {
    static final String HOSTILE="<script>window.scheduleInjected=1</script> \" <img src=x onerror=bad()>";
    static final List<Map<String,Object>> checks=new ArrayList<>();
    static void check(String name,boolean passed){if(!passed)throw new AssertionError(name);checks.add(Map.of("check",name,"passed",true));System.out.println("PASS "+name);}
    static boolean disabled(String html,String id){return Pattern.compile("<button[^>]*id=\""+id+"\"[^>]*disabled",Pattern.DOTALL).matcher(html).find();}
    static Map<String,Object> preview(boolean active,boolean matches,int orgs){return values("orgCount",orgs,"ordinaryItemCount",33,"batchCountPerOrg",96,
        "expectedTaskCount",orgs*96,"registeredTaskCount",active?orgs*96:0,"tasksToCreate",active?0:orgs*96,"activated",active,
        "matchesInstalledConfiguration",matches,"canActivate",matches&&orgs>0,"configHash","config-"+HOSTILE,"orgScopeHash","orgs-"+HOSTILE);}
    public static void main(String[] args)throws Exception{
        var root=Path.of("").toAbsolutePath();var engine=new SpringTemplateEngine();int order=1;
        for(String module:List.of("report-it","ruoyi-admin")){var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates").toString()+"/");resolver.setSuffix(".html");resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");resolver.setCacheable(false);resolver.setCheckExistence(true);resolver.setOrder(order++);engine.addTemplateResolver(resolver);}
        var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
        var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/schedule","getServletPath","/qc/schedule","getScheme","http","getServerName","127.0.0.1","getServerPort",8089,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));
        var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());var app=JakartaServletWebApplication.buildApplication(servlet);
        var plan=new QcSchedulePlan();var items=JSON.parseObject(Files.readString(root.resolve("report-it/src/main/resources/qc/catalog/2026/items.json"))).getJSONArray("items");
        var names=new HashMap<String,String>();for(Object raw:items){var item=(JSONObject)raw;names.put(item.getString("code"),item.getString("name"));}
        var batches=plan.batches().stream().map(b->values("code",b.code(),"name",names.get(b.code())+HOSTILE,"periodLabel",b.periodLabel(),"packageCode",b.packageCode(),
            "opening",b.openDate().toString(),"normalDue",b.normalDue().toString(),"finalDue",b.finalDueInclusive().toString(),"reminders",String.join("、",b.remindDates().stream().map(Object::toString).toList()),"materialStart",b.materialPeriodStart().toString(),"reportThrough",b.reportThrough().toString())).toList();
        var output=root.resolve(".local/schedule-template-render");Files.createDirectories(output);var modes=new ArrayList<Map<String,Object>>();
        try{
            for(String mode:List.of("index-inactive","index-active","index-mismatch","index-no-org","index-acceptance","reminders-filled","reminders-empty","acceptance-normal","acceptance-final","task-ops","task-filler")){
                String kind=mode.split("-")[0],template;var vars=new HashMap<String,Object>();
                if(kind.equals("index")){boolean active=mode.equals("index-active"),matches=!mode.equals("index-mismatch");int orgs=mode.equals("index-no-org")?0:2;
                    vars.putAll(values("batches",batches,"blockers",plan.blockers(),"preview",preview(active,matches,orgs),"acceptanceMode",mode.equals("index-acceptance")));template="qc/schedule/index";
                }else if(kind.equals("reminders")){vars.put("reminders",mode.equals("reminders-empty")?List.of():List.of(values("orgName","机构"+HOSTILE,"itemName","事项"+HOSTILE,"periodLabel","第一季度","remindDate","2026-03-01","normalDue","2026-03-10","finalDue","2026-03-25","taskStatus","待填报","taskId",91)));template="qc/schedule/reminders";
                }else if(kind.equals("acceptance")){vars.put("today",mode.equals("acceptance-final")?"2026-11-15":"2026-03-05");vars.put("profiles",List.of(Map.of("label","第一季度开放"+HOSTILE,"date","2026-03-01")));template="qc/schedule/acceptance";
                }else{vars.putAll(values("overdueAllow",false,"orgs",mode.equals("task-ops")?List.of(Map.of("orgId",11,"orgCode","CA011","orgName",HOSTILE)):null,"years",mode.equals("task-ops")?List.of("2026","2025"):null,"items",List.of(Map.of("code","MM","name",HOSTILE))));template="qc/task/task";}
                String html=engine.process(template,new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,vars));
                check(mode+" resolves source template and standard includes",html.contains("jquery.min.js")&&!html.contains("[[${")&&!html.contains("th:inline="));
                String markup=html.replaceAll("(?is)<script\\b[^>]*>.*?</script\\s*>","");
                check(mode+" hostile names never become script or image nodes",!html.contains("<script>window.scheduleInjected=1</script>")&&!markup.contains("<img src=x onerror=bad()>"));
                if(kind.equals("index")){
                    boolean expected=!mode.equals("index-mismatch")&&!mode.equals("index-no-org");
                    check(mode+" activation control respects preview state",disabled(html,"activate-plan")==!expected);
                    check(mode+" includes every approved batch without raw rule JSON",html.contains("96批次")&&html.contains("33个普通事项")&&html.split("<tr>",-1).length-1>=plan.batches().size()&&!html.contains("recordRule")&&!html.contains("initialRuleJson"));
                    check(mode+" activation hashes safely roundtrip as script data",html.contains("var activation=")&&html.contains("canActivate=")&&!html.contains("config-"+HOSTILE));
                    check(mode+" isolated acceptance link appears only in acceptance mode",html.contains("href=\"/qc/acceptance\"")==mode.equals("index-acceptance"));
                }else if(kind.equals("reminders")){
                    check(mode+" starts with view-only reminder loading",html.contains("QcScheduleView.reminders(")&&!html.contains("qc/schedule/activate")&&!html.contains("type:'post'"));
                    check(mode+" correctly serializes supplied reminder data",mode.equals("reminders-empty")?html.contains("),[],ctx"):html.contains("taskId\":91")&&html.contains("scheduleInjected"));
                }else if(kind.equals("acceptance")){
                    check(mode+" date controls preserve expected date and annual bounds",html.contains("min=\"2025-11-05\"")&&html.contains("max=\"2026-11-15\"")&&html.contains("var today=\""+vars.get("today")+"\""));
                    check(mode+" execution output uses business labels rather than raw JSON",html.contains("QcScheduleView.executionResult(r.data)")&&!html.contains("JSON.stringify(r.data)")&&!html.contains("Q1_OPEN"));
                    check(mode+" only explicit controls can advance or execute",html.contains("addEventListener('click'")&&html.contains("if(processing)return")&&html.contains("acceptanceBusy(true)"));
                }else{
                    check(mode+" task filters reflect server-supplied institutions",html.contains("id=\"taskOrg\"")==mode.equals("task-ops"));
                    check(mode+" task page includes package and stage navigation",html.contains("qc/annual-package/fill/")&&html.contains("qc/package/fill/")&&html.contains("阶段材料"));
                    check(mode+" task actions validate identifiers and escape displayed text",html.contains("Number.isSafeInteger(id)")&&html.contains("escape: true")&&html.contains("taskText(m[1])"));
                }
                Files.writeString(output.resolve(mode+".html"),html);modes.add(Map.of("mode",mode,"kind",kind,"file",mode+".html"));
            }
        }finally{Files.writeString(output.resolve("results.json"),JSON.toJSONString(Map.of("checks",checks,"modes",modes,"databaseWrites",false,"browserLayoutClaimed",false)));}
        System.out.println("SUMMARY "+checks.size()+" real schedule/task Thymeleaf checks across "+modes.size()+" modes passed; no DB/browser");
    }
}
