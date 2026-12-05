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

/** Real package source template/includes with fixture transport and real versioned form schemas.
 * No database, browser, upload or task activation is involved. */
public class PackageTemplateProbe extends FillTemplateRenderProbe {
    static final String HOSTILE="<script>window.packageInjected=1</script> \" <img src=x onerror=bad()>";
    static final List<Map<String,Object>> checks=new ArrayList<>();
    static void check(String name,boolean passed){if(!passed)throw new AssertionError(name);checks.add(Map.of("check",name,"passed",true));System.out.println("PASS "+name);}
    static boolean control(String html,String id){return Pattern.compile("\\bid=([\"'])"+id+"\\1").matcher(html).find();}
    static Map<String,Object> member(JSONObject definition,int index,boolean submitted){
        long task=910+index;var schema=definition.getJSONObject("formJson");var values=new JSONObject();var attachments=new ArrayList<Map<String,Object>>();
        int file=0;
        for(Object raw:schema.getJSONArray("fields")){
            var f=(JSONObject)raw;String key=f.getString("key");Object value=switch(f.getString("type")){
                case "boolean"->false;case "number"->0;case "text","textarea"->HOSTILE;case "date"->"2026-03-01";
                case "select"->f.getJSONArray("options").getString(0);case "table"->new JSONArray();
                case "file","photo"->JSONArray.of(710+file++);default->throw new IllegalStateException("Unsupported real schema");};
            values.put(key,value);if(Set.of("file","photo").contains(f.getString("type")))attachments.add(Map.of("attId",710+file-1,"fieldKey",key,"fileName",HOSTILE+".pdf","url","/qc/task/att/"+(710+file-1)));
        }
        return values("task",Map.of("taskId",task,"rowRevision",3,"itemName",definition.getString("name")),
            "taskInfo",Map.of("orgName","回归机构"+HOSTILE,"itemName",definition.getString("name")),
            "formJson",schema.toJSONString(),"valuesJson",values.toJSONString(),"uploadMaxSize","10MB","attachments",attachments,
            "canSubmit",true,"forceReadOnly",false,"submission",submitted?Map.of("subId",task+1000,"versionNo",2,"status","已提交"):null);
    }
    static Map<String,Object> annualMember(JSONObject definition,int index,String mode){
        var original=member(definition,index,false);long task=1010+index;boolean writable=!mode.equals("P2-readonly");
        List<Map<String,Object>> records=new ArrayList<>();
        if(!mode.equals("P2-empty"))for(int i=0;i<2;i++)records.add(values("recordId",8110+index*10+i,"recordRevision",2,"subId",9110+index*10+i,
            "formJson",original.get("formJson"),"valuesJson",original.get("valuesJson"),"attachments",original.get("attachments"),
            "locked",i==0||mode.equals("P2-all-locked"),"canEdit",writable&&i==1&&!mode.equals("P2-all-locked"),"pendingReview",false,"withdrawn",false));
        return values("task",Map.of("taskId",task,"rowRevision",5,"itemName",definition.getString("name"),"itemCode",definition.getString("code"),"orgName","回归机构"+HOSTILE),
            "collection",Map.of("requiredCount",5),"canWrite",writable,"formJson",original.get("formJson"),"records",records,
            "declaration",Map.of("types",List.of("新增"),"note",HOSTILE,"revision",2),"writeUnavailableReason",writable?"":"年度最终提交已结束",
            "assessmentCoverageStart","2025-11-01","assessmentCoverageEnd","2026-10-31");
    }
    public static void main(String[] args)throws Exception{
        var root=Path.of("").toAbsolutePath();var engine=new SpringTemplateEngine();int order=1;
        for(String module:List.of("report-it","ruoyi-admin")){
            var resolver=new FileTemplateResolver();resolver.setPrefix(root.resolve(module+"/src/main/resources/templates").toString()+"/");resolver.setSuffix(".html");resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");resolver.setCacheable(false);resolver.setCheckExistence(true);resolver.setOrder(order++);engine.addTemplateResolver(resolver);
        }
        var servlet=stub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));var session=stub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
        var request=stub(HttpServletRequest.class,new HashMap<>(),values("getContextPath","","getRequestURI","/qc/package/fill/910","getServletPath","/qc/package/fill/910","getScheme","http","getServerName","127.0.0.1","getServerPort",8089,"getMethod","GET","getServletContext",servlet,"getSession",session,"getParameterMap",Map.of(),"getLocale",Locale.SIMPLIFIED_CHINESE));
        var response=stub(HttpServletResponse.class,new HashMap<>(),Map.of());var app=JakartaServletWebApplication.buildApplication(servlet);
        var forms=JSON.parseObject(Files.readString(root.resolve("report-it/src/main/resources/qc/catalog/2026/forms.json"))).getJSONArray("forms");
        var items=JSON.parseObject(Files.readString(root.resolve("report-it/src/main/resources/qc/catalog/2026/items.json"))).getJSONArray("items");
        Map<String,JSONObject> byCode=new HashMap<>();for(Object raw:forms){var form=(JSONObject)raw;byCode.put(form.getString("code"),form);}
        Path output=root.resolve(".local/package-template-render");Files.createDirectories(output);
        try{
            for(String mode:List.of("P1-editable","P3-editable","P4-editable","P5-editable","P1-submitted","P1-readonly","P1-partial-assignee")){
                String code=mode.substring(0,2);boolean readOnly=mode.endsWith("readonly"),submitted=mode.endsWith("submitted");var members=new ArrayList<Map<String,Object>>();
                for(Object raw:items){var item=(JSONObject)raw;var schedule=item.getJSONObject("schedule");if("BATCH".equals(item.getString("mode"))&&"FORM".equals(item.getString("channel"))&&!"PAUSED".equals(item.getString("scoringStatus"))&&schedule!=null&&code.equals(schedule.getString("packageCode")))members.add(member(byCode.get(item.getString("code")),members.size(),submitted));}
                if(mode.endsWith("partial-assignee"))members=new ArrayList<>(members.subList(0,1));
                if(members.isEmpty())throw new IllegalStateException("No real package fixture "+code);
                var data=values("batch",Map.of("batchId",51,"packageCode",code,"packageName","测试合并包"+HOSTILE,"periodKey","2026-Q1","normalDueDate","2026-04-10","finalEndAt","2026-04-26T00:00:00+08:00"),
                    "anchorTaskId",910,"assigneeName","填写人"+HOSTILE,"periodLabel","2026第一批","requestKey","package-template-request-20261205","canSubmit",!readOnly,"canWithdraw",submitted,"submitUnavailableReason",readOnly?"最终提交窗口已结束":"","members",members);
                String html=engine.process("qc/package/fill",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",data)));
                check(mode+" resolves actual template and standard includes",html.contains("jquery.min.js")&&!html.contains("[[${")&&!html.contains("th:inline="));
                var match=Pattern.compile("window.packageData = (\\{[^\\r\\n]+\\});").matcher(html);if(!match.find())throw new AssertionError("No serialized package model");
                var serialized=JSON.parseObject(match.group(1));
                check(mode+" server-selected membership survives without adding unrelated tasks",serialized.getJSONArray("members").size()==members.size()&&serialized.getLongValue("anchorTaskId")==910);
                check(mode+" submit and withdrawal controls follow authoritative permissions",control(html,"packageSubmit")==!readOnly&&control(html,"packageWithdraw")==submitted);
                check(mode+" renderer precedes package actions",html.indexOf("/qc/js/package-fields.js")>0&&html.indexOf("/qc/js/package-fields.js")<html.indexOf("/qc/js/package-fill.js"));
                check(mode+" hostile material cannot terminate the serialized script",!html.contains("<script>window.packageInjected=1</script>")&&serialized.getString("assigneeName").contains(HOSTILE));
                check(mode+" real V3 form and immutable child revision remain separate",serialized.getJSONArray("members").stream().allMatch(v->{var m=(JSONObject)v;return m.getJSONObject("task").getLongValue("rowRevision")==3&&JSON.parseObject(m.getString("formJson")).getString("validationProfile").equals("V3");}));
                check(mode+" page explains atomicity history and truthful evidence",html.contains("任一事项提交失败时，本次全部不提交")&&html.contains("历史版本保留")&&html.contains("请如实提报"));
                Files.writeString(output.resolve(mode+".html"),html);
            }
            for(String mode:List.of("P2-editable","P2-readonly","P2-empty","P2-partial-assignee","P2-all-locked")){
                boolean writable=!mode.equals("P2-readonly");var members=new ArrayList<Map<String,Object>>();
                for(String code:mode.equals("P2-partial-assignee")?List.of("ZHLC"):List.of("ZHLC","LZDG"))members.add(annualMember(byCode.get(code),members.size(),mode));
                var data=values("batch",Map.of("batchId",62,"packageCode","P2","packageName","年度账号权限包"+HOSTILE,"assessmentYear",2026),
                    "anchorTaskId",1010,"requestKey","annual-template-request-20261205","canWrite",writable,"members",members,"assigneeName",HOSTILE,
                    "writeUnavailableReason",writable?"":"年度材料仅供查看");
                String html=engine.process("qc/package/annual",new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",data)));
                check(mode+" resolves annual package template and real includes",html.contains("jquery.min.js")&&!html.contains("[[${")&&!html.contains("th:inline="));
                var match=Pattern.compile("window.annualPackageData = (\\{[^\\r\\n]+\\});").matcher(html);if(!match.find())throw new AssertionError("No serialized annual model");var serialized=JSON.parseObject(match.group(1));
                check(mode+" current assignee anchors remain exact",serialized.getJSONArray("members").size()==members.size()&&serialized.getLongValue("anchorTaskId")==1010);
                check(mode+" save visibility respects annual permissions and exposes no whole withdrawal",control(html,"annualPackageSave")==writable&&!control(html,"packageWithdraw"));
                check(mode+" shared fields load before annual combination actions",html.indexOf("/qc/js/package-fields.js")>0&&html.indexOf("/qc/js/package-fields.js")<html.indexOf("/qc/js/package-annual.js"));
                check(mode+" hostile annual metadata stays safely serialized",!html.contains("<script>window.packageInjected=1</script>")&&serialized.getString("assigneeName").equals(HOSTILE));
                check(mode+" independent case snapshots and parent revisions remain intact",serialized.getJSONArray("members").stream().allMatch(v->{var m=(JSONObject)v;return m.getJSONObject("task").getLongValue("rowRevision")==5&&m.getJSONArray("records").size()==(mode.equals("P2-empty")?0:2)&&JSON.parseObject(m.getString("formJson")).getString("validationProfile").equals("V3");}));
                check(mode+" page explains immutable reviewed cases without repeating histories",html.contains("任一案例保存失败时，本次全部不保存")&&html.contains("主动编辑后纳入本次保存")&&html.contains("已复核定档的案例材料不能撤回或替换"));
                Files.writeString(output.resolve(mode+".html"),html);
            }
        }finally{Files.writeString(output.resolve("results.json"),JSON.toJSONString(Map.of("checks",checks,"modes",12,"databaseWrites",false,"browserAcceptance",false)));}
        System.out.println("SUMMARY "+checks.size()+" actual package Thymeleaf checks across 12 modes passed; no DB/browser writes");
    }
}
