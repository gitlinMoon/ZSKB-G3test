import java.nio.file.*;
import java.math.BigDecimal;
import java.time.*;
import java.lang.reflect.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.aop.framework.Advised;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;
import com.ca.report.it.util.*;

/** Dormant RB proposal verification. Explicit Policy values below are test fixtures, not approved business policy.
 * No RB workflow is registered, frozen, enabled, or added to a real annual manifest. */
public class RbServiceProbe extends SubmissionVersionProbe {
 static QcRbService rb;static QcRuleCatalogService catalog;static Object target;static Field clockField;static Clock oldClock;
 static boolean rolledBack;static long leader,reviewer,rbTask;
 static final QcRbService.Policy PROPOSED=new QcRbService.Policy(QcRbService.ZeroPolicy.ZERO_RATE,QcRbService.MissingMajorPolicy.NO_INVENTED);
 static final List<Long> ownTasks=new ArrayList<>();
 static void at(String day)throws Exception {clockField.set(target,Clock.fixed(LocalDate.parse(day).atTime(12,0).atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant(),ZoneOffset.UTC));}
 static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
 static long create(String code)throws Exception {
  String period="2026-rb-draft-"+UUID.randomUUID().toString().substring(0,8);db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,form_id,?,'候选回归','2026-06-30','待填报',? from qc_it_item where code=?",org,period,filler,code);long task=number("select task_id from qc_it_task where period_key=?",period);ownTasks.add(task);clear();return task;
 }
 static JSONObject values(int ontime,int majorExpected,int majorClosed){return JSONObject.of("ontime_reports",ontime,"major_expected",majorExpected,"major_closed",majorClosed,"archive",new JSONArray(),"major",new JSONArray());}
 static QcWorkflowTask window(long task){var w=new QcWorkflowTask();w.setTaskId(task);w.setSourceKind("FORM");w.setScoringMode("BATCH");w.setFullScoreSnapshot(new BigDecimal("4"));return w;}
 static String baselines(){return JSON.toJSONString(db.queryForList("select * from qc_it_rb_baseline order by task_id"));}
 static void exercise()throws Exception {
  at("2026-05-05");rbTask=create("RB");long otherTask=create("PPL");var w=window(rbTask);
  check("RP01 default RB evaluation remains blocked while policy is undecided",()->denied(()->{rb.evaluate(rbTask,w,null,false);return true;}));
  check("RP02 either undecided policy branch prevents candidate rule execution",()->denied(()->{QcRbService.draftRule(new QcRbService.Policy(QcRbService.ZeroPolicy.UNDECIDED,QcRbService.MissingMajorPolicy.FULL),10);return true;})&&denied(()->{QcRbService.draftRule(new QcRbService.Policy(QcRbService.ZeroPolicy.ZERO_RATE,QcRbService.MissingMajorPolicy.UNDECIDED),10);return true;}));
  check("RP03 no candidate may invent a missing denominator",()->denied(()->{rb.candidateRule(rbTask,PROPOSED);return true;}));
  user(filler);check("RP04 fillers cannot set their own expected report denominator",()->denied(()->{rb.saveExpected(rbTask,10,0L,"自设不允许");return true;}));
  user(admin);check("RP05 operators cannot substitute for the institution leader's baseline",()->denied(()->{rb.saveExpected(rbTask,10,0L,"运维不代设");return true;}));
  user(reviewer);check("RP06 dedicated reviewers cannot set a filler's report baseline",()->denied(()->{rb.saveExpected(rbTask,10,0L,"复核不代设");return true;}));
  user(leader);long priorTaskRevision=revision(rbTask);var baseline=rb.saveExpected(rbTask,10,0L,"核对本批真实应报报告10份");
  check("RP07 leader baseline and audit are saved atomically and stale fill pages lose their task revision",()->number("select expected_reports from qc_it_rb_baseline where task_id=?",rbTask)==10&&number("select count(*) from qc_it_rb_baseline_audit where task_id=?",rbTask)==1&&revision(rbTask)==priorTaskRevision+1&&Boolean.FALSE.equals(baseline.get("scoringEnabled")));
  check("RP24 leader candidate page exposes only existing managed RB tasks and the actual baseline revision",()->{var page=rb.page(rbTask);return Boolean.TRUE.equals(page.get("canEdit"))&&((Map<?,?>)page.get("baseline")).get("rowRevision").equals(1L)&&((List<Map<String,Object>>)page.get("tasks")).stream().allMatch(row->number("select count(*) from qc_it_task t join qc_it_item i on i.item_id=t.item_id where t.task_id=? and i.code='RB'",row.get("taskId"))==1);});
  user(filler);check("RP25 filler may read only assigned task baselines and receives no write form",()->Boolean.FALSE.equals(rb.page(rbTask).get("canEdit")));
  user(admin);check("RP26 operator baseline inspection is read-only and creates no task",()->Boolean.FALSE.equals(rb.page(rbTask).get("canEdit")));
  user(reviewer);check("RP27 dedicated reviewer cannot open baseline maintenance",()->denied(()->{rb.page(rbTask);return true;}));
  user(leader);check("RP28 baseline controller cannot accept a caller-supplied scoring policy",()->{var body=new HashMap<String,Object>();body.put("taskId",rbTask);body.put("expectedReports",10);body.put("rowRevision",1);body.put("reason","核对");body.put("policy","ZERO_RATE");return denied(()->{context.getBean(com.ca.report.it.controller.QcRbController.class).save(body);return true;});});
  check("RP08 setting a stale baseline revision cannot silently overwrite approved input",()->denied(()->{rb.saveExpected(rbTask,12,0L,"旧页");return true;}));
  check("RP09 a reason is required even for an unsubmitted denominator change",()->denied(()->{rb.saveExpected(rbTask,12,1L," ");return true;}));
  check("RP10 non-RB tasks cannot receive this candidate denominator",()->denied(()->{rb.saveExpected(otherTask,12,0L,"不是RB");return true;}));
  user(filler);var input=values(8,3,2);var normalized=rb.normalize(rbTask,input);
  check("RP11 normalized values derive trusted denominator baseline revision and actual unclosed count without mutating input",()->normalized.getIntValue("expected_reports")==10&&normalized.getLongValue("rbBaselineRevision")==1&&normalized.getIntValue("major_unclosed")==1&&!input.containsKey("expected_reports")&&!input.containsKey("major_unclosed"));
  check("RP12 caller cannot override expected report quantity or fabricate more closures than known issues",()->denied(()->{var v=values(8,1,2);rb.normalize(rbTask,v);return true;})&&denied(()->{var v=values(8,1,1);v.put("expected_reports",20);rb.normalize(rbTask,v);return true;}));
  check("RP13 caller cannot hide a stale baseline or report more on-time material than expected",()->denied(()->{var v=values(8,1,1);v.put("rbBaselineRevision",0);rb.normalize(rbTask,v);return true;})&&denied(()->{rb.normalize(rbTask,values(11,1,1));return true;}));
  var result=rb.evaluate(rbTask,w,input,true,PROPOSED);
  check("RP14 explicitly proposed 8 of 10 reports and one open major issue produce 0.40 plus 0.50",()->result.deductAmount().compareTo(new BigDecimal("0.90"))==0&&JSON.parseObject(result.detailJson()).getLongValue("rbBaselineRevision")==1);
  check("RP15 proposed missing batch uses actual expected denominator and on-time zero without inventing major issues",()->rb.evaluate(rbTask,w,null,false,PROPOSED).deductAmount().compareTo(new BigDecimal("2.00"))==0);
  var full=new QcRbService.Policy(QcRbService.ZeroPolicy.ZERO_RATE,QcRbService.MissingMajorPolicy.FULL);
  check("RP16 alternate explicitly proposed full-missing-major branch produces four and is never the default",()->rb.evaluate(rbTask,w,null,false,full).deductAmount().compareTo(new BigDecimal("4.00"))==0&&denied(()->{rb.evaluate(rbTask,w,null,false);return true;}));
  long zero=create("RB");user(leader);rb.saveExpected(zero,0,0L,"核对候选零应报输入");user(filler);
  check("RP17 zero expected reports is stored as truth while only the explicit zero-rate proposal can score it",()->rb.evaluate(zero,window(zero),values(0,0,0),true,PROPOSED).deductAmount().compareTo(new BigDecimal("2.00"))==0&&denied(()->{rb.evaluate(zero,window(zero),values(0,0,0),true);return true;}));
  String rule=rb.candidateRule(rbTask,PROPOSED);var first=rb.evaluate(rbTask,w,values(8,0,0),true,PROPOSED);var second=QcInitialScoring.evaluate(QcRbService.draftRule(PROPOSED,20),new BigDecimal("4"),JSONObject.of("expected_reports",20,"ontime_reports",10,"major_unclosed",0),true);
  var policy=QcScoreComponents.scorePolicy(rule,new BigDecimal("4"));var combined=QcScoreComponents.aggregate(policy,List.of(new QcScoreComponents.Contribution("task:first",first.detailJson()),new QcScoreComponents.Contribution("task:second",second.detailJson())));
  check("RP18 yearly reporting ratio is weighted by real expected quantities rather than summing period scores",()->combined.deductAmount().compareTo(new BigDecimal("0.80"))==0);
  var submitted=new QcSubmission();submitted.setTaskId(rbTask);submitted.setVersionNo(1);submitted.setRequestKey(key());submitted.setRequestHash("f".repeat(64));submitted.setFormVersion(3);submitted.setFormSnapshotJson(catalog.form("RB").getJSONObject("formJson").toJSONString());submitted.setRuleSnapshotJson("{}");submitted.setValuesJson(normalized.toJSONString());submitted.setStatus("已提交");submitted.setSubmitSource("pc");submitted.setSubmittedBy(filler);submitted.setSubmittedTime(java.sql.Timestamp.valueOf("2026-05-05 12:00:00"));
  context.getBean(com.ca.report.it.mapper.QcSubmissionMapper.class).insertSubmission(submitted);clear();user(leader);String before=baselines();
  check("RP19 submitted material blocks changing its denominator without rewriting or deleting history",()->denied(()->{rb.saveExpected(rbTask,12,1L,"不得改已交基数");return true;})&&before.equals(baselines())&&number("select count(*) from qc_it_submission where task_id=?",rbTask)==1);
  db.update("update qc_it_submission set status='已撤回' where task_id=?",rbTask);clear();rb.saveExpected(rbTask,12,1L,"撤回后重新核对应报基数");
  check("RP20 withdrawal allows a new audited denominator revision while preserving the old material row",()->number("select row_revision from qc_it_rb_baseline where task_id=?",rbTask)==2&&number("select count(*) from qc_it_rb_baseline_audit where task_id=?",rbTask)==2&&number("select count(*) from qc_it_submission where task_id=?",rbTask)==1&&rb.history(rbTask).size()==2);
  at("2026-07-01");check("RP21 final deadline blocks further baseline edits",()->denied(()->{rb.saveExpected(rbTask,13,2L,"截止后不能改");return true;}));
  check("RP22 candidate calculations never register or freeze any RB task and keep the real catalog paused",()->number("select count(*) from qc_it_workflow_task where task_id=?",rbTask)==0&&number("select count(*) from qc_it_task_freeze where task_id=?",rbTask)==0&&"PAUSED".equals(catalog.item("RB").getString("scoringStatus"))&&catalog.item("RB").getJSONArray("variants").isEmpty());
 }
 public static void main(String[] args)throws Exception {
  Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
  try {
   context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
   db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");if(number("select count(*) from qc_it_rb_baseline")!=0 || number("select count(*) from qc_it_rb_baseline_audit")!=0)throw new IllegalStateException("Existing actual RB baselines: do not adopt them as proposal fixtures");
   org=number("select org_id from qc_it_org where org_code='CA011'");leader=number("select leader_id from qc_it_org where org_id=?",org);filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");reviewer=number("select user_id from sys_user where login_name='qc_local_reviewer'");rb=context.getBean(QcRbService.class);catalog=context.getBean(QcRuleCatalogService.class);target=rb;while(target instanceof Advised a)target=a.getTargetSource().getTarget();clockField=target.getClass().getDeclaredField("clock");clockField.setAccessible(true);oldClock=(Clock)clockField.get(target);
   long taskCount=number("select count(*) from qc_it_task"),subCount=number("select count(*) from qc_it_submission");String beforeScores=JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));
   var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);tx.executeWithoutResult(status->{try{exercise();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
   check("RP23 proposal fixtures roll back with every old task material and score intact",()->number("select count(*) from qc_it_task")==taskCount&&number("select count(*) from qc_it_submission")==subCount&&number("select count(*) from qc_it_rb_baseline")==0&&number("select count(*) from qc_it_rb_baseline_audit")==0&&beforeScores.equals(JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"))));
  }finally {
   if(clockField!=null && oldClock!=null)clockField.set(target,oldClock);Files.writeString(root.resolve(".local/rb-candidate-results-20261205.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"policyApproved",false,"realRbScoringEnabled",false,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();
  }
  System.out.println("SUMMARY "+results.size()+" dormant RB candidate checks passed; no scoring policy activated");
 }
}
