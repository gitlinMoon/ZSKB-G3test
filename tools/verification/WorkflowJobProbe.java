import java.nio.file.*;
import java.util.*;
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
import com.ca.report.it.domain.*;
import com.ca.report.it.job.QcWorkflowV2Job;
import com.ca.report.it.service.*;

/** Real callable worker, committed own fixtures, no account changes/uploads/legacy score changes.
 * Requires the whole V2 area to be empty before invoking global scanners. The scheduler stays off.
 * Only records created by this probe are removed, in foreign-key order, after execution. */
public class WorkflowJobProbe extends SubmissionVersionProbe {
    static final int YEAR=2097;
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final LocalDate OPEN=LocalDate.of(YEAR,1,1),DUE=LocalDate.of(YEAR,5,31);
    static final String RULE="{\"version\":2,\"missing_submission\":{\"points\":0.75,\"reason\":\"本批未提交\"},\"checks\":[]}";
    static final List<Long> ownTasks=new ArrayList<>();
    static final Set<Long> ownBatches=new HashSet<>();
    static final List<ClockBinding> clocks=new ArrayList<>();
    static final List<String> emptyTables=List.of("qc_it_workflow_task","qc_it_task_freeze","qc_it_sample_batch","qc_it_sample_member",
        "qc_it_sample_review_task","qc_it_sample_verdict","qc_it_workflow_year","qc_it_annual_collection","qc_it_annual_record","qc_it_annual_record_event",
        "qc_it_annual_snapshot_record","qc_it_annual_record_verdict","qc_it_year_expected_item","qc_it_year_expected_task","qc_it_year_result");
    static QcWorkflowService workflow;
    static QcSamplingService sampling;
    static QcYearService years;
    static QcWorkflowV2Job worker;
    static PlatformTransactionManager transactions;
    static String formId,scoreBefore;
    static boolean guarded,cleaned;
    record ClockBinding(Object bean,Field field,Clock oldValue) { }
    static java.util.Date day(LocalDate value){return java.util.Date.from(value.atStartOfDay(ZONE).toInstant());}
    static void bindClock(Object bean)throws Exception {
        Object target=bean;while(target instanceof Advised a)target=a.getTargetSource().getTarget();
        Field field=target.getClass().getDeclaredField("clock");field.setAccessible(true);clocks.add(new ClockBinding(target,field,(Clock)field.get(target)));
    }
    static void at(String instant)throws Exception {for(var c:clocks)c.field().set(c.bean(),Clock.fixed(Instant.parse(instant),ZoneOffset.UTC));}
    static String scores(){return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));}
    static void emptyGuard(){for(String table:emptyTables)if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing V2 data; global worker probe refused: "+table);}
    static long createTask(String label,boolean material){
        long id=task(label,20,"MMSQ");ownTasks.add(id);
        db.update("update qc_it_task set form_id=?,due_date=? where task_id=?",formId,java.sql.Date.valueOf(DUE),id);
        var config=new QcWorkflowTask();config.setTaskId(id);config.setWorkflowVersion(2);config.setAssessmentYear(YEAR);
        config.setOpeningDate(day(OPEN));config.setNormalDueDate(day(DUE));config.setLateEnabled(false);config.setGraceDays(0);
        config.setSourceKind("FORM");config.setPolicyVersion("V2");config.setInitialRuleJson(RULE);
        config.setFullScoreSnapshot(db.queryForObject("select score from qc_it_item where code='MMSQ'",BigDecimal.class));
        workflow.register(config);ownBatches.add(number("select batch_id from qc_it_sample_member where task_id=?",id));
        if(material)submissions.submit(id,"{\"answer\":true}",key(),revision(id));return id;
    }
    static void setup(){
        prefix=YEAR+"-wj"+UUID.randomUUID().toString().replace("-","").substring(0,7)+"-";
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            formId="F_V2JOB_"+UUID.randomUUID().toString().replace("-","").substring(0,8);
            String schema=JSONObject.of("fields",JSONArray.of(JSONObject.of("key","answer","type","boolean","label","任务编排检查","required",true))).toJSONString();
            db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"自动编排自有回归表单",schema);
            createTask("present",true);createTask("missing",false);
        });
    }
    static String ownState(){return JSON.toJSONString(JSONObject.of(
        "freezes",db.queryForList("select * from qc_it_task_freeze where task_id in (?,?) order by task_id",ownTasks.get(0),ownTasks.get(1)),
        "members",db.queryForList("select * from qc_it_sample_member where task_id in (?,?) order by task_id",ownTasks.get(0),ownTasks.get(1)),
        "reviews",db.queryForList("select r.* from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id in (?,?) order by r.review_task_id",ownTasks.get(0),ownTasks.get(1))));}
    static void cleanup(){
        if(ownTasks.isEmpty()&&formId==null){cleaned=true;return;}
        Set<Long> taskSet=new HashSet<>(ownTasks);
        for(long taskId:ownTasks){
            if(number("select count(*) from qc_it_attachment where task_id=?",taskId)!=0)throw new IllegalStateException("Unexpected attachment; retain fixture "+taskId);
            if(number("select count(*) from qc_it_year_expected_task where task_id=?",taskId)!=0)throw new IllegalStateException("Unexpected annual manifest; retain fixture "+taskId);
            ownBatches.addAll(db.queryForList("select batch_id from qc_it_sample_member where task_id=?",Long.class,taskId));
        }
        for(long batch:ownBatches)for(long task:db.queryForList("select task_id from qc_it_sample_member where batch_id=?",Long.class,batch))
            if(!taskSet.contains(task))throw new IllegalStateException("External task entered own batch; refusing cleanup "+batch);
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            for(long task:ownTasks){
                for(long review:db.queryForList("select r.review_task_id from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",Long.class,task)){
                    for(long verdict:db.queryForList("select verdict_id from qc_it_sample_verdict where review_task_id=? order by revision_no desc",Long.class,review))
                        db.update("delete from qc_it_sample_verdict where verdict_id=? and review_task_id=?",verdict,review);
                    db.update("delete from qc_it_sample_review_task where review_task_id=?",review);
                }
                db.update("delete from qc_it_sample_member where task_id=?",task);
                db.update("delete from qc_it_task_freeze where task_id=?",task);
                db.update("delete from qc_it_workflow_task where task_id=?",task);
                db.update("delete from qc_it_submission_attachment where sub_id in(select sub_id from qc_it_submission where task_id=?)",task);
                db.update("delete from qc_it_submission where task_id=?",task);db.update("delete from qc_it_task where task_id=?",task);
            }
            for(long batch:ownBatches)db.update("delete from qc_it_sample_batch where batch_id=? and not exists(select 1 from qc_it_sample_member where batch_id=?)",batch,batch);
            if(formId!=null)db.update("delete from qc_it_form_def where form_id=?",formId);
            if(number("select count(*) from qc_it_workflow_task where assessment_year=?",YEAR)==0
                && number("select count(*) from qc_it_year_expected_task where assessment_year=?",YEAR)==0
                && number("select count(*) from qc_it_year_result where assessment_year=?",YEAR)==0)
                db.update("delete from qc_it_workflow_year where assessment_year=? and manifest_sealed_at is null and score_frozen_at is null",YEAR);
            else throw new IllegalStateException("External target-year data appeared; refusing year cleanup");
        });
        cleaned=true;
        for(long task:ownTasks)if(number("select count(*) from qc_it_task where task_id=?",task)!=0)cleaned=false;
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";Throwable failure=null;
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try{
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            emptyGuard();guarded=true;scoreBefore=scores();
            if(number("select count(distinct u.user_id) from sys_user u join sys_user_role ur on ur.user_id=u.user_id join sys_role r on r.role_id=ur.role_id where u.user_id<>1 and u.status='0' and u.del_flag='0' and r.role_key='qc_admin' and r.status='0' and r.del_flag='0'")==0)
                throw new IllegalStateException("An existing enabled reviewer is required; probe will not create one");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");user(filler);
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);years=context.getBean(QcYearService.class);
            worker=context.getBean(QcWorkflowV2Job.class);submissions=context.getBean(IQcSubmissionService.class);transactions=context.getBean(PlatformTransactionManager.class);
            bindClock(workflow);bindClock(sampling);bindClock(years);at("2097-05-30T04:00:00Z");setup();
            check("WJ01 committed own batch has one valid material and one missing task before cutoff",()->ownTasks.size()==2&&ownBatches.size()==1&&number("select count(*) from qc_it_submission where task_id=?",ownTasks.get(0))==1&&number("select count(*) from qc_it_submission where task_id=?",ownTasks.get(1))==0&&number("select count(*) from qc_it_task_freeze")==0);
            if(number("select count(*) from qc_it_workflow_task")!=ownTasks.size()
                    || number("select count(*) from qc_it_sample_batch")!=ownBatches.size())throw new IllegalStateException("External V2 fixture appeared before global worker; refusing execution");
            at("2097-06-01T04:00:00Z");ThreadContext.unbindSubject();
            Map<String,Integer> first=worker.execute();
            check("WJ02 callable real worker freezes both and seals one sampling cohort",()->first.get("frozen")==2&&first.get("sampledCohorts")==1&&number("select count(*) from qc_it_task_freeze")==2&&number("select count(*) from qc_it_sample_batch where status='SEALED'")==1);
            long present=ownTasks.get(0),missing=ownTasks.get(1),batch=ownBatches.iterator().next();
            check("WJ03 one eligible material selects one enabled assigned reviewer while missing stays excluded",()->number("select count(*) from qc_it_sample_review_task r join sys_user u on u.user_id=r.reviewer_id where r.batch_id=? and r.status='PENDING' and r.reviewer_id<>1 and u.status='0' and u.del_flag='0'",batch)==1&&number("select count(*) from qc_it_sample_member where task_id=? and eligible=1 and selected=1",present)==1&&number("select count(*) from qc_it_sample_member where task_id=? and eligible=0 and selected=0",missing)==1);
            check("WJ04 missing task has explicit initial deduction without a fabricated submission",()->db.queryForObject("select initial_deduct from qc_it_task_freeze where task_id=?",BigDecimal.class,missing).compareTo(new BigDecimal("0.75"))==0&&number("select count(*) from qc_it_submission where task_id=?",missing)==0);
            check("WJ05 absence of explicit full-year manifest prevents automatic annual score sealing",()->first.get("sealedYears")==0&&number("select count(*) from qc_it_workflow_year where assessment_year=? and score_frozen_at is null and manifest_sealed_at is null",YEAR)==1&&number("select count(*) from qc_it_year_result where assessment_year=?",YEAR)==0);
            String unchanged=ownState();Map<String,Integer> second=worker.execute();
            check("WJ06 repeated real worker does not redraw, refreeze or reassign existing work",()->second.values().stream().allMatch(n->n==0)&&unchanged.equals(ownState()));
            check("WJ07 workflow execution leaves all legacy annual score rows unchanged",()->scoreBefore.equals(scores()));
        }catch(Throwable error){failure=error;throw error;}
        finally{
            try{
                if(guarded){cleanup();check("WJ08 all committed own fixtures removed; score baseline retained",()->{emptyGuard();return cleaned&&scoreBefore.equals(scores());});}
            }catch(Throwable cleanupFailure){if(failure!=null)failure.addSuppressed(cleanupFailure);else throw cleanupFailure;}
            finally{
                for(var clock:clocks)clock.field().set(clock.bean(),clock.oldValue());
                Files.writeString(root.resolve(".local/workflow-job-results-20261204.json"),JSONObject.of("checks",results,"ownTasks",ownTasks,"ownBatches",ownBatches,"cleaned",cleaned,"uploads",0,"accountChanges",false,"automaticScheduleEnabled",false,"realCallableWorker",true,"browserOrHttpLogin",false).toJSONString(JSONWriter.Feature.PrettyFormat));
                ThreadContext.unbindSubject();if(context!=null)context.close();
            }
        }
        System.out.println("SUMMARY "+results.size()+" real callable workflow job checks passed; own fixtures cleaned");
    }
}
