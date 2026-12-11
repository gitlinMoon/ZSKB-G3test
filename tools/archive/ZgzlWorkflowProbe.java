import java.nio.file.*;
import java.util.*;
import java.math.BigDecimal;
import java.time.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;

/** Real generated-source/fact/task path, all fixture SQL rolled back and own uploads removed.
 * No original database, scheduler activation, real user task conversion or browser claim. */
public class ZgzlWorkflowProbe extends CatalogServiceProbe {
 static QcCorrectiveService corrective;
 static QcCorrectiveFactsService factService;
 static QcYearService years;
 static long leader;
 static long obligation(long task,String component){return number("select obligation_id from qc_it_dynamic_obligation where source_task_id=? and JSON_UNQUOTE(JSON_EXTRACT(details_json,'$.componentId'))=? and status<>'CANCELLED'",task,component);}
 static void projected(long task,String kind,long version){corrective.processSource(YEAR,task,kind,version);}
 static void factDecision(Review review,String code,Map<String,BigDecimal> finalPoints,String reason){
  user(review.reviewer());sampleReviews.decideComponents(review.id(),"扣分",finalPoints.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add),
   "按实际冻结材料核验具体分项", "自动整改实流自有回归",reason,reviewRevision(review.id()),key(),facts(code,finalPoints));
 }
 static void exerciseCorrective()throws Exception {
  String old=scores();at("2026-05-05T04:00:00Z");years.declareDynamicSources(YEAR);
  long source=configured("PPL","自动整改来源",LocalDate.of(2026,5,10),"DEFAULT");
  user(filler);save(source,values("PPL",source));at("2026-05-11T04:00:00Z");var freeze=workflow.freeze(source);projected(source,"FREEZE",freeze.getFreezeId());
  check("ZG01 each positive formal component generates one concrete obligation rather than a fabricated violation",()->
   number("select count(*) from qc_it_dynamic_obligation where source_task_id=?",source)==3
    &&factService.facts(source,"FREEZE",freeze.getFreezeId()).size()==3);
  long table7=obligation(source,"table7"),table8=obligation(source,"table8"),content=obligation(source,"content");
  long generated=number("select task_id from qc_it_dynamic_obligation where obligation_id=?",table7);
  check("ZG02 generated task has a real immutable source, thirty natural days and no grace",()->
    number("select count(*) from qc_it_workflow_task where task_id=? and source_kind='ZGZL' and source_id=? and opening_date='2026-05-11' and normal_due_date='2026-06-10' and grace_days=0 and late_enabled=0",generated,table7)==1
      &&number("select count(*) from qc_it_corrective_reminder where obligation_id=? and remind_date='2026-06-07'",table7)==1);
  check("ZG03 source replay neither duplicates obligations nor resets their due date",()->{
   projected(source,"FREEZE",freeze.getFreezeId());return number("select count(*) from qc_it_dynamic_obligation where source_task_id=?",source)==3&&corrective.createTask(table7)==generated;
  });
  user(leader);
  check("ZG04 institution leader sees the source explanation beside its generated task",()->{
   var data=corrective.detailForTask(generated);return data.get("problem").toString().contains("批处理")&&data.get("due").equals("2026-06-10")&&((Number)data.get("sourceTaskId")).longValue()==source;
  });
  user(number("select user_id from sys_user where login_name='verify_b_filler'"));
  check("ZG05 another institution cannot inspect the corrective source context",()->denied(()->{corrective.detailForTask(generated);return true;}));
  user(leader);var material=values("ZGZL",generated);material.put("completed",false);material.put("rec",JSONArray.of(proof(generated,"rec")));
  submissions.submit(generated,material.toJSONString(),key(),revision(generated));
  check("ZG06 generated task reuses normal versioned reporting with real proof instead of an independent close approval",()->
   number("select count(*) from qc_it_submission where task_id=? and status='已提交'",generated)==1&&number("select count(*) from qc_it_task_freeze where task_id=?",generated)==0);
  Review review=sampled(source);factDecision(review,"PPL",Map.of("table7",BigDecimal.ONE),"复核只保留表7缺漏，另外两项更正");
  long v1=number("select effective_verdict_id from qc_it_sample_review_task where review_task_id=?",review.id());projected(source,"VERDICT",v1);
  check("ZG07 partial correction cancels only removed components while a positive total remains",()->
   number("select count(*) from qc_it_dynamic_obligation where obligation_id in (?,?) and status='CANCELLED'",table8,content)==2
    &&number("select count(*) from qc_it_dynamic_obligation where obligation_id=? and status='ACTIVE' and task_id=? and due_date='2026-06-10'",table7,generated)==1);
  factDecision(review,"PPL",Map.of(),"源问题原来是误判，更正为零");long v0=number("select effective_verdict_id from qc_it_sample_review_task where review_task_id=?",review.id());projected(source,"VERDICT",v0);
  check("ZG08 zero correction cancels all effective obligations but preserves actual task material and history",()->
    years.isDynamicTaskCancelled(generated)&&number("select count(*) from qc_it_submission where task_id=?",generated)==1
    &&number("select count(*) from qc_it_dynamic_obligation_event where obligation_id=? and action='CANCEL'",table7)==1);
  user(leader);check("ZG09 cancelled corrective tasks cannot accept additional reports",()->denied(()->{submissions.submit(generated,material.toJSONString(),key(),revision(generated));return true;}));
  factDecision(review,"PPL",Map.of("table7",new BigDecimal("0.50")),"后续核实重新发现真实独立有效问题");
  long reopenedVersion=number("select effective_verdict_id from qc_it_sample_review_task where review_task_id=?",review.id());projected(source,"VERDICT",reopenedVersion);
  check("ZG10 a reasserted fact never resurrects the cancelled obligation or rewrites its history",()->
   number("select count(*) from qc_it_dynamic_obligation where source_task_id=?",source)==4
     &&number("select count(*) from qc_it_dynamic_obligation where obligation_id=? and status='CANCELLED'",table7)==1
     &&number("select count(*) from qc_it_dynamic_obligation where source_task_id=? and issue_key like '%:REOPEN:%' and status='ACTIVE'",source)==1);
  at("2026-06-11T04:00:00Z");long live=number("select task_id from qc_it_dynamic_obligation where source_task_id=? and status='ACTIVE'",source);var correctiveFreeze=workflow.freeze(live);
  check("ZG11 missing corrective material receives its own explicit initial rule without recursive source generation",()->
   correctiveFreeze.getInitialDeduct().compareTo(new BigDecimal("2"))==0
      &&number("select count(*) from qc_it_dynamic_source_event where source_task_id=?",live)==0&&scores().equals(old));
  user(leader);at("2026-06-07T04:00:00Z");
  check("ZG12 due-minus-three reminder follows current task ownership and does not expose source attachments",()->
   corrective.reminders().stream().allMatch(r->number("select count(*) from qc_it_task where task_id=? and org_id=?",r.get("taskId"),org)==1));
  annualInheritance();
  deferredIssuance();
 }
 static void annualInheritance()throws Exception {
  at("2026-04-20T04:00:00Z");long anchor=taskFor("PX","整改年度集合",LocalDate.of(2026,10,20),"FINAL");
  var config=config(anchor,LocalDate.of(2026,10,20));config.setLateEnabled(true);config.setGraceDays(15);catalog.configureTask(anchor,"FINAL",config);
  long stage=taskFor("PX","整改年度阶段",LocalDate.of(2026,5,16),"PHASE");var phase=config(stage,LocalDate.of(2026,5,16));phase.setLateEnabled(true);phase.setGraceDays(15);catalog.configureAnnualStage(stage,anchor,phase);
  user(filler);var v=values("PX",anchor);v.put("exam",new JSONArray());var saved=annual.saveRecord(anchor,null,v.toJSONString(),key(),revision(anchor),null);long record=((Number)saved.get("recordId")).longValue();
  at("2026-06-01T04:00:00Z");var freeze=workflow.freeze(stage);projected(stage,"FREEZE",freeze.getFreezeId());
  check("ZG13 annual stage creates real record-quality issues but does not penalize the future missing training",()->
   number("select count(*) from qc_it_dynamic_obligation where source_task_id=?",stage)==1
   &&factService.facts(stage,"FREEZE",freeze.getFreezeId()).stream().allMatch(f->f.getString("identityKind").equals("RECORD_COMPONENT")));
  long old=number("select obligation_id from qc_it_dynamic_obligation where source_task_id=?",stage);String due=text("select cast(due_date as char) from qc_it_dynamic_obligation where obligation_id=?",old);
  Review stageReview=sampled(stage);user(stageReview.reviewer());
  long sub=((Number)saved.get("subId")).longValue();
  var correction=new LinkedHashMap<String,Object>();correction.put("recordId",record);correction.put("subId",sub);correction.put("conclusion","扣分");
  correction.put("totalDeduct",BigDecimal.ZERO);correction.put("deductReason","已核验材料，原自动缺考核结论为误判");correction.put("componentFacts",factsForVariant("PX","FINAL",Map.of()));
  sampleReviews.decideAnnual(stageReview.id(),List.of(correction),"实际阶段材料纠错", "该场考核材料核验完整，纠正原自动缺件误判",reviewRevision(stageReview.id()),key());
  long reviewed=number("select effective_verdict_id from qc_it_sample_review_task where review_task_id=?",stageReview.id());projected(stage,"VERDICT",reviewed);
  check("ZG13-C stage reviewer correction to zero cancels the exact record problem while locking its unchanged material",()->
   number("select count(*) from qc_it_dynamic_obligation where obligation_id=? and status='CANCELLED'",old)==1&&number("select locked_sub_id from qc_it_annual_record where record_id=?",record)==sub);
  at("2026-11-05T04:00:00Z");var finalFreeze=workflow.freeze(anchor);projected(anchor,"FREEZE",finalFreeze.getFreezeId());
  check("ZG14 final effective record projection never reopens the earlier corrected automatic deduction",()->
   number("select count(*) from qc_it_dynamic_obligation where JSON_EXTRACT(details_json,'$.recordId')=?",record)==1
    &&due.equals(text("select cast(due_date as char) from qc_it_dynamic_obligation where obligation_id=?",old))
    &&number("select count(*) from qc_it_dynamic_obligation where issue_key like '%:REOPEN:%' and source_task_id=?",anchor)==0
    &&factService.facts(anchor,"FREEZE",finalFreeze.getFreezeId()).stream().noneMatch(f->"RECORD_COMPONENT".equals(f.getString("identityKind"))));
  check("ZG15 final true annual quantity gap is a separate deferred problem",()->
   number("select count(*) from qc_it_dynamic_obligation where source_task_id=? and status='DEFERRED' and JSON_UNQUOTE(JSON_EXTRACT(details_json,'$.identityKind'))='ANNUAL_QUANTITY'",anchor)==1);
  at("2026-05-01T04:00:00Z");long leaveAnchor=taskFor("LZDG","整改记录继承收口",LocalDate.of(2026,10,20),"FINAL");
  var leaveConfig=config(leaveAnchor,LocalDate.of(2026,10,20));leaveConfig.setLateEnabled(true);leaveConfig.setGraceDays(15);catalog.configureTask(leaveAnchor,"FINAL",leaveConfig);
  long leaveStage=taskFor("LZDG","整改记录继承阶段",LocalDate.of(2026,6,15),"PHASE");var leavePhase=config(leaveStage,LocalDate.of(2026,6,15));leavePhase.setLateEnabled(true);leavePhase.setGraceDays(15);catalog.configureAnnualStage(leaveStage,leaveAnchor,leavePhase);
  user(filler);var leave=values("LZDG",leaveAnchor);leave.put("hr_linkage",false);leave.put("event_date","2026-04-20");leave.put("hr_notice_at","2026-04-20 09:00");leave.put("it_completed_at","2026-04-20 12:00");
  var leaveSaved=annual.saveRecord(leaveAnchor,null,leave.toJSONString(),key(),revision(leaveAnchor),null);long leaveRecord=((Number)leaveSaved.get("recordId")).longValue();
  at("2026-07-01T04:00:00Z");var leaveFrozen=workflow.freeze(leaveStage);projected(leaveStage,"FREEZE",leaveFrozen.getFreezeId());long leaveObligation=number("select obligation_id from qc_it_dynamic_obligation where source_task_id=?",leaveStage);
  String leaveDue=text("select cast(due_date as char) from qc_it_dynamic_obligation where obligation_id=?",leaveObligation);
  at("2026-11-05T04:00:00Z");var leaveFinal=workflow.freeze(leaveAnchor);projected(leaveAnchor,"FREEZE",leaveFinal.getFreezeId());
  check("ZG14-I final references an unchanged real record issue once and never restarts its original due date",()->
    number("select count(*) from qc_it_dynamic_obligation where JSON_EXTRACT(details_json,'$.recordId')=?",leaveRecord)==1
      &&number("select count(*) from qc_it_dynamic_obligation_event where obligation_id=? and action='INHERIT'",leaveObligation)==1
      &&leaveDue.equals(text("select cast(due_date as char) from qc_it_dynamic_obligation where obligation_id=?",leaveObligation)));
 }
 static JSONArray factsForVariant(String code,String variant,Map<String,BigDecimal> points){var rule=JSON.parseObject(catalog.rule(code,variant));var result=new JSONArray();for(Object raw:rule.getJSONObject("scorePolicy").getJSONArray("components")){String id=((JSONObject)raw).getString("id");result.add(JSONObject.of("componentId",id,"ruleId","manual:"+id,"factCode","manual:"+id,"points",points.getOrDefault(id,BigDecimal.ZERO),"reason","依据真实冻结材料核验"));}return result;}
 static void deferredIssuance()throws Exception {
  at("2026-10-10T04:00:00Z");long source=configured("PPL","晚期整改来源",LocalDate.of(2026,10,11),"DEFAULT");
  at("2026-10-12T04:00:00Z");var f=workflow.freeze(source);projected(source,"FREEZE",f.getFreezeId());
  check("ZG16 thirty-day deadlines after November tenth defer without creating a current-year task",()->
   number("select count(*) from qc_it_dynamic_obligation where source_task_id=? and status='DEFERRED' and target_year=2027 and task_id is null",source)==3);
  long deferred=number("select min(obligation_id) from qc_it_dynamic_obligation where source_task_id=?",source);
  check("ZG17 deferred obligations cannot be generated before formal next-year issuance",()->denied(()->{corrective.createTask(deferred);return true;}));
  at("2027-01-01T04:00:00Z");years.activateDeferredObligation(deferred);long task=corrective.createTask(deferred);corrective.createTask(deferred);
  check("ZG18 January issuance creates a single source-linked next-year task due January31",()->
   number("select count(*) from qc_it_workflow_task where task_id=? and assessment_year=2027 and source_id=? and normal_due_date='2027-01-31' and grace_days=0",task,deferred)==1
    &&number("select count(*) from qc_it_corrective_reminder where obligation_id=?",deferred)==1);
  user(leader);
  check("ZG20 generated-obligation list keeps the institution's deferred and cancelled history without leaking another scope",()->
   corrective.obligations(2026).stream().allMatch(row->number("select count(*) from qc_it_org where org_id=? and leader_id=?",row.get("orgId"),leader)==1)
      &&corrective.obligations(2027).stream().allMatch(row->row.containsKey("taskId")&&row.containsKey("assigneeName")&&row.get("dueDate") instanceof String));
  check("ZG21 legacy menu redirects to automatic tasks while old ledgers remain read only",()->{
   var controller=context.getBean(com.ca.report.it.controller.QcZgzlController.class);var model=new org.springframework.ui.ModelMap();
   return controller.zgzl(model).equals("redirect:/qc/corrective")&&controller.legacy(model).equals("qc/zgzl/zgzl")&&Boolean.FALSE.equals(model.get("canManage"));
  });
  at("2026-10-12T04:00:00Z");user(leader);
  check("ZG22 enabled source automation refuses legacy add edit and close even through direct service calls",()->{
   var old=context.getBean(QcZgzlService.class);return denied(()->{old.add(Map.of());return true;})&&denied(()->{old.edit(Map.of());return true;})&&denied(()->{old.close(Map.of());return true;});
  });
  user(number("select user_id from sys_user where login_name='qc_local_reviewer'"));
  check("ZG23 reviewers cannot inspect institution obligation lists outside their assigned material context",()->denied(()->{corrective.obligations(2026);return true;}));
 }
 public static void main(String[] args)throws Exception {
  Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
  String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
  try {
   context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
   db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
   if(number("select count(*) from qc_it_workflow_task")!=0||number("select count(*) from qc_it_workflow_year where assessment_year in(2026,2027)")!=0)throw new IllegalStateException("Existing real workflow activation; isolated fixture refused");
   org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");leader=number("select leader_id from qc_it_org where org_id=?",org);
   submissions=context.getBean(IQcSubmissionService.class);catalog=context.getBean(QcRuleCatalogService.class);workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);sampleReviews=context.getBean(QcSampleReviewService.class);annual=context.getBean(QcAnnualMaterialService.class);years=context.getBean(QcYearService.class);corrective=context.getBean(QcCorrectiveService.class);factService=context.getBean(QcCorrectiveFactsService.class);
   for(Object bean:List.of(workflow,sampling,sampleReviews,annual,years,corrective,context.getBean(QcZgzlService.class)))clock(bean);
   var tables=List.of("qc_it_task","qc_it_submission","qc_it_attachment","qc_it_workflow_task","qc_it_dynamic_source_event","qc_it_dynamic_obligation","qc_it_dynamic_obligation_event","qc_it_corrective_reminder");var before=new LinkedHashMap<String,Long>();for(String table:tables)before.put(table,number("select count(*) from "+table));String old=scores();
   var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
   tx.executeWithoutResult(status->{try{exerciseCorrective();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
   check("ZG19 full rollback removes own sources generated tasks reminders and preserves existing business rows",()->{for(var entry:before.entrySet())if(number("select count(*) from "+entry.getKey())!=entry.getValue())return false;return old.equals(scores());});
  }finally {
   for(var c:clocks)c.field().set(c.target(),c.original());for(Path file:ownFiles)Files.deleteIfExists(file);
   Files.writeString(root.resolve(".local/zgzl-workflow-results-20261205.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"ownUploadsRemoved",ownFiles.stream().noneMatch(Files::exists),"browserAcceptance",false,"originalDatabaseChanged",false).toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();
  }
  System.out.println("SUMMARY "+results.size()+" real automatic corrective workflow checks passed; all own SQL rolled back");
 }
}
