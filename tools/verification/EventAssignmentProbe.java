import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.lang.reflect.Field;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.aop.framework.Advised;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;

/** A real leader transfers only open SJXH months; all assignment/task/material fixture writes roll back. */
public class EventAssignmentProbe extends SubmissionVersionProbe {
 static QcAssignmentService assignments;static QcSjxhService sjxh;static QcWorkflowService workflows;static QcRuleCatalogService catalog;
 static long leader,sjxhItem,pplItem;static boolean rolledBack;static final List<Binding> clocks=new ArrayList<>();
 record Binding(Object target,Field field,Clock old){}
 static void bind(Object target)throws Exception {while(target instanceof Advised a)target=a.getTargetSource().getTarget();var f=target.getClass().getDeclaredField("clock");f.setAccessible(true);clocks.add(new Binding(target,f,(Clock)f.get(target)));}
 static void at(String day)throws Exception {for(var b:clocks)b.field().set(b.target(),Clock.fixed(LocalDate.parse(day).atTime(12,0).atZone(ZoneId.of("Asia/Shanghai")).toInstant(),ZoneOffset.UTC));}
 static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
 static long n(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
 static JSONObject material(String date){return JSONObject.of("time",date,"way","物理销毁","executor","执行人","supervisor","监督人","rec",new JSONArray(),"material_note","真实月任务交接回归");}
 static List<Map<String,Object>> allocation(Long person){var rows=new ArrayList<Map<String,Object>>();if(person!=null)rows.add(Map.of("itemId",sjxhItem,"assigneeId",person));rows.add(Map.of("itemId",pplItem,"assigneeId",other));return rows;}
 static Map<String,Object> event(String date)throws Exception {return sjxh.save(org,null,material(date).toJSONString(),key(),null);}
 static long ordinary(boolean submitted)throws Exception {
  String period="2026-event-assign-"+UUID.randomUUID().toString().substring(0,8);var due=LocalDate.of(2026,3,31);
  db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) values(?,?,?,?, '分配边界夹具',?,'待填报',?)",org,pplItem,catalog.form("PPL").getString("formId"),period,java.sql.Date.valueOf(due),filler);long task=number("select task_id from qc_it_task where period_key=?",period);clear();
  var w=new QcWorkflowTask();w.setTaskId(task);w.setAssessmentYear(2026);w.setOpeningDate(Date.from(LocalDate.of(2026,3,1).atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant()));w.setNormalDueDate(Date.from(due.atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant()));w.setLateEnabled(false);w.setGraceDays(0);catalog.configureTask(task,"DEFAULT",w);
  if(submitted)submissions.submit(task,JSONObject.of("register",new JSONArray(),"sheet",new JSONArray(),"material_note","如实缺件").toJSONString(),key(),revision(task));return task;
 }
 static void exercise()throws Exception {
  catalog.installForms();at("2026-01-05");user(leader);assignments.save(org,allocation(filler));user(filler);var january=event("2026-01-01");long janTask=n(january,"monthlyTaskId"),janEvent=n(january,"eventId");sjxh.withdraw(org,janEvent,0L,key());
  check("EA01 real withdrawn January month remains an unarchived pending task owned by the first filler",()->"待填报".equals(text("select status from qc_it_task where task_id=?",janTask))&&number("select assignee_id from qc_it_task where task_id=?",janTask)==filler);
  at("2026-02-05");var february=event("2026-02-01");long febTask=n(february,"monthlyTaskId"),febEvent=n(february,"eventId");at("2026-03-01");workflows.freeze(febTask);
  at("2026-03-05");var march=event("2026-03-01");long marTask=n(march,"monthlyTaskId"),marEvent=n(march,"eventId");long submitted=ordinary(true),pending=ordinary(false);long marRevision=revision(marTask),janRevision=revision(janTask),febRevision=revision(febTask),submittedRevision=revision(submitted);
  check("EA02 current genuine event month is submitted while the archived earlier month stays independently owned",()->"已提交".equals(text("select status from qc_it_task where task_id=?",marTask))&&number("select count(*) from qc_it_task_freeze where task_id=?",febTask)==1);
  user(admin);check("EA03 operations cannot reassign institutional reporting work",()->denied(()->{assignments.save(org,allocation(other));return true;}));
  user(leader);long outside=number("select org_id from qc_it_org where org_id<>? and (leader_id is null or leader_id<>?) and status='0' order by org_id limit 1",org,leader);
  check("EA04 another institution remains outside this leader's assignment scope",()->denied(()->{assignments.save(outside,List.of());return true;}));
  assignments.save(org,allocation(other));clear();
  check("EA05 real leader save transfers the already-submitted open month and advances its task revision",()->number("select assignee_id from qc_it_task where task_id=?",marTask)==other&&revision(marTask)==marRevision+1&&"已提交".equals(text("select status from qc_it_task where task_id=?",marTask)));
  check("EA06 expired unarchived pending month is excluded from old generic assignment synchronization",()->number("select assignee_id from qc_it_task where task_id=?",janTask)==filler&&revision(janTask)==janRevision);
  check("EA07 a frozen prior month preserves its filler and task revision",()->number("select assignee_id from qc_it_task where task_id=?",febTask)==filler&&revision(febTask)==febRevision);
  check("EA08 submitted FORM work keeps its original ownership while pending FORM synchronization is unchanged",()->number("select assignee_id from qc_it_task where task_id=?",submitted)==filler&&revision(submitted)==submittedRevision&&number("select assignee_id from qc_it_task where task_id=?",pending)==other);
  user(other);check("EA09 replacement filler reads the open event month and can amend its still-unfrozen material",()->sjxh.history(marEvent).size()==1&&n(sjxh.save(org,marEvent,material("2026-03-01").toJSONString(),key(),0L),"rowRevision")==1);
  user(filler);check("EA10 previous filler loses current-month event history and edit authority after the leader's real save",()->denied(()->{sjxh.history(marEvent);return true;})&&denied(()->{sjxh.save(org,marEvent,material("2026-03-01").toJSONString(),key(),1L);return true;}));
  check("EA11 previous filler retains necessary access to their independently frozen historical month",()->sjxh.history(febEvent).size()==1);
  user(other);check("EA12 new assignment does not expose the previous filler's frozen historical month",()->denied(()->{sjxh.history(febEvent);return true;}));
  user(leader);assignments.save(org,allocation(null));clear();
  check("EA13 omitting SJXH from a full assignment save also clears only its current open month",()->number("select count(*) from qc_it_task where task_id=? and assignee_id is null",marTask)==1&&number("select assignee_id from qc_it_task where task_id=?",febTask)==filler);
  assignments.save(org,allocation(other));long finalRevision=revision(marTask);at("2026-04-01");assignments.save(org,allocation(filler));clear();
  check("EA14 final cutoff prevents reassignment even before the March freeze worker runs",()->number("select assignee_id from qc_it_task where task_id=?",marTask)==other&&revision(marTask)==finalRevision&&number("select count(*) from qc_it_task_freeze where task_id=?",marTask)==0);
 }
 public static void main(String[] args)throws Exception {
  Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
  try {
   context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
   db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()"))||number("select count(*) from qc_it_workflow_task")!=0||number("select count(*) from qc_it_sjxh_event")!=0)throw new IllegalStateException("Wrong or active workflow fixture database");
   org=number("select org_id from qc_it_org where org_code='CA011'");leader=number("select leader_id from qc_it_org where org_id=?",org);filler=number("select user_id from sys_user where login_name='verify_a_filler'");other=number("select user_id from sys_user where login_name='verify_a_other'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");sjxhItem=number("select item_id from qc_it_item where code='SJXH'");pplItem=number("select item_id from qc_it_item where code='PPL'");
   assignments=context.getBean(QcAssignmentService.class);sjxh=context.getBean(QcSjxhService.class);workflows=context.getBean(QcWorkflowService.class);catalog=context.getBean(QcRuleCatalogService.class);submissions=context.getBean(IQcSubmissionService.class);
   for(Object bean:List.of(assignments,sjxh,workflows,context.getBean(QcYearService.class),context.getBean(QcSamplingService.class)))bind(bean);at("2026-01-05");user(leader);
   String tasks=JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")),before=JSON.toJSONString(db.queryForList("select * from qc_it_assignment order by assign_id"));long subs=number("select count(*) from qc_it_submission");
   var oldView=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));oldView.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);oldView.executeWithoutResult(status->{try{check("EA00 pre-existing RR transaction is rejected before any assignment is written",()->denied(()->{assignments.save(org,allocation(other));return true;})&&before.equals(JSON.toJSONString(db.queryForList("select * from qc_it_assignment order by assign_id"))));}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});
   var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);tx.executeWithoutResult(status->{try{exercise();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
   check("EA15 every assignment event task and material fixture rolls back without changing old user data",()->before.equals(JSON.toJSONString(db.queryForList("select * from qc_it_assignment order by assign_id")))&&tasks.equals(JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")))&&number("select count(*) from qc_it_submission")==subs&&number("select count(*) from qc_it_sjxh_event")==0&&number("select count(*) from qc_it_workflow_task")==0);
  }finally {
   for(var b:clocks)b.field().set(b.target(),b.old());Files.writeString(root.resolve(".local/event-assignment-results-20261207.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();
  }
  System.out.println("SUMMARY "+results.size()+" real open-month assignment checks passed; all fixtures rolled back");
 }
}
