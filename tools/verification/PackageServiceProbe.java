import java.nio.file.*;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.apache.shiro.util.ThreadContext;
import org.springframework.boot.SpringApplication;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.service.*;
import com.ruoyi.RuoYiApplication;

/** Real Spring/MySQL package integration. It needs six package tables and an EMPTY V2 area.
 * Fixtures are committed so a failed PUBLIC package transaction must actually roll back earlier
 * child writes. Finally deletes only IDs created by this process, never pre-existing business rows.
 * Reviewed-record protection uses an explicitly seeded own locked-record fixture, not a claim
 * that this probe executes the already separately tested review pipeline. */
public class PackageServiceProbe extends CatalogServiceProbe {
 static QcPackageService packages;
 static QcAnnualPackageService annualPackages;
 static long leader,reviewer,orgB,fillerB;
 static boolean guarded,cleaned;
 static String beforeScores;
 static final Map<String,Long> baseline=new LinkedHashMap<>();
 static final List<Long> batchIds=new ArrayList<>(),annualPackageIds=new ArrayList<>();
 static final Map<Long,JSONObject> material=new HashMap<>();
 static final String[] NEW_TABLES={"qc_it_package_batch","qc_it_package_member","qc_it_package_request",
  "qc_it_annual_package","qc_it_annual_package_member","qc_it_annual_package_request"};
 static SpringTemplateEngine templates;
 static Object fallback(Class<?> type){if(!type.isPrimitive())return null;if(type==boolean.class)return false;if(type==long.class)return 0L;if(type==char.class)return '\0';return 0;}
 @SuppressWarnings("unchecked") static <T>T servletStub(Class<T> type,Map<String,Object> attributes,Map<String,Object> methods){
  return (T)java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},(proxy,method,args)->{
   switch(method.getName()){case "getAttribute":return attributes.get(args[0]);case "getAttributeNames":return Collections.enumeration(attributes.keySet());case "setAttribute":attributes.put((String)args[0],args[1]);return null;case "removeAttribute":attributes.remove(args[0]);return null;case "encodeURL":case "encodeRedirectURL":return args[0];case "toString":return "PackageServiceRenderTransport";}
   return methods.containsKey(method.getName())?methods.get(method.getName()):fallback(method.getReturnType());});
 }
 static JSONObject renderServiceModel(Map<String,Object> data,String template,String variable,String scenario)throws Exception {
  if(templates==null){templates=new SpringTemplateEngine();int order=1;for(String module:List.of("report-it","ruoyi-admin")){var resolver=new FileTemplateResolver();resolver.setPrefix(Path.of(module,"src/main/resources/templates").toAbsolutePath()+"/");resolver.setSuffix(".html");resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");resolver.setCacheable(false);resolver.setCheckExistence(true);resolver.setOrder(order++);templates.addTemplateResolver(resolver);}}
  var servlet=servletStub(ServletContext.class,new HashMap<>(),Map.of("getContextPath",""));var session=servletStub(HttpSession.class,new HashMap<>(),Map.of("getServletContext",servlet));
  var methods=new HashMap<String,Object>();methods.put("getContextPath","");methods.put("getRequestURI","/qc/package/fill/1");methods.put("getServletPath","/qc/package/fill/1");methods.put("getScheme","http");methods.put("getServerName","127.0.0.1");methods.put("getServerPort",8089);methods.put("getMethod","GET");methods.put("getServletContext",servlet);methods.put("getSession",session);methods.put("getParameterMap",Map.of());methods.put("getLocale",Locale.SIMPLIFIED_CHINESE);
  var request=servletStub(HttpServletRequest.class,new HashMap<>(),methods);var response=servletStub(HttpServletResponse.class,new HashMap<>(),Map.of());var app=JakartaServletWebApplication.buildApplication(servlet);
  String html=templates.process(template,new WebContext(app.buildExchange(request,response),Locale.SIMPLIFIED_CHINESE,Map.of("data",data)));
  var match=java.util.regex.Pattern.compile("window\\."+variable+" = (\\{[^\\r\\n]+\\});").matcher(html);if(!match.find()||html.contains("[[${"))throw new AssertionError("Actual service model not rendered: "+scenario);
  Path out=Path.of(".local/package-service-render");Files.createDirectories(out);Files.writeString(out.resolve(scenario+".html"),html);return JSON.parseObject(match.group(1));
 }
 static long value(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
 static List<Long> roster(long anchor){return ((List<Map<String,Object>>)packages.open(anchor).get("members")).stream()
  .map(row->((com.ca.report.it.domain.QcTask)row.get("task")).getTaskId()).toList();}
 static List<Map<String,Object>> body(List<Long> ids){var rows=new ArrayList<Map<String,Object>>();for(long id:ids)rows.add(new HashMap<>(Map.of("taskId",id,"rowRevision",revision(id),"valuesJson",material.get(id).toJSONString())));return rows;}
 static List<Map<String,Object>> withdrawBody(List<Long> ids){var rows=new ArrayList<Map<String,Object>>();for(long id:ids)rows.add(new HashMap<>(Map.of("taskId",id,"rowRevision",revision(id),"subId",number("select max(sub_id) from qc_it_submission where task_id=?",id))));return rows;}
 static long count(List<Long> ids){long n=0;for(long id:ids)n+=number("select count(*) from qc_it_submission where task_id=?",id);return n;}
 static String fingerprint(List<Long> ids){var rows=new JSONArray();for(long id:ids)rows.add(db.queryForList("select task_id,row_revision,status from qc_it_task where task_id=?",id));for(long id:ids)rows.add(db.queryForList("select sub_id,status,withdrawn_by,withdrawn_time from qc_it_submission where task_id=? order by sub_id",id));return rows.toJSONString();}
 static void addMaterial(long id,String code)throws Exception {
  user(filler);JSONObject form=catalog.form(code).getJSONObject("formJson");var v=values(code,id);
  for(Object raw:form.getJSONArray("fields")){var f=(JSONObject)raw;if(Set.of("photo","file").contains(f.getString("type"))){v.put(f.getString("key"),JSONArray.of(proof(id,f.getString("key"))));break;}}
  if("LZDG".equals(code)){v.put("hr_notice_at","2026-04-15 09:00");v.put("it_completed_at","2026-04-15 10:00");}material.put(id,v);
 }
 static long fixture(String code,String variant,LocalDate due)throws Exception {
  long id=configured(code,"合并包自有验证-"+code+"-"+variant,due,variant);addMaterial(id,code);return id;
 }
 static Map<String,Object> operation(Long record,Long revision,String values,String opKey){var result=new LinkedHashMap<String,Object>();result.put("recordId",record);result.put("recordRevision",revision);result.put("valuesJson",values);result.put("operationKey",opKey);return result;}
 static Map<String,Object> annualMember(long anchor,List<Map<String,Object>> operations){return new HashMap<>(Map.of("collectionTaskId",anchor,"rowRevision",revision(anchor),"records",operations));}
 static List<Map<String,Object>> annualBody(long a,long b,List<Map<String,Object>> ao,List<Map<String,Object>> bo){return new ArrayList<>(List.of(annualMember(a,ao),annualMember(b,bo)));}

 static void ordinary()throws Exception {
  at("2026-05-05T04:00:00Z");var due=LocalDate.of(YEAR,6,10);List<Long> ids=new ArrayList<>();
  var setup=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));setup.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
  setup.executeWithoutResult(status->{try{for(String code:List.of("JFHP","CJXJ","FWQY"))ids.add(fixture(code,"DEFAULT",due));
   batchIds.add(packages.registerBatch("P3","机房物理巡检包",org,YEAR,"2026-P3-PROBE",ids));}catch(Exception e){throw new RuntimeException(e);}});
  long anchor=ids.get(0),last=ids.get(2),batch=batchIds.get(0);user(filler);
  check("PK01 server registers a complete formal roster and exposes three independent child forms",()->roster(anchor).equals(ids)&&Boolean.TRUE.equals(packages.open(anchor).get("canSubmit")));
  check("PK01T actual ordinary service model renders and exposes unambiguous Shanghai dates",()->{var model=renderServiceModel(packages.open(anchor),"qc/package/fill","packageData","ordinary-before-submit");var batchView=model.getJSONObject("batch");return batchView.get("finalEndAt") instanceof String&&batchView.getString("finalEndAt").endsWith("+08:00")&&batchView.getString("normalDueDate").matches("2026-06-10(?:T.*)?")&&model.getJSONArray("members").size()==3;});
  check("PK02 same schedule registration is idempotent",()->packages.registerBatch("P3","机房物理巡检包",org,YEAR,"2026-P3-PROBE",ids)==batch);
  check("PK03 ordinary API refuses annual P2 and incomplete package members",()->denied(()->{packages.registerBatch("P2","not periodic",org,YEAR,"2026-P2-X",ids);return true;})&&denied(()->{packages.registerBatch("P3","missing item",org,YEAR,"2026-P3-MISSING",ids.subList(0,2));return true;}));
  user(fillerB);check("PK04 another institution cannot read or submit the package",()->denied(()->{packages.open(anchor);return true;})&&denied(()->{packages.submit(anchor,key(),body(ids));return true;}));
  user(admin);check("PK05 operator can inspect but cannot submit or withdraw",()->packages.open(anchor)!=null&&!Boolean.TRUE.equals(packages.open(anchor).get("canSubmit"))&&denied(()->{packages.submit(anchor,key(),body(ids));return true;}));
  user(reviewer);check("PK06 dedicated reviewer cannot enter an institutional package workspace",()->denied(()->{packages.open(anchor);return true;}));user(filler);
  check("PK07 omitted and duplicate members are refused without material",()->denied(()->{packages.submit(anchor,key(),body(ids.subList(0,2)));return true;})&&denied(()->{var duplicate=body(ids);duplicate.add(duplicate.get(0));packages.submit(anchor,key(),duplicate);return true;})&&count(ids)==0);
  var invalid=body(ids);var v=JSON.parseObject((String)invalid.get(2).get("valuesJson"));v.put("fw_records",JSONArray.of(999999999999L));invalid.get(2).put("valuesJson",v.toJSONString());String empty=fingerprint(ids);
  check("PK08 failure in the last child rolls back earlier real submissions revisions and receipt",()->denied(()->{packages.submit(anchor,key(),invalid);return true;})&&count(ids)==0&&empty.equals(fingerprint(ids))&&number("select count(*) from qc_it_package_request where batch_id=?",batch)==0);
  String firstKey=key();var firstBody=body(ids);var first=packages.submit(anchor,firstKey,firstBody);
  check("PK09 one public call creates three independent v1 child submissions and one receipt",()->((List<?>)first.get("results")).size()==3&&count(ids)==3&&number("select count(*) from qc_it_package_request where batch_id=?",batch)==1&&number("select count(*) from qc_it_task_freeze")==0&&beforeScores.equals(scores()));
  check("PK09T submitted domain objects and JDBC receipt dates render in the actual ordinary template",()->{var model=renderServiceModel(packages.open(anchor),"qc/package/fill","packageData","ordinary-with-history");var history=model.getJSONArray("history");return history.size()==1&&history.getJSONObject(0).get("createdAt") instanceof String&&history.getJSONObject(0).getString("createdAt").endsWith("+08:00")&&model.getJSONArray("members").getJSONObject(0).getJSONObject("submission").getLongValue("subId")>0;});
  check("PK10 exact network retry replays despite old revision without duplicate versions",()->Boolean.TRUE.equals(packages.submit(anchor,firstKey,firstBody).get("replayed"))&&count(ids)==3);
  check("PK11 same key cannot be reused for changed values or another action",()->denied(()->{var changed=body(ids);packages.submit(anchor,firstKey,changed);return true;})&&denied(()->{packages.withdraw(anchor,firstKey,withdrawBody(ids));return true;}));
  packages.submit(anchor,key(),body(ids));check("PK12 window permits whole-package direct resubmission and retains all old material versions",()->count(ids)==6&&Boolean.TRUE.equals(packages.open(anchor).get("canWithdraw")));
  var concurrentBody=body(ids);var raced=race(filler,()->{packages.submit(anchor,key(),concurrentBody);return true;},filler,()->{packages.submit(anchor,key(),concurrentBody);return true;});
  check("PK13 concurrent identical-revision package writers allow one complete winner only",()->Collections.frequency(raced,"OK")==1&&Collections.frequency(raced,"DENIED")==1&&count(ids)==9);
  var brokenWithdraw=withdrawBody(ids);brokenWithdraw.get(2).put("subId",999999999999L);String beforeWithdraw=fingerprint(ids);
  check("PK14 failure in last withdrawal rolls back earlier child withdrawals",()->denied(()->{packages.withdraw(anchor,key(),brokenWithdraw);return true;})&&beforeWithdraw.equals(fingerprint(ids)));
  String withdrawKey=key();var withdrawal=withdrawBody(ids);packages.withdraw(anchor,withdrawKey,withdrawal);String withdrawn=fingerprint(ids);
  check("PK15 atomic withdrawal and identical replay preserve history and do not repeat revisions",()->Boolean.TRUE.equals(packages.withdraw(anchor,withdrawKey,withdrawal).get("replayed"))&&withdrawn.equals(fingerprint(ids))&&count(ids)==9);
  submissions.submit(anchor,material.get(anchor).toJSONString(),key(),revision(anchor));
  check("PK16 original single-task submission remains usable and mixed group cannot withdraw as one",()->count(ids)==10&&Boolean.TRUE.equals(packages.open(anchor).get("canSubmit"))&&!Boolean.TRUE.equals(packages.open(anchor).get("canWithdraw")));
  db.update("update qc_it_task set assignee_id=null,row_revision=row_revision+1 where task_id=?",last);clear();
  check("PK17 current assignment splits display and old client roster cannot submit stale siblings",()->roster(anchor).equals(ids.subList(0,2))&&denied(()->{packages.submit(anchor,key(),body(ids));return true;}));
  long unchanged=revision(last);packages.submit(anchor,key(),body(ids.subList(0,2)));
  check("PK18 exact current partial-assignee group submits atomically without touching unassigned member",()->revision(last)==unchanged&&count(ids)==12);
  user(leader);check("PK19 leader sees unassigned group read-only until an assignee is selected",()->!Boolean.TRUE.equals(packages.open(last).get("canSubmit")));user(filler);
  var latestBody=body(ids.subList(0,2));String finalKey=key();packages.submit(anchor,finalKey,latestBody);at("2026-06-11T04:00:00Z");
  check("PK20 cutoff rejects new writes but exact acknowledged request can still replay",()->denied(()->{packages.submit(anchor,key(),body(ids.subList(0,2)));return true;})&&Boolean.TRUE.equals(packages.submit(anchor,finalKey,latestBody).get("replayed")));

  // Same item is deliberately present twice with different real variants and child period keys.
  at("2026-05-05T04:00:00Z");List<Long> p4=new ArrayList<>();
  setup.executeWithoutResult(status->{try{p4.add(fixture("PLDC","DEFAULT",due));p4.add(fixture("DWTG","QUARTER",due));p4.add(fixture("DWTG","ANNUAL_AUDIT",due));p4.add(fixture("QXQD","QUARTER",due));p4.add(fixture("QXQD","ANNUAL_PUBLICITY",due));
   batchIds.add(packages.registerBatch("P4","数据变更与审计包",org,YEAR,"2026-P4-PROBE",p4));}catch(Exception e){throw new RuntimeException(e);}});
  check("PK21 package identity permits distinct audit variants of the same item without task or item deduplication",()->roster(p4.get(0)).size()==5&&p4.stream().map(id->text("select period_key from qc_it_task where task_id=?",id)).distinct().count()==5);
 }

 static void annualPackage()throws Exception {
  at("2026-05-05T04:00:00Z");List<Long> anchors=new ArrayList<>();var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
  tx.executeWithoutResult(status->{try{for(String code:List.of("ZHLC","LZDG"))anchors.add(fixture(code,"FINAL",LocalDate.of(YEAR,11,3)));
   annualPackageIds.add(annualPackages.registerCollection(org,YEAR,"2026-P2-PROBE",anchors));}catch(Exception e){throw new RuntimeException(e);}});
  long a=anchors.get(0),b=anchors.get(1),packageId=annualPackageIds.get(0);user(filler);
  check("PK22 P2 groups two real annual anchors without creating fake records or ordinary package submissions",()->((List<?>)annualPackages.open(a).get("members")).size()==2&&number("select count(*) from qc_it_annual_record where collection_task_id in (?,?)",a,b)==0&&Boolean.TRUE.equals(annualPackages.open(a).get("canWrite")));
  check("PK23 identical annual grouping registration returns its stable identity",()->annualPackages.registerCollection(org,YEAR,"2026-P2-PROBE",anchors)==packageId);
  var invalid=JSON.parseObject(material.get(b).toJSONString());invalid.put("lzd_hr",JSONArray.of(999999999999L));String before=fingerprint(anchors);
  var failing=annualBody(a,b,List.of(operation(null,null,material.get(a).toJSONString(),key())),List.of(operation(null,null,invalid.toJSONString(),key())));
  check("PK24 annual second-record failure rolls back first real case event version revisions and receipt",()->denied(()->{annualPackages.save(a,key(),failing);return true;})&&before.equals(fingerprint(anchors))&&count(anchors)==0&&number("select count(*) from qc_it_annual_record where collection_task_id in (?,?)",a,b)==0&&number("select count(*) from qc_it_annual_package_request where package_id=?",packageId)==0);
  String request=key(),opA=key(),opB=key();var first=annualBody(a,b,List.of(operation(null,null,material.get(a).toJSONString(),opA)),List.of(operation(null,null,material.get(b).toJSONString(),opB)));
  var saved=annualPackages.save(a,request,first);var outputs=(List<Map<String,Object>>)saved.get("results");long ar=value(outputs.get(0),"recordId"),br=value(outputs.get(1),"recordId");
  check("PK25 P2 persists exactly two actual cases and one package receipt without grading",()->number("select count(*) from qc_it_annual_record where collection_task_id in (?,?)",a,b)==2&&count(anchors)==2&&beforeScores.equals(scores())&&outputs.size()==2);
  check("PK25T actual annual service records and submission dates render without JavaTime bean serialization",()->{var model=renderServiceModel(annualPackages.open(a),"qc/package/annual","annualPackageData","annual-with-real-records");var records=model.getJSONArray("members").getJSONObject(0).getJSONArray("records");return records.size()==1&&records.getJSONObject(0).get("submittedTime") instanceof String&&records.getJSONObject(0).getString("submittedTime").endsWith("+08:00");});
  check("PK26 annual package exact retry returns existing cases without adding quota count",()->Boolean.TRUE.equals(annualPackages.save(a,request,first).get("replayed"))&&count(anchors)==2);
  var repeated=annualBody(a,b,List.of(operation(null,null,material.get(a).toJSONString(),opA)),List.of());
  check("PK27 changing parent request cannot duplicate a previously acknowledged operation",()->denied(()->{annualPackages.save(a,key(),repeated);return true;})&&count(anchors)==2);
  check("PK28 empty package and omitted annual member are rejected",()->denied(()->{annualPackages.save(a,key(),annualBody(a,b,List.of(),List.of()));return true;})&&denied(()->{annualPackages.save(a,key(),List.of(annualMember(a,List.of(operation(null,null,material.get(a).toJSONString(),key())))));return true;}));
  long old=number("select record_revision from qc_it_annual_record where record_id=?",ar);String operation=key();
  var edited=annualBody(a,b,List.of(operation(ar,old,material.get(a).toJSONString(),operation)),List.of());annualPackages.save(a,key(),edited);
  check("PK29 edited real case increments only its version and stale record revision cannot be bypassed by a new parent key",()->number("select record_revision from qc_it_annual_record where record_id=?",ar)==old+1&&number("select count(*) from qc_it_annual_record where collection_task_id=?",a)==1&&denied(()->{annualPackages.save(a,key(),annualBody(a,b,List.of(operation(ar,old,material.get(a).toJSONString(),key())),List.of()));return true;}));
  long lockedSub=number("select latest_sub_id from qc_it_annual_record where record_id=?",br);db.update("update qc_it_annual_record set locked_sub_id=?,locked_at=? where record_id=?",lockedSub,java.sql.Timestamp.from(Instant.parse("2026-05-05T04:00:00Z")),br);clear();String beforeLocked=fingerprint(anchors);
  var lockedBody=annualBody(a,b,List.of(operation(null,null,material.get(a).toJSONString(),key())),List.of(operation(br,number("select record_revision from qc_it_annual_record where record_id=?",br),material.get(b).toJSONString(),key())));
  check("PK30 explicitly seeded archived-record fixture rejects edits and rolls back earlier new cases",()->denied(()->{annualPackages.save(a,key(),lockedBody);return true;})&&beforeLocked.equals(fingerprint(anchors))&&number("select latest_sub_id from qc_it_annual_record where record_id=?",br)==lockedSub);
  user(fillerB);check("PK31 other institution cannot access or save annual package",()->denied(()->{annualPackages.open(a);return true;})&&denied(()->{annualPackages.save(a,key(),first);return true;}));user(filler);
  db.update("update qc_it_task set assignee_id=null,row_revision=row_revision+1 where task_id=?",b);clear();
  check("PK32 annual assignment changes split workspace and stale full-roster request is refused",()->((List<?>)annualPackages.open(a).get("members")).size()==1&&denied(()->{annualPackages.save(a,key(),annualBody(a,b,List.of(operation(null,null,material.get(a).toJSONString(),key())),List.of()));return true;}));
  annualPackages.save(a,key(),List.of(annualMember(a,List.of(operation(null,null,material.get(a).toJSONString(),key())))));
  var single=annual.saveRecord(a,null,material.get(a).toJSONString(),key(),revision(a),null);long singleRecord=value(single,"recordId");annual.withdrawRecord(a,singleRecord,value(single,"recordRevision"));
  check("PK33 existing single-record save and withdrawal remain compatible with grouped saves",()->number("select withdrawn from qc_it_annual_record where record_id=?",singleRecord)==1&&number("select count(*) from qc_it_annual_record where collection_task_id=?",a)==3&&beforeScores.equals(scores()));
 }

 static void cleanup() {
  if(!guarded)return;
  for(long id:ownTasks)if(number("select count(*) from qc_it_task_freeze where task_id=?",id)!=0)throw new IllegalStateException("Unexpected scanner froze own fixture; retain for inspection: "+id);
  var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.executeWithoutResult(status->{
   var ownSampleBatches=new HashSet<Long>();
   for(long t:ownTasks){ownSampleBatches.addAll(db.queryForList("select batch_id from qc_it_sample_member where task_id=?",Long.class,t));db.update("delete from qc_it_sample_member where task_id=?",t);}
   for(long batch:ownSampleBatches){if(number("select count(*) from qc_it_sample_member where batch_id=?",batch)!=0||number("select count(*) from qc_it_sample_review_task where batch_id=?",batch)!=0)throw new IllegalStateException("External sampling member appeared; retain cohort "+batch);db.update("delete from qc_it_sample_batch where batch_id=? and status='OPEN'",batch);}
   for(long id:annualPackageIds){db.update("delete from qc_it_annual_package_request where package_id=?",id);db.update("delete from qc_it_annual_package_member where package_id=?",id);db.update("delete from qc_it_annual_package where package_id=?",id);}
   for(long id:batchIds){db.update("delete from qc_it_package_request where batch_id=?",id);db.update("delete from qc_it_package_member where batch_id=?",id);db.update("delete from qc_it_package_batch where batch_id=?",id);}
   for(long t:ownTasks){db.update("delete e from qc_it_annual_record_event e join qc_it_annual_record r on r.record_id=e.record_id where r.collection_task_id=?",t);db.update("delete from qc_it_annual_record where collection_task_id=?",t);db.update("delete from qc_it_annual_collection where collection_task_id=?",t);db.update("delete from qc_it_workflow_task where task_id=?",t);}
   for(long t:ownTasks){db.update("delete a from qc_it_submission_attachment a join qc_it_submission s on s.sub_id=a.sub_id where s.task_id=?",t);db.update("delete from qc_it_attachment where task_id=?",t);db.update("delete from qc_it_submission where task_id=?",t);db.update("delete from qc_it_task where task_id=?",t);}
   if(number("select count(*) from qc_it_workflow_task where assessment_year=?",YEAR)==0&&number("select count(*) from qc_it_year_expected_task where assessment_year=?",YEAR)==0&&number("select count(*) from qc_it_year_result where assessment_year=?",YEAR)==0)db.update("delete from qc_it_workflow_year where assessment_year=? and manifest_sealed_at is null and score_frozen_at is null",YEAR);
  });cleaned=true;
 }
 public static void main(String[] args)throws Exception {
  Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";Throwable primary=null;
  String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
  try {
   context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
   db=new org.springframework.jdbc.core.JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
   for(String table:NEW_TABLES)if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing package data, refuse committed fixtures: "+table);
   for(String table:List.of("qc_it_workflow_task","qc_it_task_freeze","qc_it_annual_collection","qc_it_annual_record","qc_it_sample_batch","qc_it_sample_review_task"))if(number("select count(*) from "+table)!=0)throw new IllegalStateException("V2 area not empty; refuse global-clock fixtures: "+table);
   if(number("select count(*) from qc_it_workflow_year where assessment_year=?",YEAR)!=0)throw new IllegalStateException("Existing fixture year control");guarded=true;
   org=number("select org_id from qc_it_org where org_code='CA011'");orgB=number("select org_id from qc_it_org where org_code='CA012'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");fillerB=number("select user_id from sys_user where login_name='verify_b_filler'");
   leader=number("select user_id from sys_user where login_name='verify_a_leader'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");reviewer=number("select user_id from sys_user where login_name='qc_local_reviewer'");
   submissions=context.getBean(IQcSubmissionService.class);workflow=context.getBean(QcWorkflowService.class);catalog=context.getBean(QcRuleCatalogService.class);annual=context.getBean(QcAnnualMaterialService.class);packages=context.getBean(QcPackageService.class);annualPackages=context.getBean(QcAnnualPackageService.class);
   clock(workflow);clock(annual);clock(packages);clock(annualPackages);clock(context.getBean(QcYearService.class));catalog.installForms();
   for(String table:List.of("qc_it_task","qc_it_submission","qc_it_attachment","qc_it_submission_attachment","qc_it_score_detail","sys_user","sys_user_role"))baseline.put(table,number("select count(*) from "+table));beforeScores=scores();
   ordinary();annualPackage();
  }catch(Exception|Error error){primary=error;throw error;}
  finally {
   try {cleanup();if(cleaned)check("PK34 only own committed fixtures are removed and all business baselines preserved",()->{for(var entry:baseline.entrySet())if(number("select count(*) from "+entry.getKey())!=entry.getValue())return false;for(String table:NEW_TABLES)if(number("select count(*) from "+table)!=0)return false;return beforeScores.equals(scores())&&number("select count(*) from qc_it_workflow_task")==0&&number("select count(*) from qc_it_annual_record")==0;});}
   catch(Exception|Error cleanupError){if(primary!=null)primary.addSuppressed(cleanupError);else throw cleanupError;}
   finally {for(var c:clocks)c.field().set(c.target(),c.original());for(Path file:ownFiles)Files.deleteIfExists(file);
    Files.writeString(root.resolve(".local/package-service-results-20261205.json"),JSONObject.of("checks",results,"ownCommittedFixturesRemoved",cleaned,"ownTaskIds",ownTasks,"physicalFilesRemoved",ownFiles.stream().noneMatch(Files::exists),"reviewedProtectionFixture","explicit own locked-record state; full reviewer pipeline covered in annual material/catalog probes","scope","formal ordinary package + P2 annual case atomicity, exact replay, revision concurrency, role/assignment and single-submit compatibility; no browser acceptance or real schedule activation").toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();}
  }
  System.out.println("SUMMARY "+results.size()+" package service checks passed; own committed fixtures cleaned");
 }
}
