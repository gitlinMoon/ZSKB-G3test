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

/** Real disposal templates and includes, without a browser/database. Values are hostile text fixtures. */
public class SjxhTemplateProbe extends FillTemplateRenderProbe {
 static final String HOSTILE="<script>window.sjxhInjected=1</script><img src=x onerror=bad()>";
 static final List<Map<String,Object>> checks=new ArrayList<>();
 static void check(String name,boolean pass){if(!pass)throw new AssertionError(name);checks.add(Map.of("check",name,"passed",true));System.out.println("PASS "+name);}
 public static void main(String[] args)throws Exception {
  var root=Path.of("").toAbsolutePath();var engine=new SpringTemplateEngine();int order=1;
  for(String module:List.of("report-it","ruoyi-admin")){var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates")+"/");resolver.setSuffix(".html");resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");resolver.setCheckExistence(true);resolver.setCacheable(false);resolver.setOrder(order++);engine.addTemplateResolver(resolver);}
  var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
  var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/sjxh","getServletPath","/qc/sjxh","getScheme","http","getServerName","127.0.0.1","getServerPort",8090,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());var app=JakartaServletWebApplication.buildApplication(servlet);var output=root.resolve(".local/sjxh-template-render");Files.createDirectories(output);
  var org=Map.of("orgId",11,"orgCode","CA011","orgName",HOSTILE);var record=values("eventId",10,"versionId",20,"revision",1,"rowRevision",1,"occurredOn","2026-03-01","acceptedAt","2026-03-05T12:00:00+08:00","values",Map.of("time","2026-03-01","way","物理销毁","executor",HOSTILE,"supervisor",HOSTILE,"material_note",HOSTILE),"attachments",List.of(Map.of("attachmentId",8,"url","/qc/sjxh/attachment/20/8?taskId=100","fileName",HOSTILE)),"canEdit",false,"locked",true,"action","SUBMIT","firstSubmittedAt","2026-03-02T09:00:00+08:00");
  try {
   for(String mode:List.of("editable","readonly","empty","no-org","check","history")) {
    var data=values("org",org,"canWrite",mode.equals("editable"),"records",mode.equals("empty")?List.of():List.of(record),"businessDate","2026-03-05","requestKey","template-only-request-key","monthlyChecks",List.of(values("taskId",100,"assessmentYear",2026,"submissionMonth","2026-03","eventCount",2,"normalDueDate","2026-03-31","status",HOSTILE)));
    var vars=values("data",mode.equals("no-org")?null:data,"orgs",List.of(org),"records",List.of(record),"taskId",100);
    String template="qc/sjxh/"+(mode.equals("check")||mode.equals("history")?mode:"index");String html=engine.process(template,new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,vars));
    check(mode+" resolves real templates and shared includes",html.contains("jquery.min.js")&&!html.contains("[[${")&&!html.contains("th:inline="));
    check(mode+" hostile metadata cannot become an executable element",!html.contains("<script>window.sjxhInjected=1</script>")&&!html.replaceAll("(?s)<script\\b[^>]*>.*?</script>","").contains("<img src=x onerror=bad()>"));
    if(!mode.equals("check")&&!mode.equals("history")&&!mode.equals("no-org")){check(mode+" monthly task links and no-lateness policy remain visible",html.contains("查看关联事件")&&html.contains("无上报按未发生")&&!html.contains("季度检查自动引用"));}
    if(mode.equals("check")){check("check displays immutable first submission and actual disposal dates for manual timeliness",html.contains("首次上报时间：2026-03-02")&&html.contains("本版本受理时间：2026-03-05")&&html.contains("不自动判断工作日"));}
    if(mode.equals("check")||mode.equals("history")){check(mode+" literal evidence and actor text remain visible",html.contains("&lt;script&gt;")&&html.contains("/qc/sjxh/attachment/20/8?taskId=100"));}
    else {check(mode+" write actions follow server permission",html.contains("id=\"sjxh-save\"")==mode.equals("editable"));var match=Pattern.compile("window.sjxhData=(.*?);").matcher(html);if(!match.find())throw new AssertionError("Missing serialized model");check(mode+" dynamic record metadata survives safe inline serialization",mode.equals("no-org")?match.group(1).equals("null"):JSON.parseObject(match.group(1)).getJSONObject("org").getString("orgName").equals(HOSTILE));}
    Files.writeString(output.resolve(mode+".html"),html);
   }
  }finally{Files.writeString(output.resolve("results.json"),JSON.toJSONString(JSONObject.of("checks",checks,"browserAcceptance",false,"databaseWrites",false),JSONWriter.Feature.PrettyFormat));}
  System.out.println("SUMMARY "+checks.size()+" real disposal template checks passed across six modes; no DB/browser");
 }
}
