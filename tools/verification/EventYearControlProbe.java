import java.nio.file.*;
import java.time.*;
import java.math.BigDecimal;
import java.lang.reflect.Field;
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

/** Complete institution/item year plus real on-demand SJXH month checks. All fixtures roll back. */
public class EventYearControlProbe extends SubmissionVersionProbe {
 static final int YEAR=2097;static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
 static final String ZERO_RULE="{\"version\":2,\"missing_submission\":{\"points\":0,\"reason\":\"明确自有年度框架夹具\"},\"checks\":[]}";
 static QcYearService years;static QcWorkflowService workflow;static QcSamplingService sampling;static QcSampleReviewService sampleReviews;
 static QcSjxhService sjxh;static QcRuleCatalogService catalog;static QcCorrectiveService corrective;static long orgB,eventId,monthlyTask;static String form;
 static final List<Binding> clocks=new ArrayList<>();static final List<Long> fixedTasks=new ArrayList<>();static final List<QcExpectedItemPlan> plans=new ArrayList<>();
 static List<Map<String,Object>> institutions,items;static boolean rolledBack;
 record Binding(Object bean,Field field,Clock old){}
 static void bind(Object target)throws Exception {while(target instanceof Advised a)target=a.getTargetSource().getTarget();var field=target.getClass().getDeclaredField("clock");field.setAccessible(true);clocks.add(new Binding(target,field,(Clock)field.get(target)));}
 static void at(String day)throws Exception {for(var b:clocks)b.field().set(b.bean(),Clock.fixed(LocalDate.parse(day).atTime(12,0).atZone(ZONE).toInstant(),ZoneOffset.UTC));}
 static Date date(LocalDate d){return Date.from(d.atStartOfDay(ZONE).toInstant());}
 static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
 static long n(Map<String,Object> r,String key){return ((Number)r.get(key)).longValue();}
 static BigDecimal amount(Object v){return new BigDecimal(String.valueOf(v));}
 @SuppressWarnings("unchecked") static List<Map<String,Object>> rows(Map<String,Object> r,String key){return (List<Map<String,Object>>)r.get(key);}
 static Map<String,Object> institution(Map<String,Object> r,long id){return rows(r,"orgs").stream().filter(v->n(v,"orgId")==id).findFirst().orElseThrow();}
 static Map<String,Object> eventItem(Map<String,Object> r,long id){return rows(institution(r,id),"items").stream().filter(v->"SJXH".equals(v.get("itemCode"))).findFirst().orElseThrow();}
 static JSONObject values(String day){return JSONObject.of("time",day,"way","物理销毁","executor","执行人","supervisor","监督人","rec",new JSONArray(),"material_note","框架回归如实说明证明缺漏");}
 static void setup()throws Exception {
  at(YEAR+"-01-10");catalog.installForms();
  form="F_EY_"+UUID.randomUUID().toString().replace("-","").substring(0,10);
  db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,'主动月年控夹具','standalone','0',?,1,'0')",form,"{\"fields\":[{\"key\":\"answer\",\"type\":\"boolean\",\"label\":\"明确回答\",\"required\":true}]}");
  institutions=db.queryForList("select org_id as orgId from qc_it_org where status='0' order by org_id");items=db.queryForList("select item_id as itemId,code,score from qc_it_item where status='0' order by item_id");
  for(var item:items)plans.add(new QcExpectedItemPlan(n(item,"itemId"),"SJXH".equals(item.get("code"))?"EVENT_DYNAMIC":"BATCH","SJXH".equals(item.get("code"))?0:1,0));
  for(var institution:institutions)for(var item:items){if("SJXH".equals(item.get("code")))continue;
   String period=YEAR+"-ey-"+UUID.randomUUID().toString().substring(0,12);LocalDate due=LocalDate.of(YEAR,1,31);
   db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) values(?,?,?,?,'年控自有夹具',?,'待填报',?)",n(institution,"orgId"),n(item,"itemId"),form,period,java.sql.Date.valueOf(due),n(institution,"orgId")==org?filler:null);
   long id=number("select task_id from qc_it_task where period_key=?",period);fixedTasks.add(id);clear();
   var w=new QcWorkflowTask();w.setTaskId(id);w.setAssessmentYear(YEAR);w.setOpeningDate(date(LocalDate.of(YEAR,1,1)));w.setNormalDueDate(date(due));w.setLateEnabled(false);w.setGraceDays(0);w.setSourceKind("FORM");w.setScoringMode("BATCH");w.setAssessmentPhase("BATCH");w.setPolicyVersion("V2");w.setInitialRuleJson(ZERO_RULE);w.setFullScoreSnapshot(amount(item.get("score")));workflow.register(w);
  }
  db.update("delete from qc_it_assignment where org_id=? and item_id=(select item_id from qc_it_item where code='SJXH')",org);
  db.update("insert into qc_it_assignment(org_id,item_id,assignee_id,assigner_id,update_time) select ?,item_id,?,?,now() from qc_it_item where code='SJXH'",org,filler,filler);clear();
 }
 static void exercise()throws Exception {
  setup();user(admin);var invalidPlans=new ArrayList<QcExpectedItemPlan>();
  long rbId=number("select item_id from qc_it_item where code='RB'");for(var p:plans)invalidPlans.add(p.itemId()==rbId?new QcExpectedItemPlan(p.itemId(),"EVENT_DYNAMIC",0,0):p);
  check("EY00 SJXH zero-required event policy cannot be used to hide another item's fixed work",()->denied(()->{years.sealManifest(YEAR,invalidPlans,fixedTasks);return true;})&&number("select count(*) from qc_it_year_expected_task where assessment_year=?",YEAR)==0);
  years.sealManifest(YEAR,plans,fixedTasks);var before=years.snapshotInternal(YEAR);
  check("EY01 complete explicit inventory accepts SJXH EVENT_DYNAMIC with zero pre-created monthly tasks",()->number("select count(*) from qc_it_sjxh_month where assessment_year=?",YEAR)==0&&number("select count(*) from qc_it_year_expected_item where assessment_year=? and scoring_mode='EVENT_DYNAMIC'",YEAR)==institutions.size());
  check("EY02 no-event institutions show full temporary SJXH score but cannot confirm or seal before annual close",()->amount(eventItem(before,org).get("currentScore")).compareTo(BigDecimal.ONE)==0&&!Boolean.TRUE.equals(eventItem(before,org).get("confirmed"))&&!years.tryFreeze(YEAR));
  check("EY03 an empty event registry still preserves the inclusive November10 final barrier",()->text("select date_format(last_end_at,'%Y-%m-%d %H:%i:%s') from qc_it_workflow_year where assessment_year=?",YEAR).equals(YEAR+"-11-11 00:00:00"));
  at(YEAR+"-01-15");user(filler);String request=key();var first=sjxh.save(org,null,values(YEAR+"-01-01").toJSONString(),request,null);eventId=n(first,"eventId");monthlyTask=n(first,"monthlyTaskId");
  check("EY04 actual first event atomically appends only its real monthly workflow to a sealed annual manifest",()->number("select count(*) from qc_it_year_expected_task where assessment_year=?",YEAR)==fixedTasks.size()+1&&number("select count(*) from qc_it_sjxh_month_event where event_id=? and task_id=?",eventId,monthlyTask)==1&&number("select count(*) from qc_it_workflow_task where task_id=? and source_kind='EVENT' and source_id=?",monthlyTask,monthlyTask)==1);
  String hash=text("select manifest_hash from qc_it_workflow_year where assessment_year=?",YEAR);years.appendEventTask(YEAR,monthlyTask);
  check("EY05 idempotent month registration preserves manifest hash count and actual event material",()->hash.equals(text("select manifest_hash from qc_it_workflow_year where assessment_year=?",YEAR))&&number("select count(*) from qc_it_year_expected_task where task_id=?",monthlyTask)==1&&Boolean.TRUE.equals(sjxh.save(org,null,values(YEAR+"-01-01").toJSONString(),request,null).get("replayed")));
  check("EY06 active institutions without submissions receive no artificial monthly tasks or missing obligations",()->number("select count(*) from qc_it_sjxh_month where org_id=?",orgB)==0&&amount(eventItem(years.snapshotInternal(YEAR),orgB).get("effectiveDeduct")).signum()==0);
  check("EY07 ordinary workflow registration remains closed after the manifest is sealed",()->denied(()->{years.lockForRegistration(YEAR);return true;})&&denied(()->{years.appendEventTask(YEAR,fixedTasks.get(0));return true;}));
  db.update("update qc_it_sjxh_month set normal_due_date=date_add(normal_due_date,interval 1 day) where task_id=?",monthlyTask);clear();
  check("EY08 altered month window fails both append verification and year readiness",()->denied(()->{years.appendEventTask(YEAR,monthlyTask);return true;})&&!Boolean.TRUE.equals(years.snapshotInternal(YEAR).get("readyToFreeze")));
  db.update("update qc_it_sjxh_month set normal_due_date=? where task_id=?",java.sql.Date.valueOf(LocalDate.of(YEAR,1,31)),monthlyTask);clear();
  db.update("update qc_it_task set form_id=? where task_id=?",form,monthlyTask);clear();
  check("EY08F changing the persisted task form cannot bypass the monthly adapter's immutable contract",()->denied(()->{years.appendEventTask(YEAR,monthlyTask);return true;}));
  db.update("update qc_it_task set form_id=? where task_id=?",catalog.form("SJXH").getString("formId"),monthlyTask);clear();
  db.update("update qc_it_sjxh_month_event set first_submitted_at=date_add(first_submitted_at,interval 1 second) where event_id=?",eventId);clear();
  check("EY09 a month cannot replace its genuine first submission receipt with an invented time",()->denied(()->{years.appendEventTask(YEAR,monthlyTask);return true;}));
  db.update("update qc_it_sjxh_month_event me join qc_it_sjxh_version v on v.event_id=me.event_id and v.revision_no=0 set me.first_submitted_at=v.accepted_at where me.event_id=?",eventId);clear();
  at(YEAR+"-02-01");user(admin);for(long task:fixedTasks)workflow.freeze(task);workflow.freeze(monthlyTask);sampling.sampleCohort("V2",workflow.window(monthlyTask).getFinalEndAt());
  long review=number("select review_task_id from qc_it_sample_review_task where freeze_id=(select freeze_id from qc_it_task_freeze where task_id=?)",monthlyTask);
  check("EY10 month material enters real sampling and pending own review prevents annual readiness",()->number("select count(*) from qc_it_sample_review_task where review_task_id=? and status='PENDING'",review)==1&&!years.tryFreeze(YEAR));
  user(number("select reviewer_id from qc_it_sample_review_task where review_task_id=?",review));sampleReviews.decide(review,"通过",null,null,"核对真实冻结的本月材料",null,number("select row_revision from qc_it_sample_review_task where review_task_id=?",review),key());user(admin);
  check("EY11 adjudicated early months do not confirm an event year that remains open for later submissions",()->!Boolean.TRUE.equals(eventItem(years.snapshotInternal(YEAR),org).get("confirmed"))&&!years.tryFreeze(YEAR));
  at(YEAR+"-11-10");
  check("EY12 all November10 remains inside the submission year and cannot seal before its end",()->!years.tryFreeze(YEAR)&&!Boolean.TRUE.equals(eventItem(years.snapshotInternal(YEAR),orgB).get("confirmed")));
  at(YEAR+"-11-11");String originalLink=JSON.toJSONString(db.queryForList("select * from qc_it_sjxh_month_event where event_id=?",eventId));
  db.update("delete from qc_it_sjxh_month_event where event_id=?",eventId);clear();
  check("EY13 missing event-to-month linkage blocks seal even though material and review already exist",()->!years.tryFreeze(YEAR));
  db.update("insert into qc_it_sjxh_month_event(event_id,task_id,first_submitted_at) select ?,?,accepted_at from qc_it_sjxh_version where event_id=? and revision_no=0",eventId,monthlyTask,eventId);clear();
  var ready=years.snapshotInternal(YEAR);
  check("EY14 no-event institution confirms full SJXH only after year close with complete inventory",()->Boolean.TRUE.equals(eventItem(ready,orgB).get("confirmed"))&&amount(eventItem(ready,orgB).get("currentScore")).compareTo(BigDecimal.ONE)==0&&Boolean.TRUE.equals(ready.get("readyToFreeze")));
  check("EY15 complete actual month history permits automatic annual sealing without changing legacy scores",()->years.tryFreeze(YEAR)&&number("select count(*) from qc_it_year_result where assessment_year=?",YEAR)==institutions.size());
  check("EY16 sealed year cannot reopen an old dynamic month registration",()->denied(()->{years.appendEventTask(YEAR,monthlyTask);return true;}));
  years.declareDynamicSources(YEAR+1);
  user(filler);var next=sjxh.save(org,null,values(YEAR+"-11-10").toJSONString(),key(),null);long nextTask=n(next,"monthlyTaskId");
  check("EY17 after November10 a new genuine receipt opens next assessment year without touching old manifest",()->number("select assessment_year from qc_it_workflow_task where task_id=?",nextTask)==YEAR+1&&number("select count(*) from qc_it_year_expected_task where assessment_year=?",YEAR)==fixedTasks.size()+1&&number("select count(*) from qc_it_sjxh_month where task_id=? and opening_date=? and normal_due_date=?",nextTask,(YEAR+"-11-11"),(YEAR+"-11-30"))==1);
  earlySourceChecks(nextTask);
 }
 static void earlySourceChecks(long source)throws Exception {
  at(YEAR+"-12-01");user(admin);var frozen=workflow.freeze(source);
  check("EY19 genuine November monthly initial deduction creates next-assessment-year corrective work during the actual previous December",()->frozen.getInitialDeduct().compareTo(new BigDecimal("0.50"))==0
   &&number("select count(*) from qc_it_dynamic_obligation where source_task_id=? and target_year=? and status='ACTIVE' and date(issued_at)=? and due_date=? and task_id is not null",source,YEAR+1,YEAR+"-12-01",YEAR+"-12-31")==1
   &&number("select count(*) from qc_it_dynamic_source_event where source_task_id=? and source_kind='FREEZE' and status='RESOLVED'",source)==1);
  sampling.sampleCohort("V2",workflow.window(source).getFinalEndAt());long review=number("select review_task_id from qc_it_sample_review_task where freeze_id=?",frozen.getFreezeId());
  user(number("select reviewer_id from qc_it_sample_review_task where review_task_id=?",review));var facts=new JSONArray();
  for(Object raw:JSON.parseObject(workflow.window(source).getInitialRuleJson()).getJSONObject("scorePolicy").getJSONArray("components")){String id=((JSONObject)raw).getString("id");facts.add(JSONObject.of("componentId",id,"ruleId","verified:"+id,"factCode","verified:"+id,"points",new BigDecimal("0.50"),"reason","实际月度冻结材料核验，分别保留缺证及新增要素问题"));}
  sampleReviews.decideComponents(review,"扣分",BigDecimal.ONE,"缺证和销毁记录要素分别核验","次考核周期真实材料复核",null,number("select row_revision from qc_it_sample_review_task where review_task_id=?",review),key(),facts);
  check("EY20 genuine reviewer defect in the same next-year November check keeps actual December issuance and thirty-day due",()->number("select count(*) from qc_it_dynamic_obligation where source_task_id=? and target_year=? and status='ACTIVE' and date(issued_at)=? and due_date=? and task_id is not null",source,YEAR+1,YEAR+"-12-01",YEAR+"-12-31")==2
   &&number("select count(*) from qc_it_dynamic_source_event where source_task_id=? and source_kind='VERDICT' and status='RESOLVED'",source)==1);
  String stable=JSON.toJSONString(db.queryForList("select * from qc_it_dynamic_obligation where source_task_id=? order by obligation_id",source));workflow.freeze(source);
  check("EY21 replay never duplicates early-cycle issues or restarts their due date",()->stable.equals(JSON.toJSONString(db.queryForList("select * from qc_it_dynamic_obligation where source_task_id=? order by obligation_id",source))));
  ordinarySourceGuards();
 }
 static void ordinarySourceGuards()throws Exception {
  int future=YEAR+2;at(future+"-06-12");user(admin);String period=future+"-guard-"+UUID.randomUUID().toString().substring(0,8);
  db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,?,?, '旧年度守卫夹具',?,'待填报',? from qc_it_item where code='PPL'",org,catalog.form("PPL").getString("formId"),period,future+"-06-10",filler);
  long task=number("select task_id from qc_it_task where period_key=?",period);clear();var w=new QcWorkflowTask();w.setTaskId(task);w.setAssessmentYear(future);w.setOpeningDate(date(LocalDate.of(future,6,1)));w.setNormalDueDate(date(LocalDate.of(future,6,10)));w.setLateEnabled(false);w.setGraceDays(0);w.setSourceKind("FORM");w.setPolicyVersion("V2");w.setScoringMode("BATCH");w.setAssessmentPhase("BATCH");w.setFullScoreSnapshot(new BigDecimal("3"));w.setInitialRuleJson(catalog.rule("PPL","DEFAULT"));workflow.register(w);var frozen=workflow.freeze(task);
  years.declareDynamicSources(future);long source=years.beginSource(future,task,"FREEZE",frozen.getFreezeId());var detail=context.getBean(QcCorrectiveFactsService.class).facts(task,"FREEZE",frozen.getFreezeId()).get(0);long target=number("select item_id from qc_it_item where code='ZGZL'");
  at((future-1)+"-12-01");
  check("EY22 a genuine ordinary task cannot claim the SJXH previous-calendar-year exception",()->denied(()->{years.recordObligation(source,detail.getString("issueKey"),target,detail.toJSONString());return true;})&&number("select count(*) from qc_it_dynamic_obligation where source_task_id=?",task)==0);
  at((future-2)+"-12-01");
  check("EY23 earlier unrelated calendar years remain refused without manufactured issuance",()->denied(()->{years.recordObligation(source,detail.getString("issueKey"),target,detail.toJSONString());return true;})&&number("select count(*) from qc_it_dynamic_obligation where source_task_id=?",task)==0);
  at((future+1)+"-01-01");
  check("EY24 a later calendar year cannot backdate a stale unresolved ordinary source",()->denied(()->{years.recordObligation(source,detail.getString("issueKey"),target,detail.toJSONString());return true;})&&number("select count(*) from qc_it_dynamic_obligation where source_task_id=?",task)==0);
 }
 public static void main(String[] args)throws Exception {
  Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
  try {
   context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
   db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")) || number("select count(*) from qc_it_workflow_task")!=0 || number("select count(*) from qc_it_sjxh_event")!=0)throw new IllegalStateException("Wrong or nonempty workflow fixture database");
   org=number("select org_id from qc_it_org where org_code='CA011'");orgB=number("select org_id from qc_it_org where org_code='CA012'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");
   years=context.getBean(QcYearService.class);workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);sampleReviews=context.getBean(QcSampleReviewService.class);sjxh=context.getBean(QcSjxhService.class);catalog=context.getBean(QcRuleCatalogService.class);corrective=context.getBean(QcCorrectiveService.class);
   for(Object bean:List.of(years,workflow,sampling,sampleReviews,sjxh,corrective))bind(bean);
   String before=JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")),scores=JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));long materials=number("select count(*) from qc_it_submission");
   var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);tx.executeWithoutResult(status->{try{exercise();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
   check("EY18 all full-domain fixtures roll back with every existing task material score and event intact",()->before.equals(JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")))&&scores.equals(JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id")))&&number("select count(*) from qc_it_submission")==materials&&number("select count(*) from qc_it_sjxh_event")==0&&number("select count(*) from qc_it_sjxh_month")==0&&number("select count(*) from qc_it_workflow_year where assessment_year=?",YEAR)==0);
  }finally {
   for(var b:clocks)b.field().set(b.bean(),b.old());Files.writeString(root.resolve(".local/event-year-results-20261207.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"fixtureYear",YEAR,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();
  }
  System.out.println("SUMMARY "+results.size()+" real EVENT_DYNAMIC year checks passed; all fixtures rolled back");
 }
}
