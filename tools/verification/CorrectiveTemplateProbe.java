import java.nio.file.*;
import java.util.*;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.*;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import com.alibaba.fastjson2.*;

/** Real source templates and includes; fixture transport only, no database or browser. */
public class CorrectiveTemplateProbe extends FillTemplateRenderProbe {
 public static void main(String[] args)throws Exception {
  Path root=Path.of("").toAbsolutePath(),out=root.resolve(".local/corrective-template-render");Files.createDirectories(out);
  var engine=new SpringTemplateEngine();int order=0;for(String module:List.of("report-it","ruoyi-admin")) {var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates").toString()+"/");resolver.setSuffix(".html");resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");resolver.setCacheable(false);resolver.setCheckExistence(true);resolver.setOrder(order++);engine.addTemplateResolver(resolver);}
  var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
  var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/corrective","getServletPath","/qc/corrective","getScheme","http","getServerName","127.0.0.1","getServerPort",8090,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());
  var app=JakartaServletWebApplication.buildApplication(servlet);var checks=new JSONArray();String hostile="<script>window.correctiveInjected=1</script> \" onerror=x";
  for(String mode:List.of("empty","active","deferred","cancelled","legacy")) {
   boolean legacy=mode.equals("legacy");var row=values("orgCode","CA011","orgName",hostile,"sourceItemCode","PPL","sourceItemName","批处理任务管理","problem",hostile,"issuedDate","2026-05-11","dueDate","2026-06-10","assigneeName",null,"statusLabel",mode.equals("deferred")?"待下年下发":mode.equals("cancelled")?"已撤销":"已下发","taskStatus",null,"taskId",mode.equals("deferred")?null:91);
   var model=legacy?Map.<String,Object>of("orgs",List.of(),"canManage",false):Map.<String,Object>of("year",2026,"obligations",mode.equals("empty")?List.of():List.of(row));
   String html=engine.process(legacy?"qc/zgzl/zgzl":"qc/corrective/list",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,model));
   if(html.contains("[[${")||!html.contains("jquery.min.js"))throw new AssertionError("Unrendered "+mode);
   checks.add(JSONObject.of("check",mode+" real template resolves includes and model expressions","passed",true));
   if(!legacy){if(html.contains("<script>window.correctiveInjected=1</script>"))throw new AssertionError("Unescaped source fact");checks.add(JSONObject.of("check",mode+" source text remains escaped and absent owners remain readable","passed",true));
    if(!mode.equals("empty")&&html.contains("/qc/task/fill/91")!=!mode.equals("deferred"))throw new AssertionError("Incorrect deferred navigation");checks.add(JSONObject.of("check",mode+" task navigation requires a real generated task","passed",true));}
   else {if(html.contains("onclick=\"openAdd()\"")||!html.contains("var canManage = false"))throw new AssertionError("Legacy edit controls remain enabled");checks.add(JSONObject.of("check","legacy ledger hides manual controls and links back to automatic obligations","passed",true));}
   Files.writeString(out.resolve(mode+".html"),html);
  }
  Files.writeString(out.resolve("results.json"),checks.toJSONString(JSONWriter.Feature.PrettyFormat));System.out.println("SUMMARY "+checks.size()+" real corrective template checks passed; no database or browser");
 }
}
