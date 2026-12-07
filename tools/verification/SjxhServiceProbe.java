import java.nio.file.*;
import java.math.BigDecimal;
import java.time.*;
import java.lang.reflect.*;
import java.io.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.aop.framework.Advised;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.service.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.util.*;

/** Real event/version/evidence/check/freeze/sample service integration, rollback-only fixtures.
 * Uses approved monthly first-submission grouping and no automatic working-day penalty. */
public class SjxhServiceProbe extends SubmissionVersionProbe {
 static QcSjxhService sjxh;static QcWorkflowService workflow;static QcSamplingService sampling;static QcRuleCatalogService catalog;
 static final List<Binding> clocks=new ArrayList<>();static final List<Path> files=new ArrayList<>();static final List<Long> createdTasks=new ArrayList<>();
 static final String[] TABLES={"qc_it_sjxh_org","qc_it_sjxh_event","qc_it_sjxh_version","qc_it_sjxh_request","qc_it_sjxh_check","qc_it_sjxh_snapshot","qc_it_sjxh_attachment","qc_it_sjxh_version_attachment","qc_it_sjxh_month","qc_it_sjxh_month_event"};
 static boolean rolledBack;static long reviewer,orgB;
 record Binding(Object target,Field field,Clock old){}
 static void bind(Object bean)throws Exception {while(bean instanceof Advised a)bean=a.getTargetSource().getTarget();var f=bean.getClass().getDeclaredField("clock");f.setAccessible(true);clocks.add(new Binding(bean,f,(Clock)f.get(bean)));}
 static void at(String day)throws Exception {for(var b:clocks)b.field().set(b.target(),Clock.fixed(LocalDate.parse(day).atTime(12,0).atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant(),ZoneOffset.UTC));}
 static long val(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
 static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
 static JSONObject values(String date,List<Long> ids){return JSONObject.of("time",date,"way","物理销毁","executor","执行人<script>literal</script>","supervisor","监督人","rec",new JSONArray(ids),"material_note","自有验证材料");}
 static long proof()throws Exception {
  byte[] payload="own-sjxh-evidence".getBytes(java.nio.charset.StandardCharsets.UTF_8);
  MultipartFile file=new MultipartFile(){public String getName(){return "file";}public String getOriginalFilename(){return "sjxh-proof.txt";}public String getContentType(){return "text/plain";}public boolean isEmpty(){return false;}public long getSize(){return payload.length;}public byte[] getBytes(){return payload;}public InputStream getInputStream(){return new ByteArrayInputStream(payload);}public void transferTo(File file)throws IOException{Files.write(file.toPath(),payload);}};
  var saved=sjxh.upload(org,file);long id=val(saved,"attachmentId");String path=text("select file_path from qc_it_sjxh_attachment where attachment_id=?",id);Path base=Path.of(com.ruoyi.common.config.RuoYiConfig.getProfile()).toAbsolutePath().normalize();Path target=base.resolve(path.substring(9)).normalize();if(!target.startsWith(base))throw new IllegalStateException("Unsafe own upload path");files.add(target);return id;
 }
 static void exercise()throws Exception {
  user(filler);at("2026-03-05");catalog.installForms();
  db.update("delete from qc_it_assignment where org_id=? and item_id=(select item_id from qc_it_item where code='SJXH')",org);
  db.update("insert into qc_it_assignment(org_id,item_id,assignee_id,assigner_id,update_time) select ?,item_id,?,?,now() from qc_it_item where code='SJXH'",org,filler,filler);clear();
  check("SX01 constant entry with no event creates no expected or missing month task",()->Boolean.TRUE.equals(sjxh.data(org).get("canWrite"))&&number("select count(*) from qc_it_sjxh_check")==0&&number("select count(*) from qc_it_sjxh_month")==0);
  long attachment=proof();String request=key();var original=values("2026-02-01",List.of(attachment));var first=sjxh.save(org,null,original.toJSONString(),request,null);long event=val(first,"eventId"),v1=val(first,"versionId"),task=val(first,"monthlyTaskId");
  check("SX02 a genuine first submission immediately creates exactly one current-month check and binding",()->number("select count(*) from qc_it_sjxh_month")==1&&number("select task_id from qc_it_sjxh_month_event where event_id=?",event)==task&&number("select count(*) from qc_it_task_freeze")==0&&"2026-03".equals(text("select submission_month from qc_it_sjxh_month where task_id=?",task)));
  check("SX03 the task has no grace period and uses the next month's first instant as its exclusive end",()->!workflow.window(task).getLateEnabled()&&workflow.window(task).getGraceDays()==0&&workflow.window(task).getFinalEndAt().toInstant().equals(LocalDate.of(2026,4,1).atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant())&&task==workflow.window(task).getSourceId());
  check("SX04 acknowledged retry creates no duplicate month task event or original proof",()->Boolean.TRUE.equals(sjxh.save(org,null,original.toJSONString(),request,null).get("replayed"))&&number("select count(*) from qc_it_sjxh_version")==1&&number("select count(*) from qc_it_sjxh_month")==1);
  var changed=values("2026-02-01",List.of(attachment));changed.put("material_note","更正说明");
  check("SX05 a reused request cannot replace different original event material",()->denied(()->{sjxh.save(org,null,changed.toJSONString(),request,null);return true;}));
  at("2026-03-06");var edited=sjxh.save(org,event,changed.toJSONString(),key(),0L);long v2=val(edited,"versionId");
  check("SX06 editing preserves first submission time while retaining independent versions and proof",()->sjxh.history(event).size()==2&&number("select count(*) from qc_it_sjxh_version_attachment where version_id in (?,?)",v1,v2)==2&&text("select cast(first_submitted_at as char) from qc_it_sjxh_month_event where event_id=?",event).startsWith("2026-03-05"));
  check("SX07 stale event versions cannot silently replace current evidence",()->denied(()->{sjxh.save(org,event,original.toJSONString(),key(),0L);return true;}));
  sjxh.withdraw(org,event,1L,key());check("SX08 withdrawal retains proof history and leaves the genuine month's task in place",()->number("select withdrawn from qc_it_sjxh_event where event_id=?",event)==1&&sjxh.history(event).size()==3&&((List<?>)sjxh.history(event).get(0).get("attachments")).size()==1&&number("select count(*) from qc_it_sjxh_month")==1);
  sjxh.save(org,event,original.toJSONString(),key(),2L);
  check("SX09 restoring before month-end reuses the same event month and task",()->number("select count(*) from qc_it_sjxh_event")==1&&number("select row_revision from qc_it_sjxh_event where event_id=?",event)==3&&number("select count(*) from qc_it_sjxh_month")==1);
  check("SX10 evidence cannot be reused as a different new event",()->denied(()->{sjxh.save(org,null,original.toJSONString(),key(),null);return true;}));
  check("SX11 future actual disposal dates are rejected",()->denied(()->{sjxh.save(org,null,values("2026-03-07",List.of()).toJSONString(),key(),null);return true;}));
  user(other);check("SX12 another filler cannot inspect event details or original proof",()->denied(()->{sjxh.data(org);return true;})&&denied(()->{sjxh.resolveAttachment(v1,attachment,null);return true;}));
  user(admin);check("SX13 operators can inspect but cannot submit or withdraw institution material",()->Boolean.FALSE.equals(sjxh.data(org).get("canWrite"))&&denied(()->{sjxh.save(org,null,original.toJSONString(),key(),null);return true;}));
  user(reviewer);check("SX14 dedicated reviewers cannot inspect the unrestricted event entry",()->denied(()->{sjxh.data(org);return true;}));user(filler);
  db.update("update qc_it_assignment set assignee_id=? where org_id=? and item_id=(select item_id from qc_it_item where code='SJXH')",other,org);clear();user(other);
  check("SX14A a new item assignee sees neither old events nor month tasks still assigned to the previous filler",()->((List<?>)sjxh.data(org).get("records")).isEmpty()&&((List<?>)sjxh.data(org).get("monthlyChecks")).isEmpty()&&number("select assignee_id from qc_it_task where task_id=?",task)==filler);
  check("SX14B taking over the item cannot expose old event history or direct original proof",()->denied(()->{sjxh.history(event);return true;})&&denied(()->{sjxh.resolveAttachment(v1,attachment,null);return true;})&&denied(()->{sjxh.resolveAttachment(v1,attachment,task);return true;}));
  check("SX14C a new item assignee cannot edit withdraw or append into another filler's actual monthly task",()->denied(()->{sjxh.save(org,event,original.toJSONString(),key(),3L);return true;})&&denied(()->{sjxh.withdraw(org,event,3L,key());return true;})&&denied(()->{sjxh.save(org,null,values("2026-03-03",List.of()).toJSONString(),key(),null);return true;})&&number("select count(*) from qc_it_sjxh_event")==1);
  user(filler);check("SX14D actual old task ownership still authorizes its history proof and material after an item-level handover",()->sjxh.history(event).size()==4&&sjxh.resolveAttachment(v1,attachment,null).get("absolutePath")!=null&&sjxh.material(task).size()==1);
  db.update("update qc_it_assignment set assignee_id=? where org_id=? and item_id=(select item_id from qc_it_item where code='SJXH')",filler,org);clear();user(filler);
  var missing=sjxh.save(org,null,values("2026-03-02",List.of()).toJSONString(),key(),null);long missingEvent=val(missing,"eventId");
  check("SX15 subsequent same-month records join the existing task and may honestly lack proof",()->val(missing,"monthlyTaskId")==task&&number("select count(*) from qc_it_sjxh_month")==1&&number("select count(*) from qc_it_sjxh_month_event where task_id=?",task)==2);
  check("SX16 material view before freezing exposes current records without creating a false submission",()->sjxh.material(task).size()==2&&number("select count(*) from qc_it_submission where task_id=?",task)==0&&denied(()->{sjxh.prepare(task);return true;}));
  var withdrawn=sjxh.save(org,null,values("2026-03-03",List.of()).toJSONString(),key(),null);sjxh.withdraw(org,val(withdrawn,"eventId"),0L,key());
  at("2026-04-01");
  check("SX17 cutoff locks old month records before the background worker has frozen them",()->denied(()->{sjxh.withdraw(org,event,3L,key());return true;})&&denied(()->{sjxh.save(org,missingEvent,values("2026-03-02",List.of()).toJSONString(),key(),0L);return true;}));
  var frozen=workflow.freeze(task);
  check("SX18 month freeze includes the exact two effective event versions and excludes withdrawn records",()->frozen.getFrozenSubId()!=null&&number("select count(*) from qc_it_sjxh_snapshot where task_id=?",task)==2&&JSON.parseObject(frozen.getValuesSnapshotJson()).getIntValue("event_count")==2);
  check("SX19 an old disposal date is not automatically penalized as five-working-day late; actual missing proof alone costs0.50",()->frozen.getInitialDeduct().compareTo(new BigDecimal("0.50"))==0&&JSON.parseObject(frozen.getInitialDetailJson()).getJSONArray("facts").stream().anyMatch(raw->((JSONObject)raw).getString("factCode").startsWith("event:"+missingEvent+":")));
  check("SX20 current material exposes immutable first submission time for manual five-working-day verification",()->sjxh.material(task).stream().filter(row->((Number)row.get("eventId")).longValue()==event).allMatch(row->String.valueOf(row.get("firstSubmittedAt")).startsWith("2026-03-05")));
  check("SX21 resulting month detail remains valid for yearly component caps",()->QcScoreComponents.aggregate(QcScoreComponents.scorePolicy(catalog.rule("SJXH","MONTHLY_LINK"),BigDecimal.ONE),List.of(new QcScoreComponents.Contribution("task:"+task,frozen.getInitialDetailJson()))).deductAmount().compareTo(new BigDecimal("0.50"))==0);
  long summaries=number("select count(*) from qc_it_submission where task_id=?",task);workflow.freeze(task);
  check("SX22 repeated freeze does not duplicate month snapshots or system submissions",()->number("select count(*) from qc_it_submission where task_id=?",task)==summaries&&number("select count(*) from qc_it_sjxh_snapshot")==2);
  var historical=sjxh.save(org,null,values("2026-03-03",List.of()).toJSONString(),key(),null);long april=val(historical,"monthlyTaskId");
  check("SX23 a newly reported older actual event enters the actual submission month and remains subject to review",()->april!=task&&Boolean.FALSE.equals(historical.get("lateAfterArchive"))&&number("select task_id from qc_it_sjxh_month_event where event_id=?",historical.get("eventId"))==april&&sjxh.material(task).size()==2);
  check("SX24 month task grouping retains the real disposal date without fabricating a new occurrence",()->"2026-03-03".equals(text("select cast(occurred_on as char) from qc_it_sjxh_event where event_id=?",historical.get("eventId")))&&"2026-04".equals(text("select submission_month from qc_it_sjxh_month where task_id=?",april)));
  var cohort=sampling.sampleCohort("V2",workflow.window(task).getFinalEndAt());long assigned=number("select reviewer_id from qc_it_sample_review_task where freeze_id=?",frozen.getFreezeId());user(assigned);
  check("SX25 sixty-percent sampling uses the institution month task and not each individual event",()->cohort.getPopulationSize()==1&&cohort.getSampleSize()==1&&number("select count(*) from qc_it_sample_review_task where freeze_id=?",frozen.getFreezeId())==1&&sjxh.material(task).size()==2);
  long frozenVersion=number("select version_id from qc_it_sjxh_snapshot where task_id=? and event_id=?",task,event);
  check("SX26 assigned reviewers may read exact frozen proof but not superseded event versions",()->sjxh.resolveAttachment(frozenVersion,attachment,task).get("absolutePath")!=null&&denied(()->{sjxh.resolveAttachment(v1,attachment,task);return true;}));
  user(filler);check("SX27 mutable returned models cannot change persisted snapshots",()->{var firstRead=sjxh.material(task);firstRead.get(0).put("eventId",-1L);return !sjxh.material(task).get(0).get("eventId").equals(-1L)&&sjxh.data(org).get("monthlyChecks")!=null;});
  at("2026-05-01");var aprilFreeze=workflow.freeze(april);sampling.sampleCohort("V2",workflow.window(april).getFinalEndAt());
  long aprilReview=number("select review_task_id from qc_it_sample_review_task where freeze_id=?",aprilFreeze.getFreezeId()),aprilReviewer=number("select reviewer_id from qc_it_sample_review_task where freeze_id=?",aprilFreeze.getFreezeId());
  long firstReview=number("select review_task_id from qc_it_sample_review_task where freeze_id=?",frozen.getFreezeId());
  db.update("update qc_it_sample_review_task set reviewer_id=? where review_task_id=?",filler,firstReview);clear();user(aprilReviewer);
  check("SX28 current assigned review permits only necessary same-institution earlier frozen material",()->denied(()->{sjxh.material(task);return true;})&&sjxh.material(task,aprilReview).size()==2&&sjxh.resolveAttachment(frozenVersion,attachment,task,aprilReview).get("absolutePath")!=null);
  check("SX29 a historical link cannot borrow an unassigned or future review",()->denied(()->{sjxh.material(april,firstReview);return true;}));
  check("SX30 historical attachment URLs preserve the authorizing current review context",()->((List<Map<String,Object>>)sjxh.material(task,aprilReview).get(0).get("attachments")).stream().allMatch(file->String.valueOf(file.get("url")).contains("reviewTaskId="+aprilReview)));
  user(filler);at("2026-06-05");var cancelled=sjxh.save(org,null,values("2026-06-01",List.of()).toJSONString(),key(),null);long emptyMonth=val(cancelled,"monthlyTaskId");sjxh.withdraw(org,val(cancelled,"eventId"),0L,key());
  at("2026-07-01");var emptyFreeze=workflow.freeze(emptyMonth);var emptyPool=sampling.sampleCohort("V2",workflow.window(emptyMonth).getFinalEndAt());
  check("SX31A a genuinely opened month whose events were all withdrawn freezes no fake material and receives no missing penalty",()->emptyFreeze.getFrozenSubId()==null&&emptyFreeze.getInitialDeduct().signum()==0&&number("select count(*) from qc_it_sjxh_snapshot where task_id=?",emptyMonth)==0&&number("select count(*) from qc_it_submission where task_id=?",emptyMonth)==0);
  check("SX31A2 an empty event month is explicitly no-events rather than a missing-report task",()->"NO_EVENTS".equals(emptyFreeze.getFreezeReason())&&"已冻结无事件".equals(text("select status from qc_it_task where task_id=?",emptyMonth)));
  check("SX31B an empty effective month creates no fabricated review population",()->emptyPool.getPopulationSize()==0&&emptyPool.getSampleSize()==0&&number("select count(*) from qc_it_sample_review_task where freeze_id=?",emptyFreeze.getFreezeId())==0);
  user(filler);at("2026-11-10");var last=sjxh.save(org,null,values("2026-11-01",List.of()).toJSONString(),key(),null);long november=val(last,"monthlyTaskId");
  check("SX31 the final November month has no grace and ends immediately after November10",()->workflow.window(november).getFinalEndAt().toInstant().equals(LocalDate.of(2026,11,11).atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant())&&workflow.window(november).getGraceDays()==0);
  at("2026-11-11");workflow.freeze(november);var next=sjxh.save(org,null,values("2026-11-11",List.of()).toJSONString(),key(),null);long nextTask=val(next,"monthlyTaskId");
  check("SX32 after yearly close a genuine new submission starts next assessment without reopening the old November period",()->nextTask!=november&&workflow.window(nextTask).getAssessmentYear()==2027&&QcWorkflowService.businessDate(workflow.window(nextTask).getOpeningDate()).equals(LocalDate.of(2026,11,11))&&QcWorkflowService.businessDate(workflow.window(nextTask).getNormalDueDate()).equals(LocalDate.of(2026,11,30)));
  check("SX33 November10 belongs to this year and November11 to the next assessment",()->QcSjxhService.assessmentYear(LocalDate.of(2026,11,10))==2026&&QcSjxhService.assessmentYear(LocalDate.of(2026,11,11))==2027);
  check("SX34 a month without a real submission never acquires a placeholder missing task",()->number("select count(*) from qc_it_sjxh_month where submission_month='2026-07'")==0&&number("select count(*) from qc_it_sjxh_month where submission_month='2026-10'")==0);
 }
 public static void main(String[] args)throws Exception {
  Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
  try {
   context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
   db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");for(String table:TABLES)if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing event data; refusing fixture collision");if(number("select count(*) from qc_it_workflow_task")!=0)throw new IllegalStateException("Existing workflow tasks; refuse fixture sampling collision");
   org=number("select org_id from qc_it_org where org_code='CA011'");orgB=number("select org_id from qc_it_org where org_code='CA012'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");other=number("select user_id from sys_user where login_name='verify_a_other'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");reviewer=number("select user_id from sys_user where login_name='qc_local_reviewer'");
   sjxh=context.getBean(QcSjxhService.class);workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);catalog=context.getBean(QcRuleCatalogService.class);bind(sjxh);bind(workflow);bind(sampling);bind(context.getBean(QcYearService.class));
   long taskCount=number("select count(*) from qc_it_task"),subCount=number("select count(*) from qc_it_submission");String scores=JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));
   var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);tx.executeWithoutResult(status->{try{exercise();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
   check("SX35 all event fixtures and task material changes roll back while original scores remain intact",()->number("select count(*) from qc_it_task")==taskCount&&number("select count(*) from qc_it_submission")==subCount&&scores.equals(JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id")))&&Arrays.stream(TABLES).allMatch(table->number("select count(*) from "+table)==0));
  }finally {
   for(var binding:clocks)binding.field().set(binding.target(),binding.old());for(Path file:files)Files.deleteIfExists(file);
   Files.writeString(root.resolve(".local/sjxh-service-results-20261207.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"ownFilesCleaned",files.stream().noneMatch(Files::exists),"monthlyPolicyConfirmed",true,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();
  }
  System.out.println("SUMMARY "+results.size()+" disposal event channel checks passed; fixtures rolled back and files removed");
 }
}
