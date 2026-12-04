import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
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
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.QcWorkflowMapper;
import com.ca.report.it.service.*;

/** Committed, self-owned V2 fixtures for real cross-transaction freeze checks.
 * Requires an empty V2 task/freeze area; no uploads or existing business rows are changed.
 * Deadline submit/withdraw guards are checked sequentially, not claimed as a concurrent race. */
public class WorkflowFreezeConcurrencyProbe extends SubmissionVersionProbe {
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final LocalDate OPEN=LocalDate.of(2026,12,1),DUE=LocalDate.of(2026,12,10);
    static final String RULE="{\"version\":2,\"missing_submission\":{\"points\":0.75,\"reason\":\"并发夹具缺报\"},\"checks\":[]}";
    static final List<Long> taskIds=new ArrayList<>();
    static final List<ExecutorService> executors=new ArrayList<>();
    static QcWorkflowService workflow;
    static QcWorkflowMapper mapper;
    static PlatformTransactionManager transactionManager;
    static Object clockTarget;
    static Field clockField;
    static Clock previousClock;
    static String formId;
    static String scoreBefore;
    static boolean areaGuarded;
    static boolean ownYearFence;
    static boolean cleaned;
    static long deadlineSub;

    record OldView(boolean missingBefore,boolean staleAfterWriter,long readerId,long writerId) { }

    static java.util.Date date(LocalDate value){return java.util.Date.from(value.atStartOfDay(ZONE).toInstant());}
    static void at(String instant)throws Exception {clockField.set(clockTarget,Clock.fixed(Instant.parse(instant),ZoneOffset.UTC));}
    static void prepareClock()throws Exception {
        clockTarget=workflow;
        while(clockTarget instanceof Advised advised)clockTarget=advised.getTargetSource().getTarget();
        clockField=clockTarget.getClass().getDeclaredField("clock");clockField.setAccessible(true);
        previousClock=(Clock)clockField.get(clockTarget);
    }
    static String scores(){return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));}
    static long freezeCount(long taskId){return number("select count(*) from qc_it_task_freeze where task_id=?",taskId);}
    static QcWorkflowTask config(long taskId) {
        var c=new QcWorkflowTask();c.setTaskId(taskId);c.setWorkflowVersion(2);c.setAssessmentYear(2026);
        c.setOpeningDate(date(OPEN));c.setNormalDueDate(date(DUE));c.setLateEnabled(false);c.setGraceDays(0);
        c.setSourceKind("FORM");c.setPolicyVersion("V2");c.setInitialRuleJson(RULE);
        c.setFullScoreSnapshot(db.queryForObject("select score from qc_it_item where code='MMSQ'",BigDecimal.class));return c;
    }
    static long fixtureTask(String label) {
        long id=task(label,20,"MMSQ");taskIds.add(id);
        db.update("update qc_it_task set form_id=?,due_date=? where task_id=?",formId,java.sql.Date.valueOf(DUE),id);
        workflow.register(config(id));return id;
    }
    static void createForm() {
        formId="F_V2_"+UUID.randomUUID().toString().replace("-","").substring(0,10);
        String schema=JSONObject.of("fields",JSONArray.of(JSONObject.of("key","answer","label","回归回答","type","boolean","required",true))).toJSONString();
        db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"V2冻结并发自有夹具",schema);
    }
    static void assertOnlyOwnWorkflowRows() {
        var actual=new HashSet<>(db.queryForList("select task_id from qc_it_workflow_task",Long.class));
        if(!actual.equals(new HashSet<>(taskIds)))throw new IllegalStateException("V2 area contains external or missing task rows; refusing global scanner");
        for(long id:db.queryForList("select task_id from qc_it_task_freeze",Long.class))
            if(!taskIds.contains(id))throw new IllegalStateException("V2 freeze area contains external rows; refusing global scanner");
    }
    static ExecutorService pair() {var pool=Executors.newFixedThreadPool(2);executors.add(pool);return pool;}
    static void stop(ExecutorService pool)throws Exception {
        pool.shutdownNow();if(!pool.awaitTermination(5,TimeUnit.SECONDS))throw new IllegalStateException("Freeze probe worker did not stop; inspect before cleanup");
    }
    static List<QcTaskFreeze> freezeTogether(long taskId)throws Exception {
        var pool=pair();var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
        Callable<QcTaskFreeze> action=()->{ready.countDown();if(!start.await(20,TimeUnit.SECONDS))throw new TimeoutException("Start gate");return workflow.freeze(taskId);};
        try {
            var a=pool.submit(action);var b=pool.submit(action);
            if(!ready.await(20,TimeUnit.SECONDS))throw new TimeoutException("Workers did not become ready");
            start.countDown();return List.of(a.get(25,TimeUnit.SECONDS),b.get(25,TimeUnit.SECONDS));
        }finally{start.countDown();stop(pool);}
    }
    static OldView freezeFromOldReadView(long taskId)throws Exception {
        var pool=pair();var snapshotReady=new CountDownLatch(1);var writerDone=new CountDownLatch(1);var writerId=new AtomicLong();
        try {
            var reader=pool.submit(()->{
                var tx=new TransactionTemplate(transactionManager);tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);tx.setTimeout(20);
                return tx.execute(status->{
                    boolean missing=mapper.selectFreeze(taskId)==null;
                    snapshotReady.countDown();
                    try {if(!writerDone.await(20,TimeUnit.SECONDS))throw new IllegalStateException("Writer did not commit");}
                    catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
                    // Real SQL on the transaction-bound connection proves its MVCC view is old,
                    // rather than merely trusting MyBatis first-level cached NULL.
                    boolean stillMissing=number("select count(*) from qc_it_task_freeze where task_id=?",taskId)==0;
                    QcTaskFreeze frozen=workflow.freeze(taskId);
                    return new OldView(missing,stillMissing,frozen.getFreezeId(),writerId.get());
                });
            });
            var writer=pool.submit(()->{
                try {
                    if(!snapshotReady.await(20,TimeUnit.SECONDS))throw new TimeoutException("Reader did not create snapshot");
                    QcTaskFreeze frozen=workflow.freeze(taskId);writerId.set(frozen.getFreezeId());return frozen;
                }finally{writerDone.countDown();}
            });
            QcTaskFreeze committed=writer.get(25,TimeUnit.SECONDS);OldView result=reader.get(25,TimeUnit.SECONDS);
            if(result.writerId()!=committed.getFreezeId())throw new AssertionError("Writer result mismatch");return result;
        }finally{snapshotReady.countDown();writerDone.countDown();stop(pool);}
    }
    static void cleanupOwnFixtures() {
        // No upload service is used by this probe, so there are no physical files to remove.
        // Delete only rows reachable from the task IDs created above, in FK order.
        var ownSubIds=new ArrayList<Long>();
        for(long t:taskIds)ownSubIds.addAll(db.queryForList("select sub_id from qc_it_submission where task_id=?",Long.class,t));
        var ownBatches=new java.util.HashSet<Long>();
        for(long t:taskIds) {
            if(number("select count(*) from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",t)!=0)
                throw new IllegalStateException("Unexpected review assignment on freeze-only fixture; retain task "+t);
            ownBatches.addAll(db.queryForList("select batch_id from qc_it_sample_member where task_id=?",Long.class,t));
            db.update("delete from qc_it_sample_member where task_id=?",t);
        }
        for(long batch:ownBatches) {
            if(number("select count(*) from qc_it_sample_member where batch_id=?",batch)!=0
                || number("select count(*) from qc_it_sample_review_task where batch_id=?",batch)!=0)
                throw new IllegalStateException("External cohort member appeared; retain batch "+batch);
            db.update("delete from qc_it_sample_batch where batch_id=? and status='OPEN'",batch);
        }
        for(long t:taskIds)db.update("delete from qc_it_task_freeze where task_id=?",t);
        for(long t:taskIds)db.update("delete from qc_it_workflow_task where task_id=?",t);
        for(long s:ownSubIds)db.update("delete from qc_it_submission_attachment where sub_id=?",s);
        // This fixture creates no attachments. Refuse to discard any unexpectedly attached
        // file/row, so a real user's file cannot be silently removed during cleanup.
        for(long t:taskIds)if(number("select count(*) from qc_it_attachment where task_id=?",t)!=0)
            throw new IllegalStateException("Unexpected attachment on own fixture; retain file and investigate task "+t);
        for(long s:ownSubIds)db.update("delete from qc_it_submission where sub_id=?",s);
        for(long t:taskIds)db.update("delete from qc_it_task where task_id=?",t);
        if(formId!=null)db.update("delete from qc_it_form_def where form_id=?",formId);
        if(ownYearFence && number("select count(*) from qc_it_workflow_task where assessment_year=2026")==0
                && number("select count(*) from qc_it_year_expected_task where assessment_year=2026")==0
                && number("select count(*) from qc_it_year_result where assessment_year=2026")==0)
            db.update("delete from qc_it_workflow_year where assessment_year=2026 and manifest_sealed_at is null and score_frozen_at is null");
        cleaned=true;
        for(long t:taskIds)if(number("select count(*) from qc_it_task where task_id=?",t)!=0||freezeCount(t)!=0||number("select count(*) from qc_it_workflow_task where task_id=?",t)!=0)cleaned=false;
        if(formId!=null&&number("select count(*) from qc_it_form_def where form_id=?",formId)!=0)cleaned=false;
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        Throwable primaryFailure=null;
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            if(number("select count(*) from information_schema.tables where table_schema=database() and table_name in ('qc_it_workflow_task','qc_it_task_freeze')")!=2)throw new IllegalStateException("Apply V2 migration first");
            if(number("select count(*) from qc_it_workflow_task")!=0||number("select count(*) from qc_it_task_freeze")!=0)
                throw new IllegalStateException("Existing V2 rows detected; refusing committed-fixture/global-scanner probe");
            areaGuarded=true;scoreBefore=scores();
            ownYearFence=number("select count(*) from qc_it_workflow_year where assessment_year=2026")==0;
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            workflow=context.getBean(QcWorkflowService.class);mapper=context.getBean(QcWorkflowMapper.class);submissions=context.getBean(IQcSubmissionService.class);
            transactionManager=context.getBean(PlatformTransactionManager.class);prepareClock();user(filler);at("2026-12-05T04:00:00Z");
            prefix="2026-fc"+System.currentTimeMillis()+"-";
            var setup=new TransactionTemplate(transactionManager);
            List<Long> fixtures=setup.execute(status->{
                createForm();long concurrent=fixtureTask("concurrent"),oldView=fixtureTask("old-view"),bad=fixtureTask("bad"),good=fixtureTask("good"),deadline=fixtureTask("deadline");
                deadlineSub=((Number)submissions.submit(deadline,"{\"answer\":true}",key(),revision(deadline)).get("subId")).longValue();
                return List.of(concurrent,oldView,bad,good,deadline);
            });
            long concurrent=fixtures.get(0),oldViewTask=fixtures.get(1),bad=fixtures.get(2),good=fixtures.get(3),deadline=fixtures.get(4);
            check("FC01 self-owned committed fixtures registered without touching legacy scores",()->taskIds.size()==5&&scoreBefore.equals(scores())&&number("select count(*) from qc_it_submission where task_id=?",deadline)==1);
            at("2026-12-10T16:00:00Z");
            var concurrentResults=freezeTogether(concurrent);
            check("FC02 two concurrent freezes return the same single persistent freeze",()->Objects.equals(concurrentResults.get(0).getFreezeId(),concurrentResults.get(1).getFreezeId())&&freezeCount(concurrent)==1);
            check("FC03 concurrent missing-material verdict retained once",()->"MISSING".equals(mapper.selectFreeze(concurrent).getFreezeReason())&&mapper.selectFreeze(concurrent).getFrozenSubId()==null&&mapper.selectFreeze(concurrent).getInitialDeduct().compareTo(new BigDecimal("0.75"))==0);
            OldView oldView=freezeFromOldReadView(oldViewTask);
            check("FC04 repeatable-read transaction genuinely keeps its old empty snapshot",()->oldView.missingBefore()&&oldView.staleAfterWriter());
            check("FC05 freeze uses current read despite old snapshot and returns committed record",()->oldView.readerId()==oldView.writerId()&&freezeCount(oldViewTask)==1&&oldView.readerId()==mapper.selectFreeze(oldViewTask).getFreezeId());
            long deadlineRevision=revision(deadline);
            check("FC06 submission at exact final cutoff rejected without new version",()->denied(()->{submissions.submit(deadline,"{\"answer\":true}",key(),deadlineRevision);return true;})&&number("select count(*) from qc_it_submission where task_id=?",deadline)==1&&revision(deadline)==deadlineRevision);
            check("FC07 withdrawal at exact final cutoff rejected without changing material",()->denied(()->{submissions.withdraw(deadline,deadlineSub,deadlineRevision);return true;})&&"已提交".equals(text("select status from qc_it_submission where sub_id=?",deadlineSub))&&revision(deadline)==deadlineRevision);
            QcTaskFreeze deadlineFreeze=workflow.freeze(deadline);
            check("FC08 freeze after denied cutoff mutations keeps the last submitted version",()->deadlineFreeze.getFrozenSubId()==deadlineSub&&"SUBMITTED".equals(deadlineFreeze.getFreezeReason())&&deadlineFreeze.getInitialDeduct().signum()==0&&"已冻结".equals(text("select status from qc_it_submission where sub_id=?",deadlineSub)));
            assertOnlyOwnWorkflowRows();
            db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?",RULE.replace("\"version\":2","\"version\":999"),bad);
            long badRevision=revision(bad);int firstPass=workflow.runReady(100);
            check("FC09 scanner continues a good task after another task fails",()->firstPass==1&&freezeCount(good)==1&&freezeCount(bad)==0);
            check("FC10 failed freeze is rolled back without task status or revision change",()->"待填报".equals(text("select status from qc_it_task where task_id=?",bad))&&revision(bad)==badRevision);
            long goodFreeze=mapper.selectFreeze(good).getFreezeId();
            db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?",RULE,bad);
            assertOnlyOwnWorkflowRows();int repairedPass=workflow.runReady(100);
            check("FC11 retry freezes repaired task without repeating successful task",()->repairedPass==1&&freezeCount(bad)==1&&mapper.selectFreeze(good).getFreezeId()==goodFreeze);
            long repairedFreeze=mapper.selectFreeze(bad).getFreezeId();assertOnlyOwnWorkflowRows();int emptyPass=workflow.runReady(100);
            check("FC12 repeated scanner run is empty and preserves both verdict IDs",()->emptyPass==0&&freezeCount(good)==1&&freezeCount(bad)==1&&mapper.selectFreeze(good).getFreezeId()==goodFreeze&&mapper.selectFreeze(bad).getFreezeId()==repairedFreeze);
            check("FC13 committed concurrency and retry tests never change legacy scores",()->scoreBefore.equals(scores()));
        }catch(Exception|Error failure){primaryFailure=failure;throw failure;}
        finally {
            try {
                for(var pool:executors)if(!pool.isTerminated())stop(pool);
                if(clockField!=null)clockField.set(clockTarget,previousClock);
                if(areaGuarded) {
                    cleanupOwnFixtures();
                    check("FC14 committed self-owned fixtures cleaned and legacy score baseline preserved",()->cleaned&&scoreBefore.equals(scores())&&number("select count(*) from qc_it_workflow_task")==0&&number("select count(*) from qc_it_task_freeze")==0);
                }
            }catch(Exception|Error cleanupFailure){if(primaryFailure!=null)primaryFailure.addSuppressed(cleanupFailure);else throw cleanupFailure;}
            finally {
                Files.writeString(root.resolve(".local/workflow-freeze-concurrency-results-20261204.json"),JSON.toJSONString(Map.of("checks",results,"own_committed_fixtures_removed",cleaned,"own_task_ids",taskIds,"physical_uploads_created",0,"scope","real cross-transaction freeze and RR current read plus scanner failure/retry; cutoff guards checked sequentially, not a submit/freeze or withdraw/freeze race"),JSONWriter.Feature.PrettyFormat));
                ThreadContext.unbindSubject();if(context!=null)context.close();
            }
        }
        System.out.println("SUMMARY "+results.size()+" V2 freeze concurrency/retry checks passed; committed own fixtures cleaned");
    }
}
