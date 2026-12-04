import java.nio.file.*;
import java.util.*;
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
import com.ca.report.it.service.*;

/** Real RC transaction verifies explicit complete schedule and automatic annual sealing.
 * All enabled institutions/items remain enabled; own fixtures cover their exact cross-product.
 * A single rollback removes all fixture changes. No HTTP/browser or concurrent sealing claim. */
public class AnnualYearControlProbe extends SubmissionVersionProbe {
    static final int YEAR=2098;
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final LocalDate DUE=LocalDate.of(YEAR,11,4),STAGE_DUE=LocalDate.of(YEAR,5,31);
    static final String RECORD_RULE="{\"version\":2,\"missing_submission\":{\"points\":0,\"reason\":\"阶段无材料不罚全年缺量\"},\"checks\":[]}";
    static final String SMALL_RULE="{\"version\":2,\"missing_submission\":{\"points\":0.10,\"reason\":\"夹具该批缺报\"},\"checks\":[]}";
    static final String MM_RULE="{\"version\":2,\"missing_submission\":{\"points\":1.50,\"reason\":\"夹具独立批次缺报\"},\"checks\":[]}";
    static final List<Long> ownTasks=new ArrayList<>(),stageTasks=new ArrayList<>(),scoredTasks=new ArrayList<>();
    static final List<ClockBinding> clocks=new ArrayList<>();
    static final List<QcExpectedItemPlan> plans=new ArrayList<>();
    static QcWorkflowService workflow;
    static QcSamplingService sampling;
    static QcSampleReviewService reviewsV2;
    static QcYearService years;
    static String formId;
    static long primaryOrg,mainMM,pendingReview,reviewer;
    static List<Map<String,Object>> orgs,items;
    static boolean rolledBack;
    record ClockBinding(Object bean,Field field,Clock previous) { }

    static java.util.Date date(LocalDate d){return java.util.Date.from(d.atStartOfDay(ZONE).toInstant());}
    static void bindClock(Object bean)throws Exception{
        Object target=bean;while(target instanceof Advised a)target=a.getTargetSource().getTarget();
        Field f=target.getClass().getDeclaredField("clock");f.setAccessible(true);clocks.add(new ClockBinding(target,f,(Clock)f.get(target)));
    }
    static void at(String instant)throws Exception{for(var c:clocks)c.field().set(c.bean(),Clock.fixed(Instant.parse(instant),ZoneOffset.UTC));}
    static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
    static String oldScores(){return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));}
    static long n(Map<String,Object> r,String key){return ((Number)r.get(key)).longValue();}
    static BigDecimal amount(Object raw){return raw instanceof BigDecimal d?d:new BigDecimal(String.valueOf(raw));}
    @SuppressWarnings("unchecked") static List<Map<String,Object>> rows(Map<String,Object> r,String key){return (List<Map<String,Object>>)r.get(key);}
    static Map<String,Object> orgResult(Map<String,Object> result,long orgId){return rows(result,"orgs").stream().filter(r->n(r,"orgId")==orgId).findFirst().orElseThrow();}
    static Map<String,Object> itemResult(Map<String,Object> result,long orgId,String code){return rows(orgResult(result,orgId),"items").stream().filter(r->code.equals(r.get("itemCode"))).findFirst().orElseThrow();}
    static QcWorkflowTask cfg(long task,BigDecimal score,LocalDate due,String mode,String phase,Long anchor,String rule){
        var c=new QcWorkflowTask();c.setTaskId(task);c.setWorkflowVersion(2);c.setAssessmentYear(YEAR);
        c.setOpeningDate(date(LocalDate.of(YEAR,1,1)));c.setNormalDueDate(date(due));c.setLateEnabled(false);c.setGraceDays(0);
        c.setSourceKind("FORM");c.setPolicyVersion("V2");c.setInitialRuleJson(rule);c.setFullScoreSnapshot(score);
        c.setScoringMode(mode);c.setAssessmentPhase(phase);c.setCollectionTaskId(anchor);return c;
    }
    static long rawTask(long orgId,long itemId,LocalDate due,String label){
        String period=YEAR+"-ay-"+UUID.randomUUID().toString().replace("-","").substring(0,12)+"-"+label;
        db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) values(?,?,?,?,?,?,'待填报',?)",orgId,itemId,formId,period,"年度封分夹具",java.sql.Date.valueOf(due),orgId==primaryOrg?filler:null);
        long id=number("select task_id from qc_it_task where period_key=?",period);ownTasks.add(id);return id;
    }
    static void setup()throws Exception{
        at("2098-01-10T04:00:00Z");
        formId="F_AY_"+UUID.randomUUID().toString().replace("-","").substring(0,9);
        db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"年度清单自有夹具表单","{\"fields\":[{\"key\":\"answer\",\"type\":\"boolean\",\"label\":\"明确回答\",\"required\":true}]}");
        orgs=db.queryForList("select org_id as orgId,org_code as orgCode from qc_it_org where status='0' order by org_id");
        items=db.queryForList("select item_id as itemId,code,score from qc_it_item where status='0' order by item_id");
        if(orgs.isEmpty()||items.isEmpty())throw new IllegalStateException("Full active domain unavailable");
        for(var item:items){String code=String.valueOf(item.get("code"));plans.add(new QcExpectedItemPlan(n(item,"itemId"),code.equals("PX")?"ANNUAL_COUNT":"BATCH",code.equals("MM")?2:1,code.equals("PX")?1:0));}
        for(var institution:orgs)for(var item:items){
            long oid=n(institution,"orgId"),iid=n(item,"itemId");String code=String.valueOf(item.get("code"));BigDecimal full=amount(item.get("score"));
            if(code.equals("PX")){
                long anchor=rawTask(oid,iid,DUE,"PX-F");workflow.registerAnnual(cfg(anchor,full,DUE,"ANNUAL_COUNT","FINAL",anchor,RECORD_RULE),2,new BigDecimal("1.50"),RECORD_RULE,null);scoredTasks.add(anchor);
                long stage=rawTask(oid,iid,STAGE_DUE,"PX-S");workflow.register(cfg(stage,full,STAGE_DUE,"ANNUAL_COUNT","STAGE",anchor,RECORD_RULE));stageTasks.add(stage);
            }else{
                int count=code.equals("MM")?2:1;
                for(int i=0;i<count;i++){
                    long t=rawTask(oid,iid,DUE,code+"-"+i);workflow.register(cfg(t,full,DUE,"BATCH","BATCH",null,code.equals("MM")?MM_RULE:SMALL_RULE));scoredTasks.add(t);
                    if(oid==primaryOrg&&code.equals("MM")&&i==0)mainMM=t;
                }
            }
        }
        user(filler);submissions.submit(mainMM,"{\"answer\":true}",key(),revision(mainMM));
    }
    static void checkFlow(String original)throws Exception{
        setup();user(1L);
        check("AY01 explicit inventory covers every active institution/item and distinguishes stage/final",()->ownTasks.size()==orgs.size()*(items.size()+2)&&stageTasks.size()==orgs.size());
        check("AY02 empty review queue cannot freeze an unconfigured annual manifest",()->!years.tryFreeze(YEAR)&&number("select count(*) from qc_it_workflow_year where assessment_year=? and score_frozen_at is not null",YEAR)==0);
        var missingPlan=new ArrayList<>(plans);missingPlan.remove(0);
        check("AY03 manifest cannot omit an enabled item",()->denied(()->{years.sealManifest(YEAR,missingPlan,ownTasks);return true;})&&number("select count(*) from qc_it_year_expected_task where assessment_year=?",YEAR)==0);
        var missingTask=new ArrayList<>(ownTasks);missingTask.remove(missingTask.size()-1);
        check("AY04 manifest cannot omit one already registered task",()->denied(()->{years.sealManifest(YEAR,plans,missingTask);return true;}));
        var wrongCount=new ArrayList<QcExpectedItemPlan>();for(var p:plans)wrongCount.add(p.requiredScoredTasks()==2?new QcExpectedItemPlan(p.itemId(),p.scoringMode(),1,p.requiredStageTasks()):p);
        check("AY05 declared batch count mismatch is detected instead of inferring expected count from actual",()->denied(()->{years.sealManifest(YEAR,wrongCount,ownTasks);return true;}));
        years.sealManifest(YEAR,plans,ownTasks);String hash=text("select manifest_hash from qc_it_workflow_year where assessment_year=?",YEAR);
        check("AY06 complete verified cross-product manifest persists exact expected task count",()->number("select expected_count from qc_it_workflow_year where assessment_year=?",YEAR)==ownTasks.size()&&number("select count(*) from qc_it_year_expected_item where assessment_year=?",YEAR)==orgs.size()*items.size());
        years.sealManifest(YEAR,plans,ownTasks);
        check("AY07 identical manifest retry preserves its hash and rows",()->hash.equals(text("select manifest_hash from qc_it_workflow_year where assessment_year=?",YEAR))&&number("select count(*) from qc_it_year_expected_task where assessment_year=?",YEAR)==ownTasks.size());
        long rogue=rawTask(primaryOrg,n(items.get(0),"itemId"),DUE,"late-plan");
        check("AY08 sealed annual manifest rejects a later registration",()->denied(()->{workflow.register(cfg(rogue,amount(items.get(0).get("score")),DUE,"BATCH","BATCH",null,SMALL_RULE));return true;})&&workflow.window(rogue)==null);
        var before=years.snapshotInternal(YEAR);
        check("AY09 future windows and unfinished freezes keep automatic seal closed",()->!Boolean.TRUE.equals(before.get("readyToFreeze"))&&!years.tryFreeze(YEAR));
        check("AY10 unfinished annual work does not confirm full institutional points",()->amount(orgResult(before,primaryOrg).get("confirmedFullScore")).signum()==0);
        at("2098-11-05T04:00:00Z");
        for(long t:stageTasks)workflow.freeze(t);for(int i=0;i<scoredTasks.size()-1;i++)workflow.freeze(scoredTasks.get(i));
        check("AY11 a single missing initial freeze blocks annual sealing",()->!years.tryFreeze(YEAR));
        workflow.freeze(scoredTasks.get(scoredTasks.size()-1));
        check("AY12 all windows and initial results alone are insufficient without sealed sampling cohorts",()->!years.tryFreeze(YEAR));
        sampling.sampleCohort("V2",workflow.window(stageTasks.get(0)).getFinalEndAt());sampling.sampleCohort("V2",workflow.window(mainMM).getFinalEndAt());
        var r=db.queryForMap("select r.review_task_id,r.reviewer_id from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",mainMM);
        pendingReview=n(r,"review_task_id");reviewer=n(r,"reviewer_id");
        check("AY13 pending sampled review blocks freeze despite every task already having initial score",()->!years.tryFreeze(YEAR));
        db.update("update qc_it_sample_review_task set status='PENDING_ASSIGNMENT',reviewer_id=null where review_task_id=?",pendingReview);clear();
        check("AY14 unassigned sampled work cannot be mistaken for zero pending reviews",()->!years.tryFreeze(YEAR));
        db.update("update qc_it_sample_review_task set status='PENDING',reviewer_id=? where review_task_id=?",reviewer,pendingReview);clear();
        user(reviewer);reviewsV2.decide(pendingReview,"扣分",new BigDecimal("1.80"),"该批材料存在质量问题",null,null,number("select row_revision from qc_it_sample_review_task where review_task_id=?",pendingReview),key());
        var ready=years.snapshotInternal(YEAR);var mm=itemResult(ready,primaryOrg,"MM");var px=itemResult(ready,primaryOrg,"PX");
        check("AY15 batch effective deductions1.80+1.50 cap once at MM fullscore2",()->amount(mm.get("effectiveDeduct")).compareTo(new BigDecimal("2.00"))==0&&n(mm,"expectedScoredTasks")==2);
        check("AY16 provisional annual stage does not duplicate annual fullscore or final deduction",()->amount(px.get("fullScore")).compareTo(new BigDecimal("3.00"))==0&&amount(px.get("effectiveDeduct")).compareTo(new BigDecimal("3.00"))==0&&n(px,"expectedScoredTasks")==1&&n(px,"expectedStageTasks")==1);
        check("AY17 all completeness checks become ready only after selected reviews complete",()->Boolean.TRUE.equals(ready.get("readyToFreeze"))&&rows(ready,"orgs").size()==orgs.size());
        long anchor=number("select w.task_id from qc_it_workflow_task w join qc_it_task t on t.task_id=w.task_id join qc_it_item i on i.item_id=t.item_id where w.assessment_year=? and t.org_id=? and i.code='PX' and w.assessment_phase='FINAL'",YEAR,primaryOrg);
        db.update("update qc_it_annual_collection set required_count=3 where collection_task_id=?",anchor);clear();
        check("AY17C tampering with annual requirement after manifest blocks automatic year seal",()->!years.tryFreeze(YEAR));
        check("AY17S frozen annual quota is independent of later live collection changes",()->amount(context.getBean(QcAnnualResultResolver.class).resolve(workflow.frozen(anchor),workflow.window(anchor)).get("countMissingDeduct")).compareTo(new BigDecimal("3.00"))==0);
        db.update("update qc_it_annual_collection set required_count=2 where collection_task_id=?",anchor);clear();
        user(reviewer);check("AY18 dedicated reviewer cannot browse annual group score endpoint",()->denied(()->{years.summary(YEAR,null);return true;}));
        user(filler);check("AY19 filler annual summary is scoped to the account institution",()->rows(years.summary(YEAR,null),"orgs").size()==1&&n(rows(years.summary(YEAR,null),"orgs").get(0),"orgId")==primaryOrg);
        user(1L);check("AY20 explicit verified complete year automatically seals and writes one result per institution",()->years.tryFreeze(YEAR)&&number("select count(*) from qc_it_year_result where assessment_year=?",YEAR)==orgs.size());
        String sealed=text("select score_frozen_at from qc_it_workflow_year where assessment_year=?",YEAR);String saved=JSON.toJSONString(db.queryForList("select * from qc_it_year_result where assessment_year=? order by org_id",YEAR));
        check("AY21 retrying automatic year sealing is idempotent",()->years.tryFreeze(YEAR)&&sealed.equals(text("select score_frozen_at from qc_it_workflow_year where assessment_year=?",YEAR))&&saved.equals(JSON.toJSONString(db.queryForList("select * from qc_it_year_result where assessment_year=? order by org_id",YEAR))));
        user(reviewer);check("AY22 frozen year refuses later reviewer correction without changing result snapshots",()->denied(()->{reviewsV2.decide(pendingReview,"通过",null,null,null,"封分后不能改",number("select row_revision from qc_it_sample_review_task where review_task_id=?",pendingReview),key());return true;})&&saved.equals(JSON.toJSONString(db.queryForList("select * from qc_it_year_result where assessment_year=? order by org_id",YEAR))));
        check("AY23 annual sealing never rewrites legacy score tables",()->original.equals(oldScores()));
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        var baseline=new LinkedHashMap<String,Long>();
        try{
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            if(number("select count(*) from qc_it_workflow_task where assessment_year=?",YEAR)!=0||number("select count(*) from qc_it_workflow_year where assessment_year=?",YEAR)!=0)throw new IllegalStateException("Existing target-year V2 data; refusing fixtures");
            primaryOrg=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);years=context.getBean(QcYearService.class);reviewsV2=context.getBean(QcSampleReviewService.class);submissions=context.getBean(IQcSubmissionService.class);
            bindClock(workflow);bindClock(sampling);bindClock(years);bindClock(reviewsV2);bindClock(context.getBean(QcAnnualMaterialService.class));
            for(String t:List.of("qc_it_task","qc_it_submission","qc_it_task_freeze","qc_it_workflow_task","qc_it_sample_batch","qc_it_sample_member","qc_it_sample_review_task","qc_it_sample_verdict","qc_it_form_def","sys_user","sys_user_role"))baseline.put(t,number("select count(*) from "+t));
            String original=oldScores();
            var oldView=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));oldView.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            oldView.executeWithoutResult(status->{try{check("AY00 stale-capable RR transaction is refused before manifest or automatic sealing reads",()->denied(()->{years.tryFreeze(YEAR);return true;})&&denied(()->{years.sealManifest(YEAR,List.of(),List.of());return true;})&&number("select count(*) from qc_it_workflow_year where assessment_year=?",YEAR)==0);}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});
            var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status->{try{checkFlow(original);}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
            check("AY24 full-cross-product fixtures roll back without leaving year or changing existing rows",()->{for(var e:baseline.entrySet())if(number("select count(*) from "+e.getKey())!=e.getValue())return false;return number("select count(*) from qc_it_workflow_year where assessment_year=?",YEAR)==0&&original.equals(oldScores());});
            System.out.println("SUMMARY "+results.size()+" complete-year checks passed; SQL rolled back");
        }finally{
            for(var c:clocks)c.field().set(c.bean(),c.previous());
            Files.writeString(root.resolve(".local/annual-year-results-20261204.json"),JSONObject.of("results",results,"rolledBack",rolledBack,"fixtureYear",YEAR,"ownTasks",ownTasks,"fullEnabledDomainPreserved",true,"browserOrConcurrency",false).toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
    }
}
