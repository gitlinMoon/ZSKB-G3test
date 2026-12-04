import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import java.math.BigDecimal;
import java.time.*;
import java.lang.reflect.Field;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.aop.framework.Advised;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.exception.ServiceException;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;

/** Forces the year -> prior cohort, user -> year and sampling -> user paths to overlap.
 * All records are committed self-owned fixtures; no users, roles or original scores are changed.
 * Authenticated fixture principal is used only for creating a boolean annual material record.
 * No browser, HTTP, event edit race or real year auto-sealing claim is made. */
public class AnnualLockOrderProbe extends SubmissionVersionProbe {
    static final int YEAR=2026;
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final LocalDate FINAL=LocalDate.of(YEAR,11,4),EARLY=LocalDate.of(YEAR,6,30),LATER=LocalDate.of(YEAR,7,31);
    static final String RULE="{\"version\":2,\"missing_submission\":{\"points\":0,\"reason\":\"阶段无材料不罚全年缺次数\"},\"checks\":[]}";
    static final List<Long> ownTasks=new ArrayList<>();
    static final Set<Long> ownBatches=new LinkedHashSet<>();
    static final List<ClockBinding> clocks=new ArrayList<>();
    static final List<Map<String,Object>> observations=new ArrayList<>(),diagnostics=new ArrayList<>();
    static QcWorkflowService workflow;
    static QcSamplingService sampling;
    static QcAnnualMaterialService annual;
    static PlatformTransactionManager transactions;
    static ExecutorService workers;
    static String formId,scoreBefore,materialBefore;
    static long anchor,early,later,recordId,recordSub,reviewer;
    static boolean guarded,cleaned;
    record ClockBinding(Object bean,Field field,Clock previous) { }
    record Outcome(boolean reviewerWaitedForYear,boolean sampleWaitedForUser,String freezerOutcome,String reviewerOutcome,QcSampleBatch sampleBatch) { }

    static java.util.Date date(LocalDate day){return java.util.Date.from(day.atStartOfDay(ZONE).toInstant());}
    static void bindClock(Object bean)throws Exception{
        Object target=bean;while(target instanceof Advised a)target=a.getTargetSource().getTarget();
        Field f=target.getClass().getDeclaredField("clock");f.setAccessible(true);clocks.add(new ClockBinding(target,f,(Clock)f.get(target)));
    }
    static void at(String instant)throws Exception{for(var c:clocks)c.field().set(c.bean(),Clock.fixed(Instant.parse(instant),ZoneOffset.UTC));}
    static String scores(){return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));}
    static TransactionTemplate tx(){var tx=new TransactionTemplate(transactions);tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);tx.setTimeout(15);return tx;}
    static QcWorkflowTask config(long id,LocalDate due,String phase){
        var w=new QcWorkflowTask();w.setTaskId(id);w.setWorkflowVersion(2);w.setAssessmentYear(YEAR);w.setOpeningDate(date(LocalDate.of(YEAR,1,1)));
        w.setNormalDueDate(date(due));w.setLateEnabled(false);w.setGraceDays(0);w.setPolicyVersion("V2");w.setSourceKind("FORM");w.setInitialRuleJson(RULE);
        w.setFullScoreSnapshot(db.queryForObject("select score from qc_it_item where code='PX'",BigDecimal.class));
        w.setScoringMode("ANNUAL_COUNT");w.setAssessmentPhase(phase);w.setCollectionTaskId(anchor==0?id:anchor);return w;
    }
    static long newTask(String suffix,LocalDate due){
        String period="2026-al-"+UUID.randomUUID().toString().replace("-","").substring(0,12)+suffix;
        db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,?,?,?,?,'待填报',? from qc_it_item where code='PX'",org,formId,period,"锁序自有夹具",java.sql.Date.valueOf(due),filler);
        long id=number("select task_id from qc_it_task where period_key=?",period);ownTasks.add(id);return id;
    }
    static void setup()throws Exception{
        at("2026-06-20T04:00:00Z");user(filler);
        tx().executeWithoutResult(status->{
            formId="F_AL_"+UUID.randomUUID().toString().replace("-","").substring(0,8);
            db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"三方锁序自有表单","{\"fields\":[{\"key\":\"answer\",\"label\":\"明确回答\",\"type\":\"boolean\",\"required\":true}]}");
            anchor=newTask("-F",FINAL);workflow.registerAnnual(config(anchor,FINAL,"FINAL"),2,new BigDecimal("1.50"),RULE,null);
            early=newTask("-S1",EARLY);workflow.register(config(early,EARLY,"STAGE"));
            later=newTask("-S2",LATER);workflow.register(config(later,LATER,"STAGE"));
            var saved=annual.saveRecord(anchor,null,"{\"answer\":true}",key(),revision(anchor),null);
            recordId=((Number)saved.get("recordId")).longValue();recordSub=((Number)saved.get("subId")).longValue();
            for(long id:ownTasks)ownBatches.addAll(db.queryForList("select batch_id from qc_it_sample_member where task_id=?",Long.class,id));
        });
        at("2026-07-01T04:00:00Z");workflow.freeze(early);
        materialBefore=text("select values_json from qc_it_submission where sub_id=?",recordSub);
        at("2026-08-01T04:00:00Z");
    }
    static void await(CountDownLatch gate,String label){
        try{if(!gate.await(12,TimeUnit.SECONDS))throw new IllegalStateException(label+" gate timed out");}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
    }
    static boolean actualWait(long connection,String sqlToken,Future<?> blocked)throws Exception{
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        // InnoDB metadata snapshots are cached; polling faster than 100ms can miss a real wait.
        Thread.sleep(250);
        while(System.nanoTime()<until&&!blocked.isDone()){
            var rows=db.queryForList("select trx_mysql_thread_id as connectionId,trx_state as state,trx_query as statement from information_schema.innodb_trx where trx_mysql_thread_id=? and trx_state='LOCK WAIT'",connection);
            for(var row:rows)if(Objects.toString(row.get("statement"),"").contains(sqlToken)){
                var evidence=new HashMap<>(row);evidence.put("expectedTable",sqlToken);observations.add(evidence);return true;
            }
            var monitor=db.queryForList("show engine innodb status");
            if(!monitor.isEmpty()){
                String text=Objects.toString(monitor.get(0).get("Status"),"");
                var sections=Pattern.compile("(?s)---TRANSACTION.*?(?=---TRANSACTION|\\n[-]{8}\\n|\\z)").matcher(text);
                while(sections.find()){
                    String section=sections.group();
                    if(section.contains("MySQL thread id "+connection+",")&&section.contains("LOCK WAIT")&&section.contains(sqlToken)){
                        observations.add(Map.of("connectionId",connection,"source","SHOW ENGINE INNODB STATUS","expectedTable",sqlToken,"transaction",section));return true;
                    }
                }
            }
            Thread.sleep(250);
        }
        diagnostics.addAll(db.queryForList("select id as connectionId,state,info as statement from information_schema.processlist where id=?",connection));return false;
    }
    static Outcome overlap()throws Exception{
        workers=Executors.newFixedThreadPool(3);
        var yearHeld=new CountDownLatch(1);var userHeld=new CountDownLatch(1);var sampleStarted=new CountDownLatch(1);var releaseFreezer=new CountDownLatch(1);
        AtomicLong reviewerConnection=new AtomicLong(),sampleConnection=new AtomicLong();
        Future<String> freezer=null,adjudicator=null;Future<QcSampleBatch> sample=null;
        try{
            freezer=workers.submit(()->tx().execute(status->{
                db.queryForList("select assessment_year from qc_it_workflow_year where assessment_year=? for update",YEAR);yearHeld.countDown();await(releaseFreezer,"freezer release");
                try{workflow.freeze(later);return "UNEXPECTED_FREEZE";}
                catch(ServiceException e){
                    if(!e.getMessage().contains("此前阶段")&&!e.getMessage().contains("抽验"))throw e;
                    return "INCOMPLETE_REJECTED";
                }finally{status.setRollbackOnly();}
            }));
            await(yearHeld,"year lock");
            adjudicator=workers.submit(()->tx().execute(status->{
                reviewerConnection.set(number("select connection_id()"));
                db.queryForList("select user_id from sys_user where user_id=? for update",reviewer);userHeld.countDown();
                db.queryForList("select assessment_year from qc_it_workflow_year where assessment_year=? for update",YEAR);
                return "USER_THEN_YEAR_COMPLETED";
            }));
            await(userHeld,"reviewer user lock");
            boolean yearWait=actualWait(reviewerConnection.get(),"qc_it_workflow_year",adjudicator);
            if(!yearWait)throw new AssertionError("Reviewer path did not actually wait on held year row");
            sample=workers.submit(()->tx().execute(status->{
                sampleConnection.set(number("select connection_id()"));sampleStarted.countDown();
                return sampling.sampleCohort("V2",workflow.window(early).getFinalEndAt());
            }));
            await(sampleStarted,"sample connection");
            boolean userWait=actualWait(sampleConnection.get(),"sys_user",sample);
            // Both observed waits are still unresolved while the freezer holds year.
            Future<String> blockedReviewer=adjudicator;Future<QcSampleBatch> blockedSampler=sample;
            check("AL01 exact reviewer transaction waits on year and real sampler waits on reviewer user",()->yearWait&&userWait&&!blockedReviewer.isDone()&&!blockedSampler.isDone());
            releaseFreezer.countDown();
            String f=freezer.get(18,TimeUnit.SECONDS),a=adjudicator.get(18,TimeUnit.SECONDS);QcSampleBatch s=sample.get(18,TimeUnit.SECONDS);
            return new Outcome(yearWait,userWait,f,a,s);
        }finally{
            releaseFreezer.countDown();yearHeld.countDown();userHeld.countDown();sampleStarted.countDown();
            workers.shutdownNow();if(!workers.awaitTermination(15,TimeUnit.SECONDS))throw new IllegalStateException("Lock-order workers still running; refuse fixture cleanup until they stop");
        }
    }
    static void emptyGuard(){
        for(String table:List.of("qc_it_workflow_task","qc_it_task_freeze","qc_it_sample_batch","qc_it_sample_member","qc_it_sample_review_task","qc_it_sample_verdict","qc_it_annual_collection","qc_it_annual_record","qc_it_annual_record_event","qc_it_annual_snapshot_record","qc_it_annual_record_verdict","qc_it_year_expected_item","qc_it_year_expected_task","qc_it_year_result","qc_it_workflow_year"))
            if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing V2 rows; refuse committed lock-order fixtures: "+table);
        guarded=true;
    }
    static void cleanup(){
        if(workers!=null&&!workers.isTerminated())throw new IllegalStateException("Workers remain active; no deletes attempted");
        if(ownTasks.isEmpty()){if(formId!=null)db.update("delete from qc_it_form_def where form_id=?",formId);cleaned=true;return;}
        List<Long> freezes=new ArrayList<>(),subs=new ArrayList<>(),reviews=new ArrayList<>();
        for(long task:ownTasks){
            if(number("select count(*) from qc_it_attachment where task_id=?",task)!=0)throw new IllegalStateException("Unexpected attachment; retain own task "+task);
            freezes.addAll(db.queryForList("select freeze_id from qc_it_task_freeze where task_id=?",Long.class,task));
            subs.addAll(db.queryForList("select sub_id from qc_it_submission where task_id=?",Long.class,task));
        }
        for(long f:freezes)reviews.addAll(db.queryForList("select review_task_id from qc_it_sample_review_task where freeze_id=?",Long.class,f));
        for(long review:reviews){
            var verdicts=db.queryForList("select verdict_id from qc_it_sample_verdict where review_task_id=? order by revision_no desc",Long.class,review);
            for(long v:verdicts){db.update("delete from qc_it_annual_record_verdict where verdict_id=?",v);db.update("delete from qc_it_sample_verdict where verdict_id=?",v);}
        }
        for(long f:freezes)db.update("delete from qc_it_annual_snapshot_record where freeze_id=?",f);
        if(anchor!=0){
            for(long id:db.queryForList("select record_id from qc_it_annual_record where collection_task_id=?",Long.class,anchor))db.update("delete from qc_it_annual_record_event where record_id=?",id);
            db.update("delete from qc_it_annual_record where collection_task_id=?",anchor);
        }
        for(long review:reviews)db.update("delete from qc_it_sample_review_task where review_task_id=?",review);
        for(long task:ownTasks)db.update("delete from qc_it_sample_member where task_id=?",task);
        for(long f:freezes)db.update("delete from qc_it_task_freeze where freeze_id=?",f);
        if(anchor!=0)db.update("delete from qc_it_annual_collection where collection_task_id=?",anchor);
        var reversed=new ArrayList<>(ownTasks);Collections.reverse(reversed);
        for(long task:reversed)db.update("delete from qc_it_workflow_task where task_id=?",task);
        for(long sub:subs)db.update("delete from qc_it_submission_attachment where sub_id=?",sub);
        for(long sub:subs)db.update("delete from qc_it_submission where sub_id=?",sub);
        for(long task:reversed)db.update("delete from qc_it_task where task_id=?",task);
        for(long batch:ownBatches){
            if(number("select count(*) from qc_it_sample_member where batch_id=?",batch)!=0||number("select count(*) from qc_it_sample_review_task where batch_id=?",batch)!=0)throw new IllegalStateException("Unexpected external batch membership; retain batch "+batch);
            db.update("delete from qc_it_sample_batch where batch_id=?",batch);
        }
        if(formId!=null)db.update("delete from qc_it_form_def where form_id=?",formId);
        if(number("select count(*) from qc_it_workflow_task where assessment_year=?",YEAR)!=0||number("select count(*) from qc_it_year_expected_task where assessment_year=?",YEAR)!=0||number("select count(*) from qc_it_year_result where assessment_year=?",YEAR)!=0)
            throw new IllegalStateException("External annual work appeared; retain annual fence");
        db.update("delete from qc_it_workflow_year where assessment_year=?",YEAR);cleaned=true;emptyGuard();
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";Throwable failure=null;
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try{
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");emptyGuard();
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            reviewer=number("select min(u.user_id) from sys_user u join sys_user_role ur on ur.user_id=u.user_id join sys_role r on r.role_id=ur.role_id where u.user_id<>1 and u.status='0' and u.del_flag='0' and r.role_key='qc_admin' and r.status='0' and r.del_flag='0'");
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);annual=context.getBean(QcAnnualMaterialService.class);transactions=context.getBean(PlatformTransactionManager.class);
            bindClock(workflow);bindClock(sampling);bindClock(annual);bindClock(context.getBean(QcYearService.class));scoreBefore=scores();setup();Outcome o=overlap();
            check("AL02 later freeze rejects incomplete earlier sampling while reviewer and sampler then finish without deadlock",()->"INCOMPLETE_REJECTED".equals(o.freezerOutcome())&&"USER_THEN_YEAR_COMPLETED".equals(o.reviewerOutcome())&&"SEALED".equals(o.sampleBatch().getStatus()));
            check("AL03 no partial later freeze or changed material; earlier draw creates exactly one review",()->number("select count(*) from qc_it_task_freeze where task_id=?",later)==0&&number("select count(*) from qc_it_sample_review_task where batch_id=?",o.sampleBatch().getBatchId())==1&&materialBefore.equals(text("select values_json from qc_it_submission where sub_id=?",recordSub))&&scoreBefore.equals(scores()));
            cleanup();System.out.println("SUMMARY "+results.size()+" real three-path lock-order checks passed; committed own fixtures cleaned");
        }catch(Throwable e){failure=e;throw e;}
        finally{
            if(workers!=null&&!workers.isTerminated()){workers.shutdownNow();if(!workers.awaitTermination(15,TimeUnit.SECONDS))throw new IllegalStateException("Workers not stopped; fixtures retained");}
            if(guarded&&!cleaned)try{cleanup();}catch(Throwable e){if(failure!=null)failure.addSuppressed(e);else throw e;}
            for(var c:clocks)c.field().set(c.bean(),c.previous());
            Files.writeString(root.resolve(".local/annual-lock-order-results-20261204.json"),JSONObject.of("checks",results,"lockObservations",observations,"lockDiagnostics",diagnostics,"ownTaskIds",ownTasks,"ownBatchIds",ownBatches,"recordId",recordId,"reviewerReadLockedOnly",reviewer,"cleaned",cleaned,"noUploads",true,"userRoleChanges",false,"scope","real year/user/sampling lock overlap; no browser or annual event edit race").toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
    }
}
