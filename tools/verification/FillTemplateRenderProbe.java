import java.nio.file.*;
import java.lang.reflect.Proxy;
import java.util.*;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.*;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

/** Render the actual source template and its includes with the production Thymeleaf engine.
 * Servlet transport and business data are fixtures; no database, login or HTTP request is made. */
public class FillTemplateRenderProbe {
    static Object fallback(Class<?> type) {
        if(!type.isPrimitive())return null;
        if(type==boolean.class)return false;
        if(type==long.class)return 0L;
        if(type==char.class)return '\0';
        return 0;
    }
    @SuppressWarnings("unchecked") static <T> T stub(Class<T> type,Map<String,Object> attributes,Map<String,Object> values) {
        return (T)Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},(proxy,method,args)-> {
            switch(method.getName()) {
                case "getAttribute": return attributes.get(args[0]);
                case "getAttributeNames": return Collections.enumeration(attributes.keySet());
                case "setAttribute": attributes.put((String)args[0],args[1]);return null;
                case "removeAttribute": attributes.remove(args[0]);return null;
                case "encodeURL": case "encodeRedirectURL": return args[0];
                case "toString": return "TemplateFixture";
            }
            return values.containsKey(method.getName())?values.get(method.getName()):fallback(method.getReturnType());
        });
    }
    static Map<String,Object> data(boolean submitted,boolean review,boolean correction) {
        var d=new HashMap<String,Object>();
        d.put("task",Map.of("taskId",92,"rowRevision",1,"status",submitted?"待复核":"待填报"));
        d.put("taskInfo",Map.of("orgName","模板回归机构","itemName","表格事项","periodKey","2026-Q1","dueDate","2026-12-20","packageName","季度巡检包","itemCode","ZHLC"));
        d.put("formJson","{\"fields\":[{\"key\":\"records\",\"type\":\"table\",\"columns\":[\"项目\",\"说明\"]}]}");
        d.put("valuesJson",submitted?"{\"records\":[[\"材料\",\"说明\"]]}":"{}");
        d.put("requestKey","fixture-request");d.put("uploadMaxSize","10MB");d.put("reviews",List.of());d.put("attachments",List.of());
        d.put("submission",submitted?Map.of("subId",123,"versionNo",1,"status","待复核"):null);
        d.put("earliestSubmissionTime",new Date(0));d.put("legacySnapshot",false);
        d.put("canSubmit",!submitted);d.put("forceReadOnly",submitted);d.put("submitUnavailableReason","");
        d.put("canReview",review&&!correction);d.put("canReturn",review&&!correction);d.put("canCorrect",correction);d.put("reviewUnavailableReason","");d.put("correctionRequestKey","fixture-correction");
        return d;
    }
    static Map<String,Object> values(Object... pairs) { var m=new HashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)m.put((String)pairs[i],pairs[i+1]);return m; }
    public static void main(String[] args)throws Exception {
        var root=Path.of("").toAbsolutePath();var engine=new SpringTemplateEngine();
        int order=1;
        for(String module:List.of("report-it","ruoyi-admin")) {
            var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates").toString()+"/");resolver.setSuffix(".html");resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");resolver.setCacheable(false);resolver.setCheckExistence(true);resolver.setOrder(order++);engine.addTemplateResolver(resolver);
        }
        var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));
        var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
        var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/task/fill/92","getServletPath","/qc/task/fill/92","getScheme","http","getServerName","127.0.0.1","getServerPort",8089,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));
        var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());
        var app=JakartaServletWebApplication.buildApplication(servlet);var results=new ArrayList<Map<String,Object>>();
        var output=root.resolve(".local/fill-template-render");Files.createDirectories(output);
        for(String scenario:List.of("editable","readonly","review","correction","v2editable","v2frozen")) {
            boolean submitted=!scenario.equals("editable")&&!scenario.equals("v2editable"),review=scenario.equals("review")||scenario.equals("correction");
            var material=data(submitted,review,scenario.equals("correction"));
            if(scenario.startsWith("v2")) {
                material.put("workflowVersion",2);
                material.put("taskInfo",Map.of("orgName","模板回归机构","itemName","表格事项","itemCode","ZHLC","periodKey","2026-Q1","dueDate","2026-12-10","finalDeadline","2026-12-25","workflowVersion",2));
                if(scenario.equals("v2frozen"))material.put("freeze",Map.of("initialDeduct",new java.math.BigDecimal("1.85")));
            }
            var variables=Map.<String,Object>of("data",material,"reviewMode",review,"overdueAllow",false);
            String html=engine.process("qc/task/fill",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,variables));
            if(!html.contains("window._taskId = 92")||html.contains("th:inline=")||html.contains("[[${"))throw new AssertionError("Unrendered template: "+scenario);
            var title=java.util.regex.Pattern.compile("var t = (\\{[^\\r\\n]+\\});").matcher(html);
            if(!title.find()||!"模板回归机构".equals(com.alibaba.fastjson2.JSON.parseObject(title.group(1)).getString("orgName")))throw new AssertionError("Task title data missing");
            if(!html.contains("请如实提报，会抽查证明材料。")||html.indexOf("请如实提报，会抽查证明材料。")>html.indexOf("id="+(char)34+"qcForm"))throw new AssertionError("Common declaration notice missing or misplaced");
            if(!html.contains("不足5例仍可提交，由管理员复核。"))throw new AssertionError("ZHLC sample notice missing");
            if(review&&!html.contains("id=\"returnTpl\""))throw new AssertionError("Review dialogs missing");
            if(scenario.startsWith("v2")&&!html.contains("窗口内不出分"))throw new AssertionError("V2 window notice missing");
            if(scenario.equals("v2frozen")&&(!html.contains("1.85")||!html.contains("本任务冻结初判扣分")))throw new AssertionError("V2 initial deduction missing");
            Files.writeString(output.resolve(scenario+".html"),html);
            results.add(Map.of("scenario",scenario,"passed",true));System.out.println("PASS full Thymeleaf render "+scenario);
        }
        Files.writeString(output.resolve("results.json"),com.alibaba.fastjson2.JSON.toJSONString(results));
        System.out.println("SUMMARY 6 full template scenarios passed; no database writes");
    }
}
