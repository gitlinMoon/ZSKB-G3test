import java.nio.file.*;
import java.util.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;

/** Real Spring/MySQL regression for independent annual records and successive cutoff snapshots.
 * All SQL fixtures run in one rollback-only transaction; only this probe's own uploads are removed.
 * Compile with SubmissionVersionProbe.java and AnnualMaterialProbe.java; never targets the original DB. */
public class AnnualContinuityProbe extends AnnualMaterialProbe {
    static long crossOld,crossNext;

    /** Advances across the real cutoff between service clock reads; withZone shares the same progression. */
    static final class BoundaryClock extends Clock {
        private final Instant before,after;private final int acceptedReads;private final ZoneId zone;private final AtomicInteger reads;
        BoundaryClock(Instant before,Instant after,int acceptedReads){this(before,after,acceptedReads,ZoneOffset.UTC,new AtomicInteger());}
        private BoundaryClock(Instant before,Instant after,int acceptedReads,ZoneId zone,AtomicInteger reads){
            this.before=before;this.after=after;this.acceptedReads=acceptedReads;this.zone=zone;this.reads=reads;
        }
        @Override public ZoneId getZone(){return zone;}
        @Override public Clock withZone(ZoneId value){return new BoundaryClock(before,after,acceptedReads,value,reads);}
        @Override public Instant instant(){return reads.incrementAndGet()<=acceptedReads?before:after;}
    }
    static void materialClock(Clock value)throws Exception {
        var binding=clocks.stream().filter(c->c.bean() instanceof QcAnnualMaterialService).findFirst().orElseThrow();
        binding.field().set(binding.bean(),value);
    }

    static long continuousCollection(int year,String label,String code,LocalDate due,boolean grace) {
        prefix=year+"-continuity-"+UUID.randomUUID().toString().substring(0,8)+"-";
        long id=taskFor(orgA,label,code,due);
        var configuration=config(id,due,grace,"FINAL",id);
        configuration.setAssessmentYear(year);
        configuration.setOpeningDate(date(LocalDate.of(year-1,11,5)));
        workflow.registerAnnual(configuration,2,new BigDecimal("1.50"),RECORD_RULE,"event_date");
        return id;
    }

    static void outOfOrderSamplingChecks()throws Exception {
        at("2028-03-20T04:00:00Z");
        long collection=continuousCollection(2028,"ordered-source-final","PX",LocalDate.of(2028,10,20),true);
        long early=taskFor(orgA,"ordered-source-early","PX",LocalDate.of(2028,3,31));
        var earlyConfig=config(early,LocalDate.of(2028,3,31),false,"STAGE",collection);
        earlyConfig.setAssessmentYear(2028);earlyConfig.setOpeningDate(date(LocalDate.of(2028,1,1)));workflow.register(earlyConfig);
        long late=taskFor(orgA,"ordered-source-late","PX",LocalDate.of(2028,6,30));
        var lateConfig=config(late,LocalDate.of(2028,6,30),false,"STAGE",collection);
        lateConfig.setAssessmentYear(2028);lateConfig.setOpeningDate(date(LocalDate.of(2028,1,1)));workflow.register(lateConfig);
        user(fillerA);long attachment=proof(collection);
        var material=save(collection,null,values(attachment,true,"共用记录的抽样先后顺序","2028-03-19"),key());
        long record=longValue(material,"recordId"),sub=longValue(material,"subId");
        at("2028-07-01T04:00:00Z");var earlyFreeze=workflow.freeze(early);var lateFreeze=workflow.freeze(late);
        check("AC24O1 later sampling waits for earlier annual cohort to seal without blocking later freeze",()->
            earlyFreeze!=null&&lateFreeze!=null&&denied(()->{sampling.sampleCohort("V2",workflow.window(late).getFinalEndAt());return true;})
                &&number("select count(*) from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",late)==0
                &&"OPEN".equals(text("select status from qc_it_sample_batch where policy_version='V2' and final_end_at=?",workflow.window(late).getFinalEndAt())));
        sampling.sampleCohort("V2",workflow.window(early).getFinalEndAt());Review earlyReview=reviewFor(early);
        var laterBatch=sampling.sampleCohort("V2",workflow.window(late).getFinalEndAt());Review lateReview=reviewFor(late);
        check("AC24O2 later sampling succeeds as soon as earlier cohort sealed while earlier review remains pending",()->
            "SEALED".equals(laterBatch.getStatus())&&lateReview.reviewId()!=earlyReview.reviewId()
                &&"PENDING".equals(text("select status from qc_it_sample_review_task where review_task_id=?",earlyReview.reviewId()))
                &&number("select count(*) from qc_it_annual_record_verdict where record_id=?",record)==0);
        var source=context.getBean(QcAnnualMaterialMapper.class).selectRecordReviewSource(record,sub);
        check("AC24O3 sealed chronological cohorts retain earliest review source for the exact shared material version",()->
            source!=null&&longValue(source,"reviewTaskId")==earlyReview.reviewId()&&"PENDING".equals(source.get("reviewStatus")));
        long retroactive=taskFor(orgA,"ordered-source-retroactive","PX",LocalDate.of(2028,5,31));
        var retroactiveConfig=config(retroactive,LocalDate.of(2028,5,31),false,"STAGE",collection);
        retroactiveConfig.setAssessmentYear(2028);retroactiveConfig.setOpeningDate(date(LocalDate.of(2028,1,1)));
        check("AC24O4 an earlier stage cannot be retroactively registered after a later annual snapshot exists",()->
            denied(()->{workflow.register(retroactiveConfig);return true;})
                &&number("select count(*) from qc_it_workflow_task where task_id=?",retroactive)==0
                &&number("select count(*) from qc_it_sample_member where task_id=?",retroactive)==0);
    }

    static void cutoffAcceptanceChecks()throws Exception {
        at("2029-11-04T04:00:00Z");
        long saving=continuousCollection(2029,"boundary-save","PX",LocalDate.of(2029,11,4),false);
        long withdrawing=continuousCollection(2029,"boundary-withdraw","MMSQ",LocalDate.of(2029,11,4),false);
        user(fillerA);long saveProof=proof(saving),withdrawProof=proof(withdrawing);
        var keep=save(withdrawing,null,values(withdrawProof,true,"截止后撤回应拒绝","2029-11-03"),key());
        var remove=save(withdrawing,null,values(withdrawProof,true,"截止前接受撤回","2029-11-03"),key());
        long keepRecord=longValue(keep,"recordId"),removeRecord=longValue(remove,"recordId");
        Instant before=Instant.parse("2029-11-04T15:59:59.900Z"),after=Instant.parse("2029-11-04T16:00:00.100Z");
        Instant storedBefore=before.truncatedTo(ChronoUnit.SECONDS);
        at(before.toString());long initialRevision=revision(saving);
        boolean saveDenied;
        materialClock(new BoundaryClock(before,after,2));
        try {saveDenied=denied(()->{save(saving,null,values(saveProof,true,"验证期间跨过截止","2029-11-03"),key());return true;});}
        finally {at(before.toString());}
        check("AC24T1 save crossing cutoff before acceptance rejects atomically without a successful invisible version",()->
            saveDenied&&revision(saving)==initialRevision&&number("select count(*) from qc_it_submission where task_id=?",saving)==0
                &&number("select count(*) from qc_it_annual_record where collection_task_id=?",saving)==0);
        var saveClock=new BoundaryClock(before,after,3);materialClock(saveClock);
        Map<String,Object> accepted;boolean saveCrossed;
        try {accepted=save(saving,null,values(saveProof,true,"截止前接受材料统一时刻","2029-11-03"),key());saveCrossed=saveClock.instant().equals(after);}
        finally {at(before.toString());}
        long savedRecord=longValue(accepted,"recordId"),savedSub=longValue(accepted,"subId");
        check("AC24T2 accepted save truncates milliseconds into one pre-cutoff stored second for submission and event",()->
            saveCrossed&&number("select count(*) from qc_it_annual_record_event e join qc_it_submission s on s.sub_id=e.sub_id where e.record_id=? and e.sub_id=? and e.action='SUBMIT' and e.effective_at=s.submitted_time and e.effective_at=?",savedRecord,savedSub,java.sql.Timestamp.from(storedBefore))==1);
        long keepRevision=number("select record_revision from qc_it_annual_record where record_id=?",keepRecord);
        long keepEvents=number("select count(*) from qc_it_annual_record_event where record_id=?",keepRecord);
        boolean withdrawalDenied;materialClock(new BoundaryClock(before,after,1));
        try {withdrawalDenied=denied(()->{annual.withdrawRecord(withdrawing,keepRecord,keepRevision);return true;});}
        finally {at(before.toString());}
        check("AC24T3 withdrawal crossing cutoff rejects atomically and retains effective record",()->
            withdrawalDenied&&number("select withdrawn from qc_it_annual_record where record_id=?",keepRecord)==0
                &&number("select record_revision from qc_it_annual_record where record_id=?",keepRecord)==keepRevision
                &&number("select count(*) from qc_it_annual_record_event where record_id=?",keepRecord)==keepEvents);
        var withdrawClock=new BoundaryClock(before,after,2);materialClock(withdrawClock);boolean withdrawCrossed;
        try {annual.withdrawRecord(withdrawing,removeRecord,number("select record_revision from qc_it_annual_record where record_id=?",removeRecord));withdrawCrossed=withdrawClock.instant().equals(after);}
        finally {at(before.toString());}
        check("AC24T4 accepted withdrawal truncates its stored second before cutoff even if clock advances afterward",()->
            withdrawCrossed&&number("select withdrawn from qc_it_annual_record where record_id=?",removeRecord)==1
                &&number("select count(*) from qc_it_annual_record_event where record_id=? and action='WITHDRAW' and effective_at=?",removeRecord,java.sql.Timestamp.from(storedBefore))==1);
        at(after.toString());var savedFreeze=workflow.freeze(saving);var withdrawnFreeze=workflow.freeze(withdrawing);
        check("AC24T5 final snapshots include accepted save retain rejected withdrawal and exclude accepted withdrawal",()->
            number("select count(*) from qc_it_annual_snapshot_record where freeze_id=? and record_id=? and sub_id=?",savedFreeze.getFreezeId(),savedRecord,savedSub)==1
                &&number("select count(*) from qc_it_annual_snapshot_record where freeze_id=?",savedFreeze.getFreezeId())==1
                &&number("select count(*) from qc_it_annual_snapshot_record where freeze_id=? and record_id=?",withdrawnFreeze.getFreezeId(),keepRecord)==1
                &&number("select count(*) from qc_it_annual_snapshot_record where freeze_id=? and record_id=?",withdrawnFreeze.getFreezeId(),removeRecord)==0);
    }

    @SuppressWarnings("unchecked")
    static void continuityChecks(String originalScores)throws Exception {
        createForm();at("2026-06-20T04:00:00Z");
        anchor=continuousCollection(2026,"pending-final","PX",LocalDate.of(2026,10,20),true);
        stage=stage(anchor,"pending-first-stage",LocalDate.of(2026,6,30));
        long laterStage=stage(anchor,"pending-later-stage",LocalDate.of(2026,9,30));
        // Register both cycles before any cohort is sealed; their dates and recorded event dates remain distinct.
        crossOld=continuousCollection(2026,"cross-old","MMSQ",LocalDate.of(2026,11,4),false);
        crossNext=continuousCollection(2027,"cross-next","MMSQ",LocalDate.of(2027,10,20),true);
        user(fillerA);
        firstProof=proof(anchor);
        var first=save(anchor,null,values(firstProof,false,"第一场培训","2026-06-18"),key());
        firstRecord=longValue(first,"recordId");firstSub=longValue(first,"subId");
        long priorYearProof=proof(crossOld);
        var priorYear=save(crossOld,null,values(priorYearProof,true,"考核期起日发生","2025-11-05"),key());
        check("AC01 assessment cycle accepts prior calendar year November5 without altering real event date",()->
            "2025-11-05".equals(JSON.parseObject(text("select values_json from qc_it_submission where sub_id=?",longValue(priorYear,"subId"))).getString("event_date")));
        check("AC02 prior cycle event November4 is rejected rather than silently relabeled",()->denied(()->{
            save(crossOld,null,values(priorYearProof,true,"上期迟报","2025-11-04"),key());return true;}));
        check("AC03 future event is rejected even inside assessment coverage",()->denied(()->{
            save(crossOld,null,values(priorYearProof,true,"未发生","2026-06-21"),key());return true;}));
        check("AC04 next cycle may be registered early but cannot be written before November5 opening",()->
            !Boolean.TRUE.equals(annual.data(crossNext).get("canWrite"))&&denied(()->{
                save(crossNext,null,values(priorYearProof,true,"尚未开放","2026-06-18"),key());return true;}));

        at("2026-07-01T04:00:00Z");user(fillerA);
        check("AC05 ended unarchived stage only protects its own existing record from edit and withdrawal",()->
            denied(()->{save(anchor,firstRecord,values(firstProof,true,"不能替换截止版本","2026-06-18"),key());return true;})
            &&denied(()->{annual.withdrawRecord(anchor,firstRecord,number("select record_revision from qc_it_annual_record where record_id=?",firstRecord));return true;}));
        long secondProof=proof(anchor);
        var second=save(anchor,null,values(secondProof,true,"第二场培训","2026-07-01"),key());
        long secondRecord=longValue(second,"recordId");
        var secondUpdated=save(anchor,secondRecord,values(secondProof,true,"第二场培训补充标题","2026-07-01"),key());
        check("AC06 another new record can be uploaded saved and revised while old stage is awaiting archive",()->
            secondRecord!=firstRecord&&number("select count(*) from qc_it_annual_record where collection_task_id=? and withdrawn=0",anchor)==2);
        check("AC07 collection remains writable while only pre-cutoff record editor is disabled",()->{
            var data=annual.data(anchor);var rows=(List<Map<String,Object>>)data.get("records");
            return Boolean.TRUE.equals(data.get("canWrite"))
                &&rows.stream().anyMatch(r->longValue(r,"recordId")==firstRecord&&!Boolean.TRUE.equals(r.get("canEdit"))&&Boolean.TRUE.equals(r.get("awaitingStageArchive")))
                &&rows.stream().anyMatch(r->longValue(r,"recordId")==secondRecord&&Boolean.TRUE.equals(r.get("canEdit")));});
        var firstFreeze=workflow.freeze(stage);
        check("AC08 delayed stage freeze reconstructs exact cutoff without including later second record",()->
            number("select count(*) from qc_it_annual_snapshot_record where freeze_id=?",firstFreeze.getFreezeId())==1
                &&number("select sub_id from qc_it_annual_snapshot_record where freeze_id=? and record_id=?",firstFreeze.getFreezeId(),firstRecord)==firstSub);
        sampling.sampleCohort("V2",workflow.window(stage).getFinalEndAt());Review firstReview=reviewFor(stage);
        user(fillerA);
        check("AC09 selected pending record stays immutable without disabling entire collection",()->
            Boolean.TRUE.equals(annual.data(anchor).get("canWrite"))&&denied(()->{
                save(anchor,firstRecord,values(firstProof,true,"待审时替换","2026-06-18"),key());return true;}));
        save(anchor,secondRecord,values(secondProof,true,"前场待审不阻碍本场","2026-07-01"),key());
        annual.withdrawRecord(anchor,secondRecord,number("select record_revision from qc_it_annual_record where record_id=?",secondRecord));
        check("AC09W independent second record may be withdrawn while first record remains pending and immutable",()->
            number("select withdrawn from qc_it_annual_record where record_id=?",secondRecord)==1
                &&"PENDING".equals(text("select status from qc_it_sample_review_task where review_task_id=?",firstReview.reviewId())));
        var pendingUpdate=save(anchor,secondRecord,values(secondProof,true,"独立重交第二场","2026-07-01"),key());
        final long effectiveSecondSub=longValue(pendingUpdate,"subId");
        check("AC10 pending first review permits independent second record update",()->
            number("select latest_sub_id from qc_it_annual_record where record_id=?",secondRecord)==effectiveSecondSub);

        at("2026-10-01T04:00:00Z");var laterFreeze=workflow.freeze(laterStage);
        check("AC11 subsequent stage freezes both exact versions even while first review is pending",()->
            number("select count(*) from qc_it_annual_snapshot_record where freeze_id=?",laterFreeze.getFreezeId())==2
                &&"PENDING".equals(text("select status from qc_it_sample_review_task where review_task_id=?",firstReview.reviewId())));
        sampling.sampleCohort("V2",workflow.window(laterStage).getFinalEndAt());Review laterReview=reviewFor(laterStage);
        var source=context.getBean(QcAnnualMaterialMapper.class).selectRecordReviewSource(firstRecord,firstSub);
        check("AC12 record source is earliest selected review rather than later snapshot review",()->
            longValue(source,"reviewTaskId")==firstReview.reviewId()&&"PENDING".equals(source.get("reviewStatus")));
        user(laterReview.reviewer());
        check("AC13 later reviewer cannot re-adjudicate first record owned by earlier pending review",()->denied(()->{
            review.decideAnnual(laterReview.reviewId(),List.of(decision(firstRecord,firstSub,"0.10"),decision(secondRecord,effectiveSecondSub,"0.20")),null,"不能重审前场",reviewRevision(laterReview.reviewId()),key());return true;}));
        decide(laterReview,List.of(decision(secondRecord,effectiveSecondSub,"0.20")),null,key());
        check("AC14 later stage completes only new record without duplicate first record verdict",()->
            "COMPLETED".equals(text("select status from qc_it_sample_review_task where review_task_id=?",laterReview.reviewId()))
                &&number("select count(*) from qc_it_annual_record_verdict l join qc_it_sample_verdict v on v.verdict_id=l.verdict_id where v.review_task_id=? and l.record_id=?",laterReview.reviewId(),firstRecord)==0);

        at("2026-11-04T04:00:00Z");user(fillerA);
        save(crossOld,null,values(priorYearProof,true,"本期末日前业务","2026-11-03"),key());
        at("2026-11-05T04:00:00Z");
        workflow.freeze(crossOld);var finalFreeze=workflow.freeze(anchor);
        check("AC15 final freeze succeeds with pending old source and never rewrites prior stage snapshots",()->
            number("select count(*) from qc_it_annual_snapshot_record where freeze_id=?",finalFreeze.getFreezeId())==2
                &&number("select sub_id from qc_it_annual_snapshot_record where freeze_id=? and record_id=?",firstFreeze.getFreezeId(),firstRecord)==firstSub
                &&"PENDING".equals(text("select status from qc_it_sample_review_task where review_task_id=?",firstReview.reviewId())));
        sampling.sampleCohort("V2",workflow.window(anchor).getFinalEndAt());Review finalReview=reviewFor(anchor);
        decide(finalReview,List.of(),null,key());
        check("AC16 final review inherits prior reviewed and pending-source records without creating record verdict duplicates",()->
            number("select count(*) from qc_it_annual_record_verdict l join qc_it_sample_verdict v on v.verdict_id=l.verdict_id where v.review_task_id=?",finalReview.reviewId())==0
                &&amount(context.getBean(QcAnnualResultResolver.class).resolve(finalFreeze,workflow.window(anchor)).get("effectiveDeduct")).compareTo(new BigDecimal("0.45"))==0);
        decide(firstReview,List.of(decision(firstRecord,firstSub,"0.40")),null,key());
        check("AC17 delayed source verdict flows into final exactly once without changing frozen material",()->
            amount(context.getBean(QcAnnualResultResolver.class).resolve(finalFreeze,workflow.window(anchor)).get("effectiveDeduct")).compareTo(new BigDecimal("0.60"))==0
                &&number("select count(*) from qc_it_annual_record_verdict where record_id=? and sub_id=?",firstRecord,firstSub)==1
                &&number("select count(*) from qc_it_annual_record_verdict where record_id=? and sub_id=?",secondRecord,effectiveSecondSub)==1);
        user(fillerA);long nextProof=proof(crossNext);
        var next=save(crossNext,null,values(nextProof,true,"新周期首日实际业务","2026-11-05"),key());
        check("AC18 immediately next day starts next assessment cycle retaining November5 real event date",()->
            "2026-11-05".equals(JSON.parseObject(text("select values_json from qc_it_submission where sub_id=?",longValue(next,"subId"))).getString("event_date")));
        long count=number("select count(*) from qc_it_annual_record where collection_task_id=?",crossNext);
        check("AC19 prior November3 event cannot be late-reported into newly opened cycle",()->
            denied(()->{save(crossNext,null,values(nextProof,true,"旧期迟报不能冒充新发生","2026-11-03"),key());return true;})
                &&number("select count(*) from qc_it_annual_record where collection_task_id=?",crossNext)==count);
        check("AC20 closed old cycle rejects upload and save while next cycle remains open",()->
            denied(()->{proof(crossOld);return true;})&&denied(()->{save(crossOld,null,values(priorYearProof,true,"收口后补录","2026-11-03"),key());return true;})
                &&Boolean.TRUE.equals(annual.data(crossNext).get("canWrite")));
        var nextData=annual.data(crossNext);
        check("AC21 collection reports actual cross-year coverage instead of calendar-year label",()->
            "2026-11-05".equals(nextData.get("assessmentCoverageStart"))&&"2027-11-04".equals(nextData.get("assessmentCoverageEnd")));
        at("2027-11-04T04:00:00Z");
        var last=save(crossNext,null,values(nextProof,true,"新周期最后一天业务","2027-11-04"),key());
        check("AC22 assessment end date November4 is inclusive",()->longValue(last,"recordId")!=longValue(next,"recordId"));
        at("2027-11-05T04:00:00Z");
        check("AC23 final clock cutoff rejects writes even before background freeze runs",()->
            workflow.frozen(crossNext)==null&&denied(()->{save(crossNext,null,values(nextProof,true,"作业延迟也不可补交","2027-11-04"),key());return true;}));
        outOfOrderSamplingChecks();
        cutoffAcceptanceChecks();
        check("AC24 new annual flows preserve legacy effective scores",()->originalScores.equals(scores()));
    }

    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        var baseline=new LinkedHashMap<String,Long>();
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            for(String table:List.of("qc_it_workflow_task","qc_it_task_freeze","qc_it_sample_batch","qc_it_sample_review_task","qc_it_annual_collection","qc_it_annual_record"))
                if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing V2 data; refuse continuity fixtures: "+table);
            if(number("select count(*) from qc_it_workflow_year where assessment_year in (2026,2027,2028,2029)")!=0)throw new IllegalStateException("Existing year control");
            orgA=number("select org_id from qc_it_org where org_code='CA011'");orgB=number("select org_id from qc_it_org where org_code='CA012'");
            fillerA=number("select user_id from sys_user where login_name='verify_a_filler'");fillerB=number("select user_id from sys_user where login_name='verify_b_filler'");
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);annual=context.getBean(QcAnnualMaterialService.class);review=context.getBean(QcSampleReviewService.class);
            bindClock(workflow);bindClock(sampling);bindClock(annual);bindClock(review);
            for(String table:List.of("qc_it_task","qc_it_submission","qc_it_attachment","qc_it_submission_attachment","qc_it_review","qc_it_form_def","sys_user","sys_user_role"))baseline.put(table,number("select count(*) from "+table));
            String before=scores();var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status->{try{continuityChecks(before);}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
            check("AC25 all continuity fixture SQL rolls back preserving all four year controls and original tables",()->{
                for(var entry:baseline.entrySet())if(number("select count(*) from "+entry.getKey())!=entry.getValue())return false;
                return before.equals(scores())&&number("select count(*) from qc_it_annual_record")==0&&number("select count(*) from qc_it_workflow_year where assessment_year in (2026,2027,2028,2029)")==0;});
            System.out.println("SUMMARY "+results.size()+" annual continuity checks passed; SQL rolled back");
        } finally {
            for(var c:clocks)c.field().set(c.bean(),c.previous());for(Path file:ownFiles)Files.deleteIfExists(file);
            Files.writeString(root.resolve(".local/annual-continuity-results-20261204.json"),JSONObject.of("results",results,"rolledBack",rolledBack,"ownTasks",ownTasks,"physicalFilesRemoved",ownFiles.stream().allMatch(f->!Files.exists(f)),"browserLoginOrLayout",false).toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
    }
}
