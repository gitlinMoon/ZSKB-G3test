import java.nio.file.*;
import java.util.*;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.*;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import com.alibaba.fastjson2.*;

/** Actual RB candidate form, standard includes and hostile-text escaping. No DB or policy activation. */
public class RbTemplateProbe extends FillTemplateRenderProbe {
 static final List<Map<String,Object>> checks=new ArrayList<>();
 static void check(String name,boolean passed){if(!passed)throw new AssertionError(name);checks.add(Map.of("check",name,"passed",true));System.out.println("PASS "+name);}
 public static void main(String[] args)throws Exception {
  var root=Path.of("").toAbsolutePath();var engine=new SpringTemplateEngine();int order=1;
  for(String module:List.of("report-it","ruoyi-admin")){var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates")+"/");resolver.setSuffix(".html");resolver.setCharacterEncoding("UTF-8");resolver.setTemplateMode("HTML");resolver.setCheckExistence(true);resolver.setOrder(order++);engine.addTemplateResolver(resolver);}
  var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
  var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/rb/baseline","getServletPath","/qc/rb/baseline","getScheme","http","getServerName","127.0.0.1","getServerPort",8090,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());var app=JakartaServletWebApplication.buildApplication(servlet);
  String hostile="<script>window.rbInjected=1</script><img src=x onerror=bad()>";var row=values("taskId",901L,"orgName",hostile,"periodLabel","2026年第一批","batch","第一批","status","待填报","dueDate","2026-06-30","expectedReports",0);
  var selected=values("taskId",901L,"orgName",hostile,"periodLabel","2026年第一批");var baseline=values("rowRevision",3,"expectedReports",0,"updatedAt","2026-05-05T12:00:00+08:00");
  var history=List.of(values("rowRevision",3,"beforeExpected",10,"expectedReports",0,"actorId",12,"acceptedAt","2026-05-05T12:00:00+08:00","reason",hostile),values("rowRevision",1,"beforeExpected",null,"expectedReports",10,"actorId",12,"acceptedAt","2026-05-04T12:00:00+08:00","reason","首次核对"));
  Path out=root.resolve(".local/rb-template-render");Files.createDirectories(out);
  try{for(String mode:List.of("leader-new","leader-existing","operator","filler","closed","empty")){
   boolean edit=mode.startsWith("leader");var data=values("tasks",mode.equals("empty")?List.of():List.of(row),"selected",mode.equals("empty")?null:selected,"baseline",mode.equals("leader-new")||mode.equals("empty")?null:baseline,"history",mode.equals("leader-new")||mode.equals("empty")?List.of():history,"canEdit",edit,"unavailableReason","本页只读或任务已截止","businessDate","2026-05-05");
   String html=engine.process("qc/rb/baseline",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",data)));
   check(mode+" resolves actual RB template and standard includes",html.contains("jquery.min.js")&&!html.contains("[[${")&&!html.contains("th:inline="));
   check(mode+" writable fields follow server authority",html.contains("id=\"rb-save\"")==edit&&html.contains("id=\"rb-baseline-form\"")==edit);
   check(mode+" clearly states scoring is paused and exposes no policy switch",html.contains("RB评分口径尚未确认")&&!html.contains("name=\"policy\"")&&!html.contains("ZERO_RATE"));
   check(mode+" hostile organization and audit strings stay escaped",!html.contains(hostile)&&!html.contains("<script>window.rbInjected=1</script>")&&(mode.equals("empty")||html.contains("&lt;script&gt;")));
   if(mode.equals("leader-existing"))check("zero expected reports stays visible rather than rendering blank",html.contains("value=\"0\"")&&html.contains("版本：3"));
   Files.writeString(out.resolve(mode+".html"),html);
  }}finally{Files.writeString(out.resolve("results.json"),JSONObject.of("checks",checks,"databaseWrites",false,"scoringEnabled",false,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));}
  System.out.println("SUMMARY "+checks.size()+" RB candidate template checks passed across six modes; scoring paused");
 }
}
