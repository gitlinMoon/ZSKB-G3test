import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.math.BigDecimal;
import java.time.*;
import java.lang.reflect.Field;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.aop.framework.Advised;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.exception.ServiceException;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.QcSamplingMapper;
import com.ca.report.it.service.*;

/** Real cross-transaction sampling checks with committed, self-owned fixtures.
 * Refuses any pre-existing V2 task/cohort/review data. Uses no uploads or reviewer edits.
 * Cleanup deletes only this probe's recorded IDs and refuses a batch containing external tasks.
 * The forced final-freeze overlap holds a task lock until sampling returns; an incomplete pool
 * must be rejected without requesting that task lock. This is not a submit/freeze race test. */
public class WorkflowSamplingConcurrencyProbe extends SubmissionVersionProbe {
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final LocalDate OPEN=LocalDate.of(2026,12,1),DUE=LocalDate.of(2026,12,8),RACE_DUE=LocalDate.of(2026,12,9);
    static final String RULE="{\"version\":2,\"missing_submission\":{\"points\":0.75,\"reason\":\"抽样并发夹具缺报\"},\"checks\":[]}";
    static final List<Long> ownTasks=new ArrayList<>();
    static final Set<Long> ownBatches=new LinkedHashSet<>();
    static final List<ExecutorService> executors=new ArrayList<>();
    static final List<ClockBinding> clocks=new ArrayList<>();
    static QcWorkflowService workflow;
    static QcSamplingService sampling;
    static QcSamplingMapper mapper;
    static PlatformTransactionManager transactionManager;
    static String formId,scoreBefore;
    static boolean areaGuarded,cleaned;
    static boolean ownYearFence;
    record ClockBinding(Object bean,Field field,Clock previous) { }
    record Overlap(String sampleOutcome,long freezeId) { }

    static java.util.Date date(LocalDate value){return java.util.Date.from(value.atStartOfDay(ZONE).toInstant());}
    static java.util.Date finalEnd(LocalDate due){return date(due.plusDays(1));}
    static String scores(){return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));}
    static void bindClock(Object bean)throws Exception {
        Object target=bean;while(target instanceof Advised advised)target=advised.getTargetSource().getTarget();
        Field field=target.getClass().getDeclaredField("clock");field.setAccessible(true);
        clocks.add(new ClockBinding(target,field,(Clock)field.get(target)));
    }
    static void at(String instant)throws Exception {
        Clock value=Clock.fixed(Instant.parse(instant),ZoneOffset.UTC);
        for(var binding:clocks)binding.field().set(binding.bean(),value);
    }
    static void createForm() {
        formId="F_V2SC_"+UUID.randomUUID().toString().replace("-","").substring(0,8);
        String schema=JSONObject.of("fields",JSONArray.of(JSONObject.of("key","answer","label","回归回答","type","boolean","required",true))).toJSONString();
        db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"V2抽样并发自有夹具",schema);
    }
    static QcWorkflowTask config(long taskId,LocalDate due) {
        var config=new QcWorkflowTask();config.setTaskId(taskId);config.setWorkflowVersion(2);config.setAssessmentYear(2026);
        config.setOpeningDate(date(OPEN));config.setNormalDueDate(date(due));config.setLateEnabled(false);config.setGraceDays(0);
        config.setSourceKind("FORM");config.setPolicyVersion("V2");config.setInitialRuleJson(RULE);
        config.setFullScoreSnapshot(db.queryForObject("select score from qc_it_item where code='MMSQ'",BigDecimal.class));return config;
    }
    static long newTask(String label,LocalDate due,boolean register,boolean material) {
        long id=task(label,20,"MMSQ");ownTasks.add(id);
        db.update("update qc_it_task set form_id=?,due_date=? where task_id=?",formId,java.sql.Date.valueOf(due),id);
        if(register) {
            workflow.register(config(id,due));
            long batch=number("select batch_id from qc_it_sample_member where task_id=?",id);ownBatches.add(batch);
        }
        if(material)submissions.submit(id,"{\"answer\":true}",key(),revision(id));
        return id;
    }
    static String roster(long batchId){return JSON.toJSONString(db.queryForList("select member_id,task_id,freeze_id,eligible,selected from qc_it_sample_member where batch_id=? order by task_id",batchId));}
    static String reviewRows(long batchId){return JSON.toJSONString(db.queryForList("select * from qc_it_sample_review_task where batch_id=? order by review_task_id",batchId));}
    static ExecutorService pair(){var pool=Executors.newFixedThreadPool(2);executors.add(pool);return pool;}
    static void stop(ExecutorService pool)throws Exception {
        pool.shutdownNow();if(!pool.awaitTermination(5,TimeUnit.SECONDS))throw new IllegalStateException("Sampling worker did not stop; inspect fixtures before cleanup");
    }
    static List<QcSampleBatch> sampleTogether(LocalDate due)throws Exception {
        var pool=pair();var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
        Callable<QcSampleBatch> operation=()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new TimeoutException("Sampling start gate");return sampling.sampleCohort("V2",finalEnd(due));};
        try {
            var first=pool.submit(operation);var second=pool.submit(operation);
            if(!ready.await(10,TimeUnit.SECONDS))throw new TimeoutException("Sampling workers were not ready");
            start.countDown();return List.of(first.get(25,TimeUnit.SECONDS),second.get(25,TimeUnit.SECONDS));
        }finally{start.countDown();stop(pool);}
    }
    static Overlap sampleOverlapsFinalFreeze(long taskId)throws Exception {
        var pool=pair();var taskLocked=new CountDownLatch(1);var sampleFinished=new CountDownLatch(1);
        try {
            var freezer=pool.submit(()->{
                var transaction=new TransactionTemplate(transactionManager);transaction.setTimeout(20);
                return transaction.execute(status->{
                    db.queryForObject("select task_id from qc_it_task where task_id=? for update",Long.class,taskId);
                    taskLocked.countDown();
                    try{if(!sampleFinished.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Sampling waited for a task lock; possible reverse lock order");}
                    catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
                    return workflow.freeze(taskId).getFreezeId();
                });
            });
            var sampler=pool.submit(()->{
                try {
                    if(!taskLocked.await(10,TimeUnit.SECONDS))throw new TimeoutException("Final task was not locked");
                    try {sampling.sampleCohort("V2",finalEnd(RACE_DUE));return "UNEXPECTED_SEAL";}
                    catch(ServiceException expected){
                        if(!expected.getMessage().contains("未完成冻结初判"))throw expected;
                        return "INCOMPLETE_REJECTED";
                    }
                }finally{sampleFinished.countDown();}
            });
            String outcome=sampler.get(25,TimeUnit.SECONDS);long frozen=freezer.get(25,TimeUnit.SECONDS);
            return new Overlap(outcome,frozen);
        }finally{taskLocked.countDown();sampleFinished.countDown();stop(pool);}
    }
    static void guardEmpty() {
        for(String table:List.of("qc_it_workflow_task","qc_it_task_freeze","qc_it_sample_batch","qc_it_sample_member","qc_it_sample_review_task","qc_it_sample_verdict"))
            if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing V2 data; refusing committed sampling fixtures: "+table);
    }
    static void cleanupOwn() {
        if(ownTasks.isEmpty()&&formId==null){cleaned=true;return;}
        var ownFreezes=new ArrayList<Long>();var ownReviews=new ArrayList<Long>();var ownSubmissions=new ArrayList<Long>();
        var tasks=new HashSet<>(ownTasks);
        for(long taskId:ownTasks) {
            if(number("select count(*) from qc_it_attachment where task_id=?",taskId)!=0)
                throw new IllegalStateException("Unexpected attachment on own fixture; refusing cleanup of task "+taskId);
            ownBatches.addAll(db.queryForList("select batch_id from qc_it_sample_member where task_id=?",Long.class,taskId));
            ownFreezes.addAll(db.queryForList("select freeze_id from qc_it_task_freeze where task_id=?",Long.class,taskId));
            ownSubmissions.addAll(db.queryForList("select sub_id from qc_it_submission where task_id=?",Long.class,taskId));
        }
        for(long batchId:ownBatches)for(long taskId:db.queryForList("select task_id from qc_it_sample_member where batch_id=?",Long.class,batchId))
            if(!tasks.contains(taskId))throw new IllegalStateException("External member in own batch "+batchId+"; refusing destructive cleanup");
        for(long freezeId:ownFreezes)ownReviews.addAll(db.queryForList("select review_task_id from qc_it_sample_review_task where freeze_id=?",Long.class,freezeId));
        var transaction=new TransactionTemplate(transactionManager);
        transaction.execute(status->{
            for(long reviewId:ownReviews) {
                // Previous-verdict self-FK requires newest-first deletion, even if someone reviewed a fixture.
                for(long verdictId:db.queryForList("select verdict_id from qc_it_sample_verdict where review_task_id=? order by revision_no desc",Long.class,reviewId))
                    db.update("delete from qc_it_sample_verdict where verdict_id=? and review_task_id=?",verdictId,reviewId);
                db.update("delete from qc_it_sample_review_task where review_task_id=?",reviewId);
            }
            for(long taskId:ownTasks)db.update("delete from qc_it_sample_member where task_id=?",taskId);
            for(long taskId:ownTasks)db.update("delete from qc_it_task_freeze where task_id=?",taskId);
            for(long taskId:ownTasks)db.update("delete from qc_it_workflow_task where task_id=?",taskId);
            for(long subId:ownSubmissions)db.update("delete from qc_it_submission_attachment where sub_id=?",subId);
            for(long subId:ownSubmissions)db.update("delete from qc_it_submission where sub_id=?",subId);
            for(long taskId:ownTasks)db.update("delete from qc_it_task where task_id=?",taskId);
            for(long batchId:ownBatches)db.update("delete from qc_it_sample_batch where batch_id=? and not exists(select 1 from qc_it_sample_member where batch_id=?)",batchId,batchId);
            if(formId!=null)db.update("delete from qc_it_form_def where form_id=?",formId);
            return null;
        });
        if(ownYearFence && number("select count(*) from qc_it_workflow_task where assessment_year=2026")==0
                && number("select count(*) from qc_it_year_expected_task where assessment_year=2026")==0
                && number("select count(*) from qc_it_year_result where assessment_year=2026")==0)
            db.update("delete from qc_it_workflow_year where assessment_year=2026 and manifest_sealed_at is null and score_frozen_at is null");
        cleaned=true;
        for(long taskId:ownTasks)if(number("select count(*) from qc_it_task where task_id=?",taskId)!=0)cleaned=false;
        for(long batchId:ownBatches)if(number("select count(*) from qc_it_sample_batch where batch_id=?",batchId)!=0)cleaned=false;
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        Throwable primaryFailure=null;
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            guardEmpty();areaGuarded=true;scoreBefore=scores();
            ownYearFence=number("select count(*) from qc_it_workflow_year where assessment_year=2026")==0;
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);mapper=context.getBean(QcSamplingMapper.class);
            submissions=context.getBean(IQcSubmissionService.class);transactionManager=context.getBean(PlatformTransactionManager.class);
            bindClock(workflow);bindClock(sampling);at("2026-12-05T04:00:00Z");user(filler);
            prefix="2026-sc"+System.currentTimeMillis()+"-";
            var transaction=new TransactionTemplate(transactionManager);
            var fixtures=transaction.execute(status->{
                createForm();var ids=new ArrayList<Long>();
                for(int n=0;n<5;n++)ids.add(newTask("first-material-"+n,DUE,true,true));
                ids.add(newTask("first-missing",DUE,true,false));
                ids.add(newTask("race-ready",RACE_DUE,true,true));
                ids.add(newTask("race-final",RACE_DUE,true,true));
                return ids;
            });
            long firstBatch=number("select batch_id from qc_it_sample_member where task_id=?",fixtures.get(0));
            long raceBatch=number("select batch_id from qc_it_sample_member where task_id=?",fixtures.get(6));
            check("SC01 committed fixtures have complete OPEN rosters without legacy score writes",()->ownTasks.size()==8&&number("select count(*) from qc_it_sample_member")==8&&number("select count(*) from qc_it_sample_batch where status='OPEN'")==2&&scoreBefore.equals(scores()));
            at("2026-12-10T16:00:00Z");
            for(int n=0;n<6;n++)workflow.freeze(fixtures.get(n));
            workflow.freeze(fixtures.get(6));
            var concurrent=sampleTogether(DUE);var first=concurrent.get(0);var second=concurrent.get(1);
            check("SC02 concurrent draws return one batch and one seed",()->Objects.equals(first.getBatchId(),second.getBatchId())&&first.getBatchId()==firstBatch&&Objects.equals(first.getSeed(),second.getSeed())&&Objects.equals(first.getPopulationHash(),second.getPopulationHash()));
            check("SC03 five eligible plus one missing produces exactly three selected reviews",()->first.getRegisteredSize()==6&&first.getPopulationSize()==5&&first.getSampleSize()==3&&number("select count(*) from qc_it_sample_member where batch_id=?",firstBatch)==6&&number("select count(*) from qc_it_sample_member where batch_id=? and selected=1",firstBatch)==3&&number("select count(*) from qc_it_sample_review_task where batch_id=?",firstBatch)==3);
            check("SC04 missing material remains in audit roster and cannot be selected",()->number("select count(*) from qc_it_sample_member where task_id=? and eligible=0 and selected=0 and freeze_id is not null",fixtures.get(5))==1);
            String firstRoster=roster(firstBatch),firstReviews=reviewRows(firstBatch);
            sampling.sampleCohort("V2",finalEnd(DUE));
            check("SC05 retry preserves every selected member and assigned review row",()->firstRoster.equals(roster(firstBatch))&&firstReviews.equals(reviewRows(firstBatch)));
            Overlap overlap=sampleOverlapsFinalFreeze(fixtures.get(7));
            check("SC06 incomplete sampling returns while final task is held by another transaction",()->"INCOMPLETE_REJECTED".equals(overlap.sampleOutcome())&&overlap.freezeId()>0);
            check("SC07 failed overlapping draw leaves OPEN roster with no partial selection or reviews",()->"OPEN".equals(text("select status from qc_it_sample_batch where batch_id=?",raceBatch))&&number("select count(*) from qc_it_sample_member where batch_id=? and freeze_id is not null",raceBatch)==0&&number("select count(*) from qc_it_sample_review_task where batch_id=?",raceBatch)==0);
            var completed=sampling.sampleCohort("V2",finalEnd(RACE_DUE));
            check("SC08 retry after final freeze seals exactly two eligible reviews without deadlock",()->completed.getBatchId()==raceBatch&&completed.getRegisteredSize()==2&&completed.getPopulationSize()==2&&completed.getSampleSize()==2&&number("select count(*) from qc_it_sample_review_task where batch_id=?",raceBatch)==2);
            long late=newTask("sealed-late-registration",DUE,false,false);long beforeMembers=number("select count(*) from qc_it_sample_member where batch_id=?",firstBatch);
            check("SC09 sealed cohort refuses late registration without adding workflow or roster rows",()->denied(()->{workflow.register(config(late,DUE));return true;})&&number("select count(*) from qc_it_workflow_task where task_id=?",late)==0&&number("select count(*) from qc_it_sample_member where task_id=?",late)==0&&number("select count(*) from qc_it_sample_member where batch_id=?",firstBatch)==beforeMembers&&firstRoster.equals(roster(firstBatch)));
            check("SC10 committed sampling and freeze overlap leave legacy scores unchanged",()->scoreBefore.equals(scores()));
        }catch(Exception|Error failure){primaryFailure=failure;throw failure;}
        finally {
            try {
                for(var pool:executors)if(!pool.isTerminated())stop(pool);
                for(var binding:clocks)binding.field().set(binding.bean(),binding.previous());
                if(areaGuarded) {
                    cleanupOwn();
                    check("SC11 all committed own fixtures removed and original score baseline retained",()->cleaned&&scoreBefore.equals(scores())&&number("select count(*) from qc_it_workflow_task")==0&&number("select count(*) from qc_it_task_freeze")==0&&number("select count(*) from qc_it_sample_batch")==0&&number("select count(*) from qc_it_sample_member")==0&&number("select count(*) from qc_it_sample_review_task")==0);
                }
            }catch(Exception|Error cleanupFailure){if(primaryFailure!=null)primaryFailure.addSuppressed(cleanupFailure);else throw cleanupFailure;}
            finally {
                Files.writeString(root.resolve(".local/workflow-sampling-concurrency-results-20261204.json"),JSON.toJSONString(Map.of("checks",results,"own_committed_fixtures_removed",cleaned,"own_task_ids",ownTasks,"own_batch_ids",ownBatches,"physical_uploads_created",0,"scope","real committed cross-transaction same-cohort sampling, final-freeze overlap and late-registration rejection; no HTTP login/browser or submit/freeze race"),JSONWriter.Feature.PrettyFormat));
                ThreadContext.unbindSubject();if(context!=null)context.close();
            }
        }
        System.out.println("SUMMARY "+results.size()+" sampling concurrency checks passed; own committed fixtures cleaned");
    }
}
