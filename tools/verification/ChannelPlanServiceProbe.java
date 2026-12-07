import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.service.*;

/** Actual complete schedule registration, in a rollback-only transaction on the retained test DB. */
public class ChannelPlanServiceProbe extends SubmissionVersionProbe {
 static QcChannelPlanService channels;static QcRuleCatalogService catalog;static QcRbService rb;static boolean rolledBack;
 static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
 static String scalar(String sql){return text(sql);}
 static void exercise()throws Exception {
  long ops=number("select user_id from sys_user where login_name='qc_local_admin'"),enabled=number("select count(*) from qc_it_org where status='0'");
  user(ops);var preview=channels.preview();
  check("CP01 approved definitions make complete plan available and list14 fixed batches per institution",()->Boolean.TRUE.equals(preview.get("canActivate"))&&((Number)preview.get("tasksPerOrg")).intValue()==14&&((Number)preview.get("expectedTaskCount")).longValue()==enabled*14);
  check("CP02 preview has no task inventory or mail binding side effects",()->number("select count(*) from qc_it_workflow_task")==0&&number("select count(*) from qc_it_bf_binding")==0);
  for(String login:List.of("verify_a_leader","verify_a_filler","qc_local_reviewer")){
   user(number("select user_id from sys_user where login_name=?",login));
   check("CP03 "+login+" cannot create or inspect group operational plan",()->denied(()->{channels.preview();return true;})&&denied(()->{channels.activate();return true;}));
  }
  user(ops);var created=channels.activate();
  check("CP04 full plan registers96 ordinary plus14 fixed channel tasks per institution",()->number("select count(*) from qc_it_workflow_task where assessment_year=2026")==enabled*110&&number("select count(*) from qc_it_channel_plan_task")==enabled*14&&Boolean.TRUE.equals(created.get("activated")));
  check("CP05 full annual inventory explicitly includes all institution by37 item combinations",()->number("select count(*) from qc_it_year_expected_item where assessment_year=2026")==enabled*37&&number("select count(*) from qc_it_year_expected_task where assessment_year=2026")==enabled*110);
  check("CP06 actual mail bindings and RB calendars match ten months and four quarters",()->number("select count(*) from qc_it_bf_binding")==enabled*10&&number("select count(*) from qc_it_rb_calendar")==enabled*4);
  check("CP07 no SJXH task is pre-created for an institution that has never submitted an event",()->number("select count(*) from qc_it_sjxh_month")==0&&number("select count(*) from qc_it_workflow_task w join qc_it_task t on t.task_id=w.task_id join qc_it_item i on i.item_id=t.item_id where i.code='SJXH'")==0);
  check("CP08 year declares on-demand SJXH separately from corrective obligations",()->number("select count(*) from qc_it_year_expected_item e join qc_it_item i on i.item_id=e.item_id where e.assessment_year=2026 and i.code='SJXH' and e.scoring_mode='EVENT_DYNAMIC' and e.required_scored_tasks=0")==enabled&&number("select count(*) from qc_it_year_expected_item e join qc_it_item i on i.item_id=e.item_id where e.assessment_year=2026 and i.code='ZGZL' and e.scoring_mode='DYNAMIC'")==enabled);
  check("CP09 quarter1 material ends before its April10 deadline and last quarter has no grace",()->number("select count(*) from qc_it_channel_plan_task c join qc_it_workflow_task w on w.task_id=c.task_id where c.item_code='RB' and c.period_code='Q1' and w.normal_due_date='2026-04-10' and w.grace_days=15")==enabled&&number("select count(*) from qc_it_channel_plan_task c join qc_it_workflow_task w on w.task_id=c.task_id where c.item_code='RB' and c.period_code='Q4' and w.normal_due_date='2026-11-10' and w.grace_days=0 and w.late_enabled=0")==enabled);
  String beforeHash=scalar("select manifest_hash from qc_it_workflow_year where assessment_year=2026");long beforeTasks=number("select count(*) from qc_it_task");channels.activate();
  check("CP10 repeated activation only verifies existing configuration without duplicates or changed annual hash",()->number("select count(*) from qc_it_task")==beforeTasks&&beforeHash.equals(scalar("select manifest_hash from qc_it_workflow_year where assessment_year=2026")));
  long ordinary=number("select min(task_id) from qc_it_schedule_registration");String ordinaryDue=text("select cast(due_date as char) from qc_it_task where task_id=?",ordinary);db.update("update qc_it_task set due_date=date_add(due_date,interval 1 day) where task_id=?",ordinary);clear();
  check("CP11 ordinary schedule drift cannot be adopted by the complete annual activation retry",()->denied(()->{channels.activate();return true;}));db.update("update qc_it_task set due_date=? where task_id=?",ordinaryDue,ordinary);clear();
  long rbTask=number("select min(task_id) from qc_it_channel_plan_task where item_code='RB'");var window=context.getBean(QcWorkflowService.class).window(rbTask);String beforeRule=window.getInitialRuleJson();
  db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?",catalog.rule("RB","Q4"),rbTask);clear();
  check("CP12 RB immutable task and system calendar reject a different quarter rule",()->denied(()->{channels.activate();return true;})&&denied(()->{rb.calendar(rbTask);return true;}));db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?",beforeRule,rbTask);clear();
  db.update("update qc_it_rb_calendar set expected_reports=1 where task_id=?",rbTask);clear();
  check("CP12b corrupted persisted RB denominator cannot be approved by idempotent annual activation",()->denied(()->{channels.activate();return true;}));db.update("update qc_it_rb_calendar set expected_reports=16 where task_id=?",rbTask);clear();
  check("CP13 completing registration does not fabricate score results or bypass pending windows and reviews",()->number("select count(*) from qc_it_year_result where assessment_year=2026")==0&&number("select count(*) from qc_it_workflow_year where assessment_year=2026 and score_frozen_at is not null")==0);
 }
 public static void main(String[] args)throws Exception {
  Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(v->v.startsWith("password=")).findFirst().orElseThrow().substring(9);
  try{
   context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
   db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
   if(number("select count(*) from qc_it_workflow_task")!=0)throw new IllegalStateException("Do not run full activation fixtures on an active user year");
   channels=context.getBean(QcChannelPlanService.class);catalog=context.getBean(QcRuleCatalogService.class);rb=context.getBean(QcRbService.class);
   String before=JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id"));long subCount=number("select count(*) from qc_it_submission"),formCount=number("select count(*) from qc_it_form_def");
   var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);tx.executeWithoutResult(status->{try{exercise();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
   check("CP14 complete activation fixtures roll back preserving every prior task and material",()->before.equals(JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")))&&subCount==number("select count(*) from qc_it_submission")&&formCount==number("select count(*) from qc_it_form_def")&&number("select count(*) from qc_it_workflow_task")==0&&number("select count(*) from qc_it_channel_plan")==0);
  }finally{Files.writeString(root.resolve(".local/channel-plan-service-results-20261207.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"permanentPlanActivation",false,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();}
  System.out.println("SUMMARY "+results.size()+" approved full channel plan checks passed; fixtures rolled back");
 }
}
