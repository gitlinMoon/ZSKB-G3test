import java.nio.file.*;
import java.util.*;
import java.math.BigDecimal;
import java.time.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;

/** Explicit dynamic-year plan/receipt/registration/correction probe.
 * Uses the full existing enabled org-item cross-product without changing its scope.
 * Every fixture, source receipt and result rolls back in one RC transaction.
 * Source-specific ZGZL policy generation, browser use and concurrent stress are not claimed. */
public class DynamicYearObligationProbe extends AnnualYearControlProbe {
    static final LocalDate FIXED_DUE=LocalDate.of(YEAR,5,31);
    static final LocalDate SHARED_DUE=LocalDate.of(YEAR,7,1);
    static final String ZERO_RULE="{\"version\":2,\"missing_submission\":{\"points\":0,\"reason\":\"自有夹具无缺报罚分\"},\"checks\":[]}";
    static final String ANSWER_RULE="{\"version\":2,\"missing_submission\":{\"points\":0,\"reason\":\"自有夹具\"},\"checks\":[{\"op\":\"bool_false\",\"field\":\"answer\",\"per\":0.50,\"desc\":\"已明确选否\"}]}";
    static long zgzl,sourceEvent,obligation,dynamicTask,deferred,secondSource,sharedValidTask;
    static final List<Long> sharedDueTasks=new ArrayList<>();
    static String initialHash;

    static long event(String kind,long version){return number("select event_id from qc_it_dynamic_source_event where source_kind=? and source_version_id=?",kind,version);}
    static long currentVerdict(){return number("select effective_verdict_id from qc_it_sample_review_task where review_task_id=?",pendingReview);}
    static void fixture()throws Exception{
        ownTasks.clear();plans.clear();stageTasks.clear();scoredTasks.clear();sharedDueTasks.clear();
        at("2098-01-10T04:00:00Z");
        formId="F_DY_"+UUID.randomUUID().toString().replace("-","").substring(0,9);
        db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"动态年度自有夹具","{\"fields\":[{\"key\":\"answer\",\"type\":\"boolean\",\"label\":\"明确回答\",\"required\":true}]}");
        orgs=db.queryForList("select org_id as orgId,org_code as orgCode from qc_it_org where status='0' order by org_id");
        items=db.queryForList("select item_id as itemId,code,score from qc_it_item where status='0' order by item_id");
        if(orgs.isEmpty()||items.isEmpty())throw new IllegalStateException("Missing full enabled domain");
        zgzl=n(items.stream().filter(i->"ZGZL".equals(i.get("code"))).findFirst().orElseThrow(),"itemId");
        for(var item:items)plans.add(new QcExpectedItemPlan(n(item,"itemId"),n(item,"itemId")==zgzl?"DYNAMIC":"BATCH",n(item,"itemId")==zgzl?0:("MM".equals(item.get("code"))?3:1),0));
        for(var institution:orgs)for(var item:items){
            long oid=n(institution,"orgId"),iid=n(item,"itemId");if(iid==zgzl)continue;
            boolean chosen=oid==primaryOrg&&"MM".equals(item.get("code"));
            long task=rawTask(oid,iid,FIXED_DUE,"DYN-"+item.get("code"));
            workflow.register(cfg(task,amount(item.get("score")),FIXED_DUE,"BATCH","BATCH",null,chosen?ANSWER_RULE:ZERO_RULE));
            scoredTasks.add(task);if(chosen)mainMM=task;
            if("MM".equals(item.get("code"))){
                long extra=rawTask(oid,iid,FIXED_DUE,"MM2");
                workflow.register(cfg(extra,amount(item.get("score")),FIXED_DUE,"BATCH","BATCH",null,ZERO_RULE));
                scoredTasks.add(extra);if(oid==primaryOrg)secondSource=extra;
                long shared=rawTask(oid,iid,SHARED_DUE,"MM3");
                workflow.register(cfg(shared,amount(item.get("score")),SHARED_DUE,"BATCH","BATCH",null,ZERO_RULE));
                sharedDueTasks.add(shared);if(oid==primaryOrg)sharedValidTask=shared;
            }
        }
        user(filler);submissions.submit(mainMM,"{\"answer\":false}",key(),revision(mainMM));
        submissions.submit(sharedValidTask,"{\"answer\":true}",key(),revision(sharedValidTask));user(1L);
        years.sealManifest(YEAR,plans,ownTasks);initialHash=text("select manifest_hash from qc_it_workflow_year where assessment_year=?",YEAR);
    }
    static void flow(String legacy)throws Exception{
        fixture();
        check("DY01 explicit DYNAMIC allows zero actual ZGZL tasks for every institution",()->years.hasDynamicPlan(YEAR)&&number("select count(*) from qc_it_year_expected_item where assessment_year=? and item_id=? and scoring_mode='DYNAMIC' and required_scored_tasks=0",YEAR,zgzl)==orgs.size()&&number("select count(*) from qc_it_year_expected_task where assessment_year=? and item_id=?",YEAR,zgzl)==0);
        long rogue=rawTask(primaryOrg,zgzl,FIXED_DUE,"UNSOURCED");
        check("DY02 sealed fixed registration still rejects extra tasks and unsourced dynamic tasks",()->denied(()->{workflow.register(cfg(rogue,new BigDecimal("3"),FIXED_DUE,"BATCH","BATCH",null,ZERO_RULE));return true;})&&denied(()->{years.lockForDynamicRegistration(YEAR,Long.MAX_VALUE);return true;}));
        at("2098-06-01T04:00:00Z");for(long task:scoredTasks)workflow.freeze(task);
        long freeze=workflow.frozen(mainMM).getFreezeId();sourceEvent=event("FREEZE",freeze);
        check("DY03 actual freezes atomically create pending receipts and block annual sealing",()->number("select count(*) from qc_it_dynamic_source_event where assessment_year=? and status='PENDING'",YEAR)==scoredTasks.size()&&!years.tryFreeze(YEAR));
        check("DY04 fake versions and empty resolution of a positive source are rejected",()->denied(()->{years.beginSource(YEAR,mainMM,"FREEZE",Long.MAX_VALUE);return true;})&&denied(()->{years.resolveSource(sourceEvent,List.of(),"不能伪造无问题");return true;}));
        obligation=years.recordObligation(sourceEvent,"fixture:explicit-no",zgzl,"{\"reason\":\"自有夹具明确选否\"}");
        long replay=years.recordObligation(sourceEvent,"fixture:explicit-no",zgzl,"{\"reason\":\"自有夹具明确选否\"}");
        check("DY05 stable source identity is idempotent and receives thirty natural days without grace",()->replay==obligation&&"2098-07-01".equals(text("select cast(due_date as char) from qc_it_dynamic_obligation where obligation_id=?",obligation))&&number("select target_year from qc_it_dynamic_obligation where obligation_id=?",obligation)==YEAR);
        check("DY05X a different source task cannot hijack the same stable issue or change its cancellation owner",()->{
            long other=event("FREEZE",workflow.frozen(secondSource).getFreezeId());
            try{years.recordObligation(other,"fixture:explicit-no",zgzl,"{\"reason\":\"其他来源不得抢占原问题\"}");return false;}
            catch(com.ruoyi.common.exception.ServiceException rejected){
                return rejected.getMessage().contains("另一来源任务")&&number("select latest_source_event_id from qc_it_dynamic_obligation where obligation_id=?",obligation)==sourceEvent
                        &&number("select source_task_id from qc_it_dynamic_obligation where obligation_id=?",obligation)==mainMM
                        &&"ACTIVE".equals(text("select status from qc_it_dynamic_obligation where obligation_id=?",obligation));
            }
        });
        dynamicTask=rawTask(primaryOrg,zgzl,LocalDate.of(YEAR,7,1),"BOUND");
        var config=cfg(dynamicTask,new BigDecimal("3.00"),LocalDate.of(YEAR,7,1),"BATCH","BATCH",null,ZERO_RULE);config.setSourceKind("ZGZL");config.setSourceId(obligation);
        workflow.registerDynamic(config);
        check("DY06 specialized registration appends only a real linked task and refreshes manifest hash",()->number("select task_id from qc_it_dynamic_obligation where obligation_id=?",obligation)==dynamicTask&&number("select count(*) from qc_it_year_expected_task where assessment_year=? and task_id=?",YEAR,dynamicTask)==1&&!initialHash.equals(text("select manifest_hash from qc_it_workflow_year where assessment_year=?",YEAR)));
        check("DY07 source cannot reference an unrelated obligation or change an existing retry payload",()->denied(()->{years.resolveSource(sourceEvent,List.of(Long.MAX_VALUE),"无效义务");return true;})&&denied(()->{years.recordObligation(sourceEvent,"fixture:explicit-no",zgzl,"{\"reason\":\"changed\"}");return true;}));
        years.resolveSource(sourceEvent,List.of(obligation),"已登记真实整改任务");years.resolveSource(sourceEvent,List.of(obligation),"已登记真实整改任务");
        for(var pending:years.pendingDynamicSources(YEAR)){
            long id=years.beginSource(YEAR,n(pending,"sourceTaskId"),String.valueOf(pending.get("sourceKind")),n(pending,"versionId"));
            years.resolveSource(id,List.of(),"自有夹具明确零扣分，无新增义务");
        }
        sampling.sampleCohort("V2",workflow.window(mainMM).getFinalEndAt());
        var sampled=db.queryForMap("select r.review_task_id,r.reviewer_id from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",mainMM);
        pendingReview=n(sampled,"review_task_id");reviewer=n(sampled,"reviewer_id");
        user(reviewer);reviewsV2.decide(pendingReview,"扣分",new BigDecimal("0.50"),"同一问题复核确认",null,null,number("select row_revision from qc_it_sample_review_task where review_task_id=?",pendingReview),key());
        long positive=event("VERDICT",currentVerdict());
        long existing=years.recordObligation(positive,"fixture:explicit-no",zgzl,"{\"reason\":\"复核确认同一事实\"}");years.resolveSource(positive,List.of(existing),"已更新原义务，不重复下发");
        check("DY08 later verdict updates the same issue without duplicate or renewed due date",()->existing==obligation&&number("select count(*) from qc_it_dynamic_obligation where org_id=? and source_item_id=(select item_id from qc_it_task where task_id=?)",primaryOrg,mainMM)==1&&"2098-07-01".equals(text("select cast(due_date as char) from qc_it_dynamic_obligation where obligation_id=?",obligation)));
        reviewsV2.decide(pendingReview,"扣分",BigDecimal.ZERO,"原裁定为误判",null,"材料不变，更正误判",number("select row_revision from qc_it_sample_review_task where review_task_id=?",pendingReview),key());
        long zero=event("VERDICT",currentVerdict());years.cancelObligation(zero,obligation,"源误判改零，保留真实整改历史");years.resolveSource(zero,List.of(),"错误义务已经撤销");
        check("DY09 zero correction cancels the effective obligation but preserves task and history",()->years.isDynamicTaskCancelled(dynamicTask)&&number("select count(*) from qc_it_task where task_id=?",dynamicTask)==1&&number("select count(*) from qc_it_dynamic_obligation_event where obligation_id=? and action='CANCEL'",obligation)==1&&amount(itemResult(years.snapshotInternal(YEAR),primaryOrg,"ZGZL").get("effectiveDeduct")).signum()==0);
        check("DY09R identical historical receipt retry remains idempotent after cancellation",()->{
            years.resolveSource(sourceEvent,List.of(obligation),"已登记真实整改任务");
            return years.recordObligation(sourceEvent,"fixture:explicit-no",zgzl,"{\"reason\":\"自有夹具明确选否\"}")==obligation;
        });
        at("2098-07-02T04:00:00Z");
        for(long task:sharedDueTasks)workflow.freeze(task);
        for(var pending:years.pendingDynamicSources(YEAR)){
            long id=years.beginSource(YEAR,n(pending,"sourceTaskId"),String.valueOf(pending.get("sourceKind")),n(pending,"versionId"));
            years.resolveSource(id,List.of(),"同截止有效任务明确零扣分，无新增义务");
        }
        var sharedBatch=sampling.sampleCohort("V2",workflow.window(sharedValidTask).getFinalEndAt());
        long sharedBatchId=sharedBatch.getBatchId();
        check("DY09C cancelled unfrozen member does not block the actual same-cutoff sampling cohort",()->
                workflow.frozen(dynamicTask)==null&&"SEALED".equals(text("select status from qc_it_sample_batch where batch_id=?",sharedBatchId))
                &&number("select registered_size from qc_it_sample_batch where batch_id=?",sharedBatchId)==orgs.size()+1
                &&number("select population_size from qc_it_sample_batch where batch_id=?",sharedBatchId)==1
                &&number("select sample_size from qc_it_sample_batch where batch_id=?",sharedBatchId)==1
                &&number("select count(*) from qc_it_sample_member where task_id=? and eligible=0 and selected=0 and freeze_id is null",dynamicTask)==1
                &&number("select count(*) from qc_it_sample_review_task where batch_id=?",sharedBatchId)==1);
        var sharedReview=db.queryForMap("select r.review_task_id,r.reviewer_id from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",sharedValidTask);
        long sharedReviewId=n(sharedReview,"review_task_id");user(n(sharedReview,"reviewer_id"));
        reviewsV2.decide(sharedReviewId,"通过",null,null,null,null,number("select row_revision from qc_it_sample_review_task where review_task_id=?",sharedReviewId),key());
        long sharedVerdict=number("select effective_verdict_id from qc_it_sample_review_task where review_task_id=?",sharedReviewId);
        years.resolveSource(event("VERDICT",sharedVerdict),List.of(),"同池有效任务复核通过，无整改义务");
        sampling.sampleCohort("V2",workflow.window(sharedValidTask).getFinalEndAt());
        check("DY09V same-cutoff valid review completes and retry never creates work for cancelled history",()->
                "COMPLETED".equals(text("select status from qc_it_sample_review_task where review_task_id=?",sharedReviewId))
                &&number("select count(*) from qc_it_sample_review_task where batch_id=?",sharedBatchId)==1
                &&number("select count(*) from qc_it_task where task_id=?",dynamicTask)==1
                &&amount(itemResult(years.snapshotInternal(YEAR),primaryOrg,"ZGZL").get("effectiveDeduct")).signum()==0);
        at("2098-10-20T04:00:00Z");
        reviewsV2.decide(pendingReview,"扣分",new BigDecimal("0.60"),"新发现独立事实",null,"年度封分前说明原因更正",number("select row_revision from qc_it_sample_review_task where review_task_id=?",pendingReview),key());
        long later=event("VERDICT",currentVerdict());deferred=years.recordObligation(later,"fixture:second-fact",zgzl,"{\"reason\":\"新增独立事实用于跨年测试\"}");years.resolveSource(later,List.of(deferred),"计算到期晚于11月10日，登记次年义务");
        check("DY10 obligation beyond November10 is deferred to next year and cannot register early",()->number("select target_year from qc_it_dynamic_obligation where obligation_id=?",deferred)==YEAR+1&&"DEFERRED".equals(text("select status from qc_it_dynamic_obligation where obligation_id=?",deferred))&&denied(()->{years.activateDeferredObligation(deferred);return true;}));
        at("2098-11-11T04:00:00Z");user(1L);
        check("DY11 resolved sources plus completed fixed work permit zero-active-dynamic annual seal",()->years.tryFreeze(YEAR)&&amount(itemResult(years.snapshotInternal(YEAR),primaryOrg,"ZGZL").get("currentScore")).compareTo(new BigDecimal("3.00"))==0);
        check("DY12 annual seal refuses new source writes and never changes legacy scores",()->denied(()->{years.beginSource(YEAR,mainMM,"VERDICT",currentVerdict());return true;})&&legacy.equals(oldScores()));
        at("2099-01-01T04:00:00Z");years.activateDeferredObligation(deferred);years.activateDeferredObligation(deferred);
        check("DY13 next-year issuance works after source year seals and records January31 due once",()->"ACTIVE".equals(text("select status from qc_it_dynamic_obligation where obligation_id=?",deferred))&&"2099-01-31".equals(text("select cast(due_date as char) from qc_it_dynamic_obligation where obligation_id=?",deferred))&&number("select count(*) from qc_it_dynamic_obligation_event where obligation_id=? and action='ISSUE'",deferred)==1);
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        var baseline=new LinkedHashMap<String,Long>();boolean rollback=false;
        try{
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow-v2.schedule.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            if(number("select count(*) from qc_it_workflow_year where assessment_year in (?,?)",YEAR,YEAR+1)!=0)throw new IllegalStateException("Fixture years are already in use");
            primaryOrg=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);years=context.getBean(QcYearService.class);reviewsV2=context.getBean(QcSampleReviewService.class);submissions=context.getBean(IQcSubmissionService.class);
            bindClock(workflow);bindClock(sampling);bindClock(years);bindClock(reviewsV2);bindClock(context.getBean(QcAnnualMaterialService.class));
            for(String table:List.of("qc_it_task","qc_it_submission","qc_it_workflow_task","qc_it_task_freeze","qc_it_form_def","qc_it_sample_batch","qc_it_sample_member","qc_it_sample_review_task","qc_it_sample_verdict","qc_it_workflow_year","qc_it_year_expected_item","qc_it_year_expected_task","qc_it_year_result","qc_it_dynamic_source_event","qc_it_dynamic_obligation","qc_it_dynamic_obligation_event","sys_user","sys_user_role"))baseline.put(table,number("select count(*) from "+table));
            String legacy=oldScores();var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status->{try{flow(legacy);}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rollback=true;
            check("DY14 full rollback restores fixture tables and leaves user/domain/legacy data unchanged",()->{for(var entry:baseline.entrySet())if(number("select count(*) from "+entry.getKey())!=entry.getValue())return false;return legacy.equals(oldScores());});
            System.out.println("SUMMARY "+results.size()+" dynamic obligation checks passed; all SQL rolled back");
        }finally{
            for(var binding:clocks)binding.field().set(binding.bean(),binding.previous());
            Files.writeString(root.resolve(".local/dynamic-year-obligation-results-20261204.json"),JSONObject.of("results",results,"rolledBack",rollback,"sourceYear",YEAR,"sourceSpecificZGZLGeneratorImplemented",false,"browserOrConcurrency",false).toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
    }
}
