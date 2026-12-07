import java.nio.file.*;
import java.util.*;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.*;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import com.alibaba.fastjson2.*;
import com.ca.report.it.util.QcRbCalendar;

/** Actual approved RB reports and retired baseline templates; no database or browser. */
public class RbTemplateProbe extends FillTemplateRenderProbe {
    static final List<Map<String,Object>> checks=new ArrayList<>();
    static void check(String name,boolean passed){if(!passed)throw new AssertionError(name);checks.add(Map.of("check",name,"passed",true));System.out.println("PASS "+name);}
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();var engine=new SpringTemplateEngine();int order=1;
        for(String module:List.of("report-it","ruoyi-admin")){var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates")+"/");resolver.setSuffix(".html");resolver.setCharacterEncoding("UTF-8");resolver.setTemplateMode("HTML");resolver.setCheckExistence(true);resolver.setOrder(order++);engine.addTemplateResolver(resolver);}
        var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
        var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/rb/task/901","getServletPath","/qc/rb/task/901","getScheme","http","getServerName","127.0.0.1","getServerPort",8091,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());var app=JakartaServletWebApplication.buildApplication(servlet);
        String hostile="<script>window.rbInjected=1</script><img src=x onerror=bad()>";Path out=root.resolve(".local/rb-template-render");Files.createDirectories(out);
        try {
            for(String mode:List.of("filler-new","filler-existing","leader","operator","historical","frozen")) {
                boolean editable=Set.of("filler-new","filler-existing","leader").contains(mode);
                var material=JSONObject.of("reports",mode.equals("filler-new")?new JSONArray():JSONArray.of(JSONArray.of("WEEKLY","2026-01-04","99")),"report_files",mode.equals("filler-new")?new JSONArray():JSONArray.of(99),"major_expected",0,"major_closed",0,"major",new JSONArray(),"material_note",hostile);
                var data=values("task",values("taskId",901L,"rowRevision",0L),"taskInfo",values("orgName",hostile,"itemName","问题响应与例行报告","periodKey","2026-N06-RB-Q1","dueDate","2026-04-10","finalDeadline","2026-04-25"),"canSubmit",editable,"submitUnavailableReason",editable?"":"当前材料只读"+hostile,"rbCalendar",QcRbCalendar.quarter(2026,1).json(),"rbBusinessDate","2026-02-05","valuesJson",material.toJSONString(),"attachments",List.of(values("attId",99L,"fieldKey","report_files","fileName",hostile,"url","/qc/task/att/99")),"requestKey","rb-template-approved-request-key","uploadMaxSize","10MB");
                String html=engine.process("qc/rb/task",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",data)));
                check(mode+" actual page and includes render",html.contains("jquery.min.js")&&html.contains("qc/js/rb-reports.js")&&!html.contains("th:text=")&&!html.contains("[[${"));
                check(mode+" user text and script literals remain escaped",!html.contains(hostile)&&!html.contains("</script><img src=x")&&html.contains("&lt;script&gt;window.rbInjected=1"));
                check(mode+" submit and row actions follow real page capability",html.contains("id=\"rb-submit\"")==editable&&html.contains("id=\"rb-add\"")==editable);
                check(mode+" system denominator never becomes an editable input",!html.contains("id=\"rb-expected\"")&&!html.contains("name=\"expected_reports\"")&&html.contains("周报和月报逐件登记"));
                check(mode+" period and evidence UI receives safe typed calendar data",html.contains("RB_CALENDAR_V1")&&html.contains("report_files")&&html.contains("major_expected"));
                check(mode+" header renders a readable quarter and local dates instead of machine period keys",html.contains("2026年第1季｜正常截止 2026-04-10｜最终截止 2026-04-25")&&!html.contains("2026-N06-RB-Q1"));
                Files.writeString(out.resolve(mode+".html"),html);
            }
            String old=engine.process("qc/rb/baseline",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",values("notice","旧基数已退出"+hostile))));
            check("retired baseline route is an escaped read-only explanation without policy controls",old.contains("系统按季度周数")&&!old.contains("id=\"rb-save\"")&&!old.contains("$.ajax")&&!old.contains(hostile));Files.writeString(out.resolve("baseline-retired.html"),old);
        } finally {Files.writeString(out.resolve("results.json"),JSONObject.of("checks",checks,"databaseWrites",false,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));}
        System.out.println("SUMMARY "+checks.size()+" approved RB template checks passed across seven modes; no database/browser");
    }
}
