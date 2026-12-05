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
 * Uses explicit own coverage ranges; it does not claim the group's undecided continuous calendar is approved. */
public class SjxhServiceProbe extends SubmissionVersionProbe {
 static QcSjxhService sjxh;static QcWorkflowService workflow;static QcSamplingService sampling;static QcRuleCatalogService catalog;
 static final List<Binding> clocks=new ArrayList<>();static final List<Path> files=new ArrayList<>();static final List<Long> createdTasks=new ArrayList<>();
 static final String[] TABLES={"qc_it_sjxh_org","qc_it_sjxh_event","qc_it_sjxh_version","qc_it_sjxh_request","qc_it_sjxh_check","qc_it_sjxh_snapshot","qc_it_sjxh_attachment","qc_it_sjxh_version_attachment"};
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
 static long checkTask(String tag,LocalDate from,LocalDate through,LocalDate due)throws Exception {
  String period="2026-sjxh-"+tag+"-"+UUID.randomUUID().toString().substring(0,8);db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,'F_V3_2026_SJXH',?,'季度',?,'待填报',? from qc_it_item where code='SJXH'",org,period,java.sql.Date.valueOf(due),filler);
  long task=number("select task_id from qc_it_task where period_key=?",period);createdTasks.add(task);clear();
  var w=new QcWorkflowTask();w.setTaskId(task);w.setAssessmentYear(2026);w.setOpeningDate(java.sql.Date.valueOf(from));w.setNormalDueDate(java.sql.Date.valueOf(due));w.setLateEnabled(false);w.setGraceDays(0);w.setSourceKind("EVENT");w.setScoringMode("BATCH");w.setAssessmentPhase("BATCH");w.setPolicyVersion("V2");w.setFullScoreSnapshot(BigDecimal.ONE);w.setInitialRuleJson(catalog.rule("SJXH","QUARTER_LINK"));
  try{workflow.getClass().getMethod("registerChannel",QcWorkflowTask.class).invoke(workflow,w);}catch(InvocationTargetException e){throw new RuntimeException(e.getCause());}
  sjxh.registerCheck(task,from,through);return task;
 }
 static void exercise()throws Exception {
  user(filler);at("2026-03-05");
  db.update("delete from qc_it_assignment where org_id=? and item_id=(select item_id from qc_it_item where code='SJXH')",org);
  db.update("insert into qc_it_assignment(org_id,item_id,assignee_id,assigner_id,update_time) select ?,item_id,?,?,now() from qc_it_item where code='SJXH'",org,filler,filler);clear();
  check("SX01 authorized filler has an always-on entry before quarterly checks exist",()->Boolean.TRUE.equals(sjxh.data(org).get("canWrite"))&&number("select count(*) from qc_it_sjxh_check")==0);
  long attachment=proof();String request=key();var original=values("2026-03-01",List.of(attachment));var first=sjxh.save(org,null,original.toJSONString(),request,null);long event=val(first,"eventId"),v1=val(first,"versionId");
  check("SX02 real event proof and first immutable version are persisted without a scored task",()->number("select count(*) from qc_it_sjxh_event")==1&&number("select count(*) from qc_it_sjxh_version_attachment where version_id=?",v1)==1&&number("select count(*) from qc_it_task_freeze")==0);
  check("SX03 exact acknowledged replay adds no event version or quota",()->Boolean.TRUE.equals(sjxh.save(org,null,original.toJSONString(),request,null).get("replayed"))&&number("select count(*) from qc_it_sjxh_version")==1);
  var changed=values("2026-03-01",List.of(attachment));changed.put("material_note","更正说明");
  check("SX04 a changed payload cannot reuse another acknowledged request",()->denied(()->{sjxh.save(org,null,changed.toJSONString(),request,null);return true;}));
  var edited=sjxh.save(org,event,changed.toJSONString(),key(),0L);long v2=val(edited,"versionId");
  check("SX05 editing keeps one event and two independently retained proof versions",()->sjxh.history(event).size()==2&&number("select count(*) from qc_it_sjxh_version_attachment where version_id in (?,?)",v1,v2)==2);
  check("SX06 stale event revisions fail without replacing current evidence",()->denied(()->{sjxh.save(org,event,original.toJSONString(),key(),0L);return true;}));
  sjxh.withdraw(org,event,1L,key());check("SX07 withdrawal records its own version and retains prior proof",()->number("select withdrawn from qc_it_sjxh_event where event_id=?",event)==1&&sjxh.history(event).size()==3&&((List<?>)sjxh.history(event).get(0).get("attachments")).size()==1);
  sjxh.save(org,event,original.toJSONString(),key(),2L);
  check("SX08 a genuine unarchived event can be restored without increasing event count",()->number("select count(*) from qc_it_sjxh_event")==1&&number("select row_revision from qc_it_sjxh_event where event_id=?",event)==3);
  check("SX09 evidence cannot be reused as a different disposal event",()->denied(()->{sjxh.save(org,null,original.toJSONString(),key(),null);return true;}));
  check("SX10 future actual disposal dates are rejected",()->denied(()->{sjxh.save(org,null,values("2026-03-06",List.of()).toJSONString(),key(),null);return true;}));
  user(other);check("SX11 another filler cannot inspect institution events or their proof",()->denied(()->{sjxh.data(org);return true;})&&denied(()->{sjxh.resolveAttachment(v1,attachment,null);return true;}));
  user(admin);check("SX12 operators may inspect but cannot fill or withdraw event material",()->Boolean.FALSE.equals(sjxh.data(org).get("canWrite"))&&denied(()->{sjxh.save(org,null,original.toJSONString(),key(),null);return true;}));
  user(reviewer);check("SX13 reviewers cannot use the unrestricted real-time entry",()->denied(()->{sjxh.data(org);return true;}));user(filler);
  var missing=sjxh.save(org,null,values("2026-03-02",List.of()).toJSONString(),key(),null);long missingEvent=val(missing,"eventId");
  check("SX14 a known actual event may honestly report missing evidence",()->number("select count(*) from qc_it_sjxh_event")==2&&number("select count(*) from qc_it_sjxh_version_attachment where version_id=?",missing.get("versionId"))==0);
  long task=checkTask("q1",LocalDate.of(2026,1,1),LocalDate.of(2026,3,31),LocalDate.of(2026,3,31));
  check("SX15 event checks cannot archive early or overlap existing actual coverage",()->denied(()->{sjxh.prepare(task);return true;})&&denied(()->{sjxh.registerCheck(task,LocalDate.of(2026,1,1),LocalDate.of(2026,3,30));return true;}));
  at("2026-04-01");
  check("SX16 cutoff locks original events even before the freeze worker runs",()->denied(()->{sjxh.withdraw(org,event,3L,key());return true;})&&denied(()->{sjxh.save(org,missingEvent,values("2026-03-02",List.of()).toJSONString(),key(),0L);return true;}));
  var frozen=workflow.freeze(task);
  check("SX17 real workflow freeze creates one quarter summary with two event links",()->frozen.getFrozenSubId()!=null&&number("select count(*) from qc_it_sjxh_snapshot where task_id=?",task)==2&&JSON.parseObject(frozen.getValuesSnapshotJson()).getIntValue("event_count")==2);
  check("SX18 missing proof deducts 0.50 for that exact event rather than hiding behind other proof",()->frozen.getInitialDeduct().compareTo(new BigDecimal("0.50"))==0&&JSON.parseObject(frozen.getInitialDetailJson()).getJSONArray("facts").stream().anyMatch(raw->((JSONObject)raw).getString("factCode").startsWith("event:"+missingEvent+":")));
  check("SX19 the resulting check detail remains valid for later annual component aggregation",()->QcScoreComponents.aggregate(QcScoreComponents.scorePolicy(catalog.rule("SJXH","QUARTER_LINK"),BigDecimal.ONE),List.of(new QcScoreComponents.Contribution("task:"+task,frozen.getInitialDetailJson()))).deductAmount().compareTo(new BigDecimal("0.50"))==0);
  long summaries=number("select count(*) from qc_it_submission where task_id=?",task);workflow.freeze(task);
  check("SX20 repeated freeze does not recreate summaries or recount original events",()->number("select count(*) from qc_it_submission where task_id=?",task)==summaries&&number("select count(*) from qc_it_sjxh_snapshot")==2);
  var late=sjxh.save(org,null,values("2026-03-03",List.of()).toJSONString(),key(),null);
  check("SX21 historical late discovery remains visible but cannot silently change the original quarter",()->Boolean.TRUE.equals(late.get("lateAfterArchive"))&&sjxh.material(task).size()==2&&sjxh.initial(task).deductAmount().compareTo(new BigDecimal("0.50"))==0);
  var next=sjxh.save(org,null,values("2026-04-01",List.of()).toJSONString(),key(),null);
  check("SX22 freezing one quarter leaves the constant entry open for genuinely new events",()->Boolean.FALSE.equals(next.get("lateAfterArchive"))&&number("select count(*) from qc_it_sjxh_event")==4);
  var cohort=sampling.sampleCohort("V2",workflow.window(task).getFinalEndAt());long assigned=number("select reviewer_id from qc_it_sample_review_task where freeze_id=?",frozen.getFreezeId());user(assigned);
  check("SX23 sampling remains one quarterly task rather than two independent event review tasks",()->cohort.getPopulationSize()==1&&cohort.getSampleSize()==1&&number("select count(*) from qc_it_sample_review_task where freeze_id=?",frozen.getFreezeId())==1&&sjxh.material(task).size()==2);
  long frozenVersion=number("select version_id from qc_it_sjxh_snapshot where task_id=? and event_id=?",task,event);
  check("SX24 assigned reviewer may read exact snapshot evidence but not superseded versions",()->sjxh.resolveAttachment(frozenVersion,attachment,task).get("absolutePath")!=null&&denied(()->{sjxh.resolveAttachment(v1,attachment,task);return true;}));
  user(filler);check("SX26 material views are copies and caller edits cannot mutate persisted snapshots",()->{var firstRead=sjxh.material(task);firstRead.get(0).put("eventId",-1L);return !sjxh.material(task).get(0).get("eventId").equals(-1L)&&sjxh.data(org).get("records")!=null;});
  at("2026-10-01");long empty=checkTask("empty",LocalDate.of(2026,7,1),LocalDate.of(2026,9,30),LocalDate.of(2026,9,30));var noEvent=workflow.freeze(empty);
  check("SX27 a quarter with no actual events creates no false user declaration or missing-event deduction",()->noEvent.getFrozenSubId()==null&&noEvent.getInitialDeduct().signum()==0&&number("select count(*) from qc_it_sjxh_snapshot where task_id=?",empty)==0&&number("select count(*) from qc_it_submission where task_id=?",empty)==0);
  check("SX28 the next assessment cycle preserves actual occurrence dates",()->QcSjxhService.assessmentYear(LocalDate.of(2026,11,5))==2027&&QcSjxhService.assessmentYear(LocalDate.of(2026,11,4))==2026);
  long q2=checkTask("q2",LocalDate.of(2026,4,1),LocalDate.of(2026,6,30),LocalDate.of(2026,6,30));var q2Freeze=workflow.freeze(q2);sampling.sampleCohort("V2",workflow.window(q2).getFinalEndAt());
  long q2Review=number("select review_task_id from qc_it_sample_review_task where freeze_id=?",q2Freeze.getFreezeId()),q2Reviewer=number("select reviewer_id from qc_it_sample_review_task where freeze_id=?",q2Freeze.getFreezeId());
  long firstReview=number("select review_task_id from qc_it_sample_review_task where freeze_id=?",frozen.getFreezeId());
  db.update("update qc_it_sample_review_task set reviewer_id=? where review_task_id=?",filler,firstReview);clear();user(q2Reviewer);
  check("SX29 current assigned review context permits necessary same-institution earlier frozen evidence",()->denied(()->{sjxh.material(task);return true;})&&sjxh.material(task,q2Review).size()==2&&sjxh.resolveAttachment(frozenVersion,attachment,task,q2Review).get("absolutePath")!=null);
  check("SX30 historical context cannot look forward or borrow another assigned review",()->denied(()->{sjxh.material(empty,q2Review);return true;})&&denied(()->{sjxh.material(q2,firstReview);return true;}));
  check("SX31 historical attachment URLs retain the authorizing review context",()->((List<Map<String,Object>>)sjxh.material(task,q2Review).get(0).get("attachments")).stream().allMatch(file->String.valueOf(file.get("url")).contains("reviewTaskId="+q2Review)));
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
   check("SX25 all event fixtures and task material changes roll back while original scores remain intact",()->number("select count(*) from qc_it_task")==taskCount&&number("select count(*) from qc_it_submission")==subCount&&scores.equals(JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id")))&&Arrays.stream(TABLES).allMatch(table->number("select count(*) from "+table)==0));
  }finally {
   for(var binding:clocks)binding.field().set(binding.target(),binding.old());for(Path file:files)Files.deleteIfExists(file);
   Files.writeString(root.resolve(".local/sjxh-service-results-20261205.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"ownFilesCleaned",files.stream().noneMatch(Files::exists),"calendarPolicyClaimedApproved",false,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();
  }
  System.out.println("SUMMARY "+results.size()+" disposal event channel checks passed; fixtures rolled back and files removed");
 }
}
