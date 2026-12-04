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
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;

/** Real committed, self-owned concurrency fixtures for sampled-review decisions.
 * Only an empty V2 area is accepted. No uploads, manual-test tasks or legacy scores
 * are modified. Own fixture rows are removed in FK order after all workers stop.
 * Authenticated Shiro principals are service-test identities, not browser logins. */
public class WorkflowReviewConcurrencyProbe extends SubmissionVersionProbe {
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final LocalDate DUE=LocalDate.of(2026,12,10);
    static final String RULE="{\"version\":2,\"missing_submission\":{\"points\":0.75,\"reason\":\"并发夹具缺报\"},\"checks\":[{\"op\":\"bool_false\",\"field\":\"answer\",\"per\":0.25,\"desc\":\"并发夹具自报选否\"}]}";
    static final List<Long> tasks=new ArrayList<>();
    static final List<ClockBinding> clocks=new ArrayList<>();
    static final List<ExecutorService> executors=new ArrayList<>();
    static QcWorkflowService workflow;
    static QcSamplingService sampling;
    static QcSampleReviewService reviewsV2;
    static QcSamplingMapper samples;
    static PlatformTransactionManager transactions;
    static String formId,scoreBefore;
    static long reviewerId,batchId;
    static boolean guarded,cleaned;
    static final List<Map<String,Object>> lockObservations=new ArrayList<>();
    static final List<Map<String,Object>> lockDiagnostics=new ArrayList<>();
    record ClockBinding(Object bean,Field field,Clock original) { }
    record Work(long reviewId,long reviewer,long taskId,long freezeId) { }
    record OldView(long initial,long stale,long writerRevision,String outcome) { }
    record FenceResult(boolean lockWaitObserved,String outcome) { }
    interface Action { void run() throws Exception; }

    static void bindClock(Object bean)throws Exception {
        Object target=bean;while(target instanceof Advised a)target=a.getTargetSource().getTarget();
        Field field=target.getClass().getDeclaredField("clock");field.setAccessible(true);clocks.add(new ClockBinding(target,field,(Clock)field.get(target)));
    }
    static void at(String value)throws Exception {for(var c:clocks)c.field().set(c.bean(),Clock.fixed(Instant.parse(value),ZoneOffset.UTC));}
    static java.util.Date day(LocalDate value){return java.util.Date.from(value.atStartOfDay(ZONE).toInstant());}
    static String scores(){return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));}
    static long rev(Work work){return number("select row_revision from qc_it_sample_review_task where review_task_id=?",work.reviewId());}
    static long verdictCount(Work work){return number("select count(*) from qc_it_sample_verdict where review_task_id=?",work.reviewId());}
    static Work work(Map<String,Object> row){return new Work(((Number)row.get("reviewTaskId")).longValue(),((Number)row.get("reviewerId")).longValue(),((Number)row.get("taskId")).longValue(),((Number)row.get("freezeId")).longValue());}
    static String call(long actor,Action action)throws Exception {
        user(actor);try{action.run();return "OK";}
        catch(com.ruoyi.common.exception.ServiceException|org.apache.shiro.authz.AuthorizationException e){return "DENIED";}
        finally{ThreadContext.unbindSubject();}
    }
    static ExecutorService pool(){var pool=Executors.newFixedThreadPool(2);executors.add(pool);return pool;}
    static void stop(ExecutorService pool)throws Exception {pool.shutdownNow();if(!pool.awaitTermination(5,TimeUnit.SECONDS))throw new IllegalStateException("Review worker did not stop; inspect fixtures before cleanup");}
    static List<String> race(Work work,Action first,Action second)throws Exception {
        var pool=pool();var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
        try {
            Callable<String> a=()->{ready.countDown();if(!start.await(15,TimeUnit.SECONDS))throw new TimeoutException("Start gate");return call(work.reviewer(),first);};
            Callable<String> b=()->{ready.countDown();if(!start.await(15,TimeUnit.SECONDS))throw new TimeoutException("Start gate");return call(work.reviewer(),second);};
            var left=pool.submit(a);var right=pool.submit(b);
            if(!ready.await(15,TimeUnit.SECONDS))throw new TimeoutException("Workers not ready");start.countDown();
            return List.of(left.get(25,TimeUnit.SECONDS),right.get(25,TimeUnit.SECONDS));
        }finally{start.countDown();stop(pool);}
    }
    static void decide(Work work,String amount,long revision,String request,String correction) {
        reviewsV2.decide(work.reviewId(),"扣分",new BigDecimal(amount),"并发夹具核验",null,correction,revision,request);
    }
    static QcWorkflowTask config(long taskId){
        var c=new QcWorkflowTask();c.setTaskId(taskId);c.setAssessmentYear(2026);c.setWorkflowVersion(2);c.setPolicyVersion("V2");c.setSourceKind("FORM");
        c.setOpeningDate(day(LocalDate.of(2026,12,1)));c.setNormalDueDate(day(DUE));c.setLateEnabled(false);c.setGraceDays(0);c.setInitialRuleJson(RULE);
        c.setFullScoreSnapshot(db.queryForObject("select score from qc_it_item where code='MMSQ'",BigDecimal.class));return c;
    }
    static void setup()throws Exception {
        new TransactionTemplate(transactions).executeWithoutResult(tx->{try {
            String login="v2rc_"+UUID.randomUUID().toString().replace("-","").substring(0,15);
            db.update("insert into sys_user(login_name,user_name,status,del_flag,create_by) values(?,?,'0','0','v2-review-concurrency')",login,login);
            reviewerId=number("select user_id from sys_user where login_name=?",login);
            db.update("insert into sys_user_role(user_id,role_id) select ?,role_id from sys_role where role_key='qc_admin' and status='0' and del_flag='0'",reviewerId);
            formId="F_V2RC_"+UUID.randomUUID().toString().replace("-","").substring(0,8);
            String schema="{\"fields\":[{\"key\":\"answer\",\"label\":\"并发夹具回答\",\"type\":\"boolean\",\"required\":true}]}";
            db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"V2并发复核自有夹具",schema);
            at("2026-12-05T04:00:00Z");user(filler);
            for(int i=0;i<2;i++){
                long t=task("sample-review-race-"+i,20,"MMSQ");tasks.add(t);
                db.update("update qc_it_task set form_id=?,due_date=? where task_id=?",formId,java.sql.Date.valueOf(DUE),t);
                workflow.register(config(t));submissions.submit(t,"{\"answer\":false}",key(),revision(t));
            }
            at("2026-12-11T04:00:00Z");for(long t:tasks)workflow.freeze(t);
            var batch=sampling.sampleCohort("V2",workflow.window(tasks.get(0)).getFinalEndAt());batchId=batch.getBatchId();
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    static List<Work> works(){
        var rows=db.queryForList("select r.review_task_id as reviewTaskId,r.reviewer_id as reviewerId,f.task_id as taskId,r.freeze_id as freezeId from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where r.batch_id=? order by r.review_task_id",batchId);
        return rows.stream().map(WorkflowReviewConcurrencyProbe::work).toList();
    }
    static OldView staleReadRace(Work work)throws Exception {
        var pool=pool();var snapshotReady=new CountDownLatch(1);var writerDone=new CountDownLatch(1);long previous=rev(work);
        try {
            var reader=pool.submit(()->{
                user(work.reviewer());try {
                    var transaction=new TransactionTemplate(transactions);transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);transaction.setTimeout(20);
                    return transaction.execute(status->{try {
                        long initial=samples.selectReviewTask(work.reviewId()).getRowRevision();snapshotReady.countDown();
                        if(!writerDone.await(15,TimeUnit.SECONDS))throw new IllegalStateException("Writer did not finish");
                        long stale=number("select row_revision from qc_it_sample_review_task where review_task_id=?",work.reviewId());
                        String result;try{decide(work,"0.90",initial,key(),"旧读视图更正尝试");result="OK";}
                        catch(com.ruoyi.common.exception.ServiceException e){result="DENIED";}
                        return new OldView(initial,stale,previous+1,result);
                    }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}finally{status.setRollbackOnly();}});
                }finally{ThreadContext.unbindSubject();}
            });
            var writer=pool.submit(()->{try{
                if(!snapshotReady.await(15,TimeUnit.SECONDS))throw new TimeoutException("Reader did not create old snapshot");
                return call(work.reviewer(),()->decide(work,"0.70",previous,key(),"有效新一轮更正"));
            }finally{writerDone.countDown();}});
            if(!"OK".equals(writer.get(25,TimeUnit.SECONDS)))throw new AssertionError("Writer unexpectedly rejected");
            return reader.get(25,TimeUnit.SECONDS);
        }finally{snapshotReady.countDown();writerDone.countDown();stop(pool);}
    }
    static FenceResult freezeVersusDecision(Work work)throws Exception {
        var pool=pool();var locked=new CountDownLatch(1);var release=new CountDownLatch(1);
        var decisionConnectionReady=new CountDownLatch(1);var decisionConnection=new AtomicLong();long revision=rev(work);
        try {
            var freezer=pool.submit(()->new TransactionTemplate(transactions).execute(status->{
                db.queryForList("select assessment_year from qc_it_workflow_year where assessment_year=2026 for update");
                db.update("update qc_it_workflow_year set score_frozen_at=? where assessment_year=2026",java.sql.Timestamp.from(Instant.parse("2026-12-31T16:00:00Z")));
                locked.countDown();try{if(!release.await(15,TimeUnit.SECONDS))throw new IllegalStateException("Decision did not reach year fence");}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}return true;
            }));
            if(!locked.await(15,TimeUnit.SECONDS))throw new TimeoutException("Year lock not acquired");
            var decision=pool.submit(()->call(work.reviewer(),()->new TransactionTemplate(transactions).executeWithoutResult(status->{
                // Capture the exact transaction-bound connection, not an unrelated pool lease.
                decisionConnection.set(number("select connection_id()"));decisionConnectionReady.countDown();
                try { decide(work,"0.80",revision,key(),"年度封分并发更正尝试"); }
                finally { status.setRollbackOnly(); }
            })));
            if(!decisionConnectionReady.await(10,TimeUnit.SECONDS))throw new TimeoutException("Decision connection not ready");
            boolean waited=false;long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            // Let InnoDB's transaction metadata snapshot advance before its first read.
            Thread.sleep(250);
            while(System.nanoTime()<until&&!decision.isDone()){
                // MySQL 5.7 may expose waits before the innodb_locks join catches up.
                // Require the exact decision transaction AND the year-table statement;
                // elapsed execution time or an unrelated global lock wait is insufficient.
                var waiting=db.queryForList("select trx_mysql_thread_id as connectionId,trx_state as state,trx_query as statement from information_schema.innodb_trx where trx_mysql_thread_id=? and trx_state='LOCK WAIT' and trx_query like '%qc_it_workflow_year%'",decisionConnection.get());
                if(!waiting.isEmpty()){lockObservations.addAll(waiting);waited=true;break;}
                // The InnoDB monitor is a separate live source if INFORMATION_SCHEMA's
                // transaction snapshot is stale. Retain ONLY this fixture's transaction.
                var monitorRows=db.queryForList("show engine innodb status");
                if(!monitorRows.isEmpty()){
                    String monitor=Objects.toString(monitorRows.get(0).get("Status"),"");
                    var sections=Pattern.compile("(?s)---TRANSACTION.*?(?=---TRANSACTION|\\n[-]{8}\\n|\\z)").matcher(monitor);
                    while(sections.find()){
                        String section=sections.group();
                        if(section.contains("MySQL thread id "+decisionConnection.get()+",")&&section.contains("LOCK WAIT")&&section.contains("qc_it_workflow_year")){
                            lockObservations.add(Map.of("connectionId",decisionConnection.get(),"source","SHOW ENGINE INNODB STATUS","transaction",section));waited=true;break;
                        }
                    }
                    if(waited)break;
                }
                Thread.sleep(250);
            }
            if(!waited){
                // Preserve only this fixture's connection diagnostics; no unrelated SQL.
                lockDiagnostics.addAll(db.queryForList("select trx_mysql_thread_id as connectionId,trx_state as state,trx_query as statement from information_schema.innodb_trx where trx_mysql_thread_id=?",decisionConnection.get()));
                lockDiagnostics.addAll(db.queryForList("select id as connectionId,state,info as statement from information_schema.processlist where id=?",decisionConnection.get()));
            }
            release.countDown();if(!freezer.get(20,TimeUnit.SECONDS))throw new AssertionError("Freeze fence did not commit");
            return new FenceResult(waited,decision.get(25,TimeUnit.SECONDS));
        }finally{locked.countDown();release.countDown();stop(pool);}
    }
    static void cleanup(){
        for(long t:tasks){
            var ids=db.queryForList("select r.review_task_id from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",Long.class,t);
            for(long r:ids)for(long verdict:db.queryForList("select verdict_id from qc_it_sample_verdict where review_task_id=? order by revision_no desc",Long.class,r))db.update("delete from qc_it_sample_verdict where verdict_id=?",verdict);
            for(long r:ids)db.update("delete from qc_it_sample_review_task where review_task_id=?",r);
            db.update("delete from qc_it_sample_member where task_id=?",t);
            db.update("delete from qc_it_task_freeze where task_id=?",t);
            db.update("delete from qc_it_workflow_task where task_id=?",t);
            if(number("select count(*) from qc_it_attachment where task_id=?",t)!=0)throw new IllegalStateException("Unexpected attachment on own upload-free fixture; retain and inspect task "+t);
            db.update("delete from qc_it_submission_attachment where sub_id in(select sub_id from qc_it_submission where task_id=?)",t);
            db.update("delete from qc_it_submission where task_id=?",t);db.update("delete from qc_it_task where task_id=?",t);
        }
        if(batchId!=0){
            if(number("select count(*) from qc_it_sample_member where batch_id=?",batchId)!=0||number("select count(*) from qc_it_sample_review_task where batch_id=?",batchId)!=0)throw new IllegalStateException("Unexpected external batch membership; retain batch "+batchId);
            db.update("delete from qc_it_sample_batch where batch_id=?",batchId);
        }
        if(formId!=null)db.update("delete from qc_it_form_def where form_id=?",formId);
        if(reviewerId!=0){
            if(number("select count(*) from qc_it_sample_review_task where reviewer_id=?",reviewerId)!=0)throw new IllegalStateException("Unexpected external review assignment; retain reviewer "+reviewerId);
            db.update("delete from sys_user_role where user_id=?",reviewerId);db.update("delete from sys_user where user_id=?",reviewerId);
        }
        if(number("select count(*) from qc_it_workflow_task where assessment_year=2026")==0)db.update("delete from qc_it_workflow_year where assessment_year=2026");
        else throw new IllegalStateException("External year workflow appeared; retain annual fence and inspect");
        cleaned=true;
        for(long t:tasks)if(number("select count(*) from qc_it_task where task_id=?",t)!=0)cleaned=false;
    }
    static void emptyGuard(){
        for(String table:List.of("qc_it_workflow_task","qc_it_task_freeze","qc_it_sample_batch","qc_it_sample_member","qc_it_sample_review_task","qc_it_sample_verdict","qc_it_workflow_year"))
            if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing V2 rows; refuse global committed concurrency fixtures: "+table);
        guarded=true;
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";Throwable failure=null;
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");emptyGuard();
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);reviewsV2=context.getBean(QcSampleReviewService.class);samples=context.getBean(QcSamplingMapper.class);submissions=context.getBean(IQcSubmissionService.class);transactions=context.getBean(PlatformTransactionManager.class);
            bindClock(workflow);bindClock(sampling);bindClock(reviewsV2);scoreBefore=scores();setup();var work=works();
            check("RC01 two eligible tasks create ceil60%=2 distinct assigned review tasks",()->work.size()==2&&work.stream().allMatch(w->w.reviewer()!=1));
            Work different=work.get(0),retry=work.get(1);
            var differentOutcomes=race(different,()->decide(different,"0.40",0,key(),null),()->decide(different,"0.50",0,key(),null));
            check("RC02 competing different verdicts at same revision have exactly one winner",()->Collections.frequency(differentOutcomes,"OK")==1&&Collections.frequency(differentOutcomes,"DENIED")==1&&verdictCount(different)==1&&rev(different)==1);
            String request=key();var retryOutcomes=race(retry,()->decide(retry,"0.60",0,request,null),()->decide(retry,"0.60",0,request,null));
            check("RC03 simultaneous identical request succeeds twice with one immutable verdict",()->retryOutcomes.equals(List.of("OK","OK"))&&verdictCount(retry)==1&&rev(retry)==1&&number("select count(*) from qc_it_sample_verdict where review_task_id=? and request_key=?",retry.reviewId(),request)==1);
            OldView old=staleReadRace(retry);
            check("RC04 real RR snapshot remains at old revision after newer writer commits",()->old.initial()==1&&old.stale()==1&&old.writerRevision()==2);
            check("RC05 stale RR reader cannot overwrite newer current verdict",()->"DENIED".equals(old.outcome())&&rev(retry)==2&&verdictCount(retry)==2&&db.queryForObject("select effective_deduct from qc_it_sample_review_task where review_task_id=?",BigDecimal.class,retry.reviewId()).compareTo(new BigDecimal("0.70"))==0);
            long count=verdictCount(different),revision=rev(different);FenceResult fence=freezeVersusDecision(different);
            check("RC06 annual sealing and decision actually contend on the database year fence",()->fence.lockWaitObserved());
            check("RC07 decision resumes after annual freeze and refuses without appending verdict",()->"DENIED".equals(fence.outcome())&&rev(different)==revision&&verdictCount(different)==count&&number("select count(*) from qc_it_workflow_year where assessment_year=2026 and score_frozen_at is not null")==1);
            check("RC08 concurrency never changes frozen initial data or legacy annual scores",()->scores().equals(scoreBefore)&&number("select count(*) from qc_it_task_freeze where initial_deduct=0.25 and task_id in (?,?)",tasks.get(0),tasks.get(1))==2);
            cleanup();
            check("RC09 own committed fixtures and year fence are fully removed",()->{emptyGuard();return cleaned;});
            check("RC10 original annual score rows remain byte-equivalent in result serialization",()->scoreBefore.equals(scores()));
            System.out.println("SUMMARY "+results.size()+" real concurrent sampled-review checks passed; own fixtures cleaned");
        }catch(Throwable error){failure=error;throw error;}
        finally {
            for(var e:executors){e.shutdownNow();if(!e.awaitTermination(5,TimeUnit.SECONDS))throw new IllegalStateException("Workers still active; no cleanup attempted");}
            if(guarded&&!cleaned)try{cleanup();}catch(Throwable error){if(failure!=null)failure.addSuppressed(error);else throw error;}
            for(var c:clocks)c.field().set(c.bean(),c.original());
            Files.writeString(root.resolve(".local/workflow-review-concurrency-results-20261204.json"),JSONObject.of("results",results,"ownTasks",tasks,"ownReviewer",reviewerId,"ownBatch",batchId,"cleaned",cleaned,"yearFenceLockObservations",lockObservations,"yearFenceDiagnostics",lockDiagnostics,"noUploads",true,"browserOrLoginFilterChain",false).toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
    }
}
