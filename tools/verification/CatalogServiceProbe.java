import java.io.*;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import org.apache.shiro.util.ThreadContext;
import org.springframework.aop.framework.Advised;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.config.RuoYiConfig;

/** Real service integration of installed V3 definitions. Only the retained test database is allowed.
 * Installs immutable, new form IDs explicitly. All task/material/freeze/review fixtures are inside
 * one rollback-only RC transaction; own uploaded files are removed. No browser or real task activation. */
public class CatalogServiceProbe extends SubmissionVersionProbe {
    static final int YEAR=2026;
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final List<Long> ownTasks=new ArrayList<>();
    static final List<Path> ownFiles=new ArrayList<>();
    static final List<ClockBinding> clocks=new ArrayList<>();
    static QcRuleCatalogService catalog;
    static QcWorkflowService workflow;
    static QcSamplingService sampling;
    static QcSampleReviewService sampleReviews;
    static QcAnnualMaterialService annual;
    static boolean rolledBack;
    record ClockBinding(Object target,Field field,Clock original) { }
    record Review(long id,long reviewer) { }

    static void clock(Object bean)throws Exception {
        Object target=bean;while(target instanceof Advised proxy)target=proxy.getTargetSource().getTarget();
        Field field=target.getClass().getDeclaredField("clock");field.setAccessible(true);
        clocks.add(new ClockBinding(target,field,(Clock)field.get(target)));
    }
    static void at(String instant)throws Exception {
        for(var binding:clocks)binding.field().set(binding.target(),Clock.fixed(Instant.parse(instant),ZoneOffset.UTC));
    }
    static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
    static java.util.Date date(LocalDate day){return java.util.Date.from(day.atStartOfDay(ZONE).toInstant());}
    static String scores(){return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));}
    static Set<String> currentFormIds(){var ids=new HashSet<String>();for(var definition:catalog.items())ids.add(definition.getString("formId"));return ids;}
    static Set<String> installedCurrentFormIds(){var current=currentFormIds();var result=new HashSet<String>();for(var row:db.queryForList("select form_id from qc_it_form_def")){String id=String.valueOf(row.get("form_id"));if(current.contains(id))result.add(id);}return result;}
    /** Preserves original legacy definitions and superseded V3 form IDs alike. */
    static String legacyForms(){var current=currentFormIds();return JSON.toJSONString(db.queryForList("select * from qc_it_form_def order by form_id").stream().filter(row->!current.contains(String.valueOf(row.get("form_id")))).toList());}
    static long taskFor(String code,String label,LocalDate due,String variant) {
        user(filler);String period="2026-cat-"+UUID.randomUUID().toString().replace("-","").substring(0,15)+("RB".equals(code)?"-"+variant:"");
        String batch=code.equals("MM")?("PRIVILEGED".equals(variant)?"特权批":"普通批"):label;
        db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,?,?,?,?,'待填报',? from qc_it_item where code=?",
                org,catalog.form(code).getString("formId"),period,batch,java.sql.Date.valueOf(due),filler,code);
        long id=number("select task_id from qc_it_task where period_key=?",period);ownTasks.add(id);clear();return id;
    }
    static QcWorkflowTask config(long id,LocalDate due) {
        var w=new QcWorkflowTask();w.setTaskId(id);w.setWorkflowVersion(2);w.setAssessmentYear(YEAR);
        w.setOpeningDate(date(LocalDate.of(YEAR,1,1)));w.setNormalDueDate(date(due));w.setLateEnabled(false);w.setGraceDays(0);
        w.setPolicyVersion("V2");w.setSourceKind("FORM");w.setScoringMode("BATCH");w.setAssessmentPhase("BATCH");return w;
    }
    static long configured(String code,String label,LocalDate due,String variant) {
        long id=taskFor(code,label,due,variant);catalog.configureTask(id,variant,config(id,due));return id;
    }
    static long proof(long task,String field)throws Exception {
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",bytes);byte[] payload=bytes.toByteArray();
        MultipartFile file=new MultipartFile(){
            public String getName(){return "file";}public String getOriginalFilename(){return "catalog-service-probe.png";}
            public String getContentType(){return "image/png";}public boolean isEmpty(){return false;}public long getSize(){return payload.length;}
            public byte[] getBytes(){return payload;}public InputStream getInputStream(){return new ByteArrayInputStream(payload);}
            public void transferTo(File target)throws IOException{Files.write(target.toPath(),payload);}
        };
        var attachment=context.getBean(QcAttachmentService.class).upload(file,field,task);
        Path base=Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        if(!attachment.getFilePath().startsWith("/profile/"))throw new IllegalStateException("Unexpected own upload URL");
        Path own=base.resolve(attachment.getFilePath().substring(9)).normalize();
        if(!own.startsWith(base))throw new IllegalStateException("Own file escaped test upload root");
        ownFiles.add(own);return attachment.getAttId();
    }
    static JSONObject values(String code,long task)throws Exception {
        JSONObject result=new JSONObject();
        for(Object raw:catalog.form(code).getJSONObject("formJson").getJSONArray("fields")) {
            var field=(JSONObject)raw;String key=field.getString("key"),type=field.getString("type");
            if(field.getBooleanValue("serverDerived"))continue;
            switch(type) {
                case "boolean":result.put(key,true);break;
                case "number":result.put(key,0);break;
                case "date":result.put(key,"2026-04-15");break;
                case "file":case "photo":result.put(key,field.getBooleanValue("required")?JSONArray.of(proof(task,key)):new JSONArray());break;
                case "table":
                    if(field.getBooleanValue("required")) {
                        JSONArray row=new JSONArray();for(Object column:field.getJSONArray("columns"))row.add("自有验证记录");
                        result.put(key,JSONArray.of(row));
                    } else result.put(key,new JSONArray());break;
                case "select":result.put(key,field.getJSONArray("options").get(0));break;
                default:result.put(key,field.getBooleanValue("required")?"自有验证记录":"");break;
            }
        }
        return result;
    }
    static long save(long task,JSONObject values){user(filler);return ((Number)submissions.submit(task,values.toJSONString(),key(),revision(task)).get("subId")).longValue();}
    static boolean deduct(QcTaskFreeze freeze,String amount){return freeze.getInitialDeduct().compareTo(new BigDecimal(amount))==0;}
    static Review sampled(long task) {
        var batch=sampling.sampleCohort("V2",workflow.window(task).getFinalEndAt());
        if(batch.getPopulationSize()!=1 || batch.getSampleSize()!=1)throw new AssertionError("Dedicated fixture pool must contain exactly one material");
        var row=db.queryForMap("select r.review_task_id,r.reviewer_id from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",task);
        return new Review(((Number)row.get("review_task_id")).longValue(),((Number)row.get("reviewer_id")).longValue());
    }
    static long reviewRevision(long review){return number("select row_revision from qc_it_sample_review_task where review_task_id=?",review);}
    static JSONArray facts(String code,Map<String,BigDecimal> amounts) {
        var rule=JSON.parseObject(catalog.rule(code,"DEFAULT"));JSONArray result=new JSONArray();
        for(Object raw:rule.getJSONObject("scorePolicy").getJSONArray("components")) {
            String id=((JSONObject)raw).getString("id");result.add(JSONObject.of("componentId",id,"ruleId","manual:"+id,"factCode","manual:"+id,
                "points",amounts.getOrDefault(id,BigDecimal.ZERO),"reason","依据冻结材料人工核验的本轮最终分项"));
        }
        return result;
    }
    static void decide(Review review,String conclusion,String amount,JSONArray facts,String correction,String request) {
        user(review.reviewer());sampleReviews.decideComponents(review.id(),conclusion,amount==null?null:new BigDecimal(amount),
            "扣分".equals(conclusion)?"按各分项最终裁定":"", "正式目录服务回归",correction,reviewRevision(review.id()),request,facts);
    }

    static void exercise()throws Exception {
        String beforeScores=scores(),beforeForms=legacyForms();
        at("2026-05-05T04:00:00Z");
        long ppl=configured("PPL","PPL正式表单",LocalDate.of(YEAR,5,10),"DEFAULT");
        user(filler);var pplValues=values("PPL",ppl);long table8=proof(ppl,"sheet");pplValues.put("sheet",JSONArray.of(table8));long pplSub=save(ppl,pplValues);
        check("CS03 PPL may submit table8 without table7 and does not grade within the open window",()->
            "已提交".equals(text("select status from qc_it_submission where sub_id=?",pplSub))
                &&number("select count(*) from qc_it_task_freeze where task_id=?",ppl)==0&&beforeScores.equals(scores()));
        check("CS04 PPL submission snapshots formal profile and does not overwrite old forms",()->
            "V3".equals(JSON.parseObject(text("select form_snapshot_json from qc_it_submission where sub_id=?",pplSub)).getString("validationProfile"))&&beforeForms.equals(legacyForms()));
        at("2026-05-11T04:00:00Z");var pplFreeze=workflow.freeze(ppl);Review pplReview=sampled(ppl);
        check("CS05 PPL real freeze deducts one missing table point with three explicit component facts",()->
            deduct(pplFreeze,"1")&&JSON.parseObject(pplFreeze.getInitialDetailJson()).getIntValue("version")==3
                &&JSON.parseObject(pplFreeze.getInitialDetailJson()).getJSONArray("componentTotals").size()==3);
        check("CS06 PPL sampled material exposes formal rule and initial component detail",()->{
            user(pplReview.reviewer());var material=sampleReviews.material(pplReview.id());
            return material.get("ruleJson")!=null&&material.get("initialComponentDetailJson")!=null;
        });
        var totalTwo=facts("PPL",Map.of("table7",new BigDecimal("1"),"content",new BigDecimal("1")));
        check("CS07 V3 scalar-only review is refused instead of guessing allocation",()->denied(()->{decide(pplReview,"扣分","2",null,null,key());return true;})&&number("select count(*) from qc_it_sample_verdict where review_task_id=?",pplReview.id())==0);
        var unknown=JSON.parseArray(totalTwo.toJSONString());unknown.getJSONObject(0).put("componentId","unapproved");
        check("CS08 unknown component fails without a verdict",()->denied(()->{decide(pplReview,"扣分","2",unknown,null,key());return true;})&&number("select count(*) from qc_it_sample_verdict where review_task_id=?",pplReview.id())==0);
        var duplicate=JSON.parseArray(totalTwo.toJSONString());duplicate.add(duplicate.getJSONObject(0));
        check("CS09 duplicate final fact identity is refused",()->denied(()->{decide(pplReview,"扣分","2",duplicate,null,key());return true;}));
        check("CS10 client scalar cannot differ from server component total",()->denied(()->{decide(pplReview,"扣分","1",totalTwo,null,key());return true;}));
        String reviewKey=key();decide(pplReview,"扣分","2",totalTwo,null,reviewKey);long effective=number("select effective_verdict_id from qc_it_sample_review_task where review_task_id=?",pplReview.id());
        check("CS11 final table7 shortage plus content defect replaces the round with two rather than adding or erasing",()->
            number("select count(*) from qc_it_sample_verdict where review_task_id=?",pplReview.id())==1
                &&db.queryForObject("select effective_deduct from qc_it_sample_review_task where review_task_id=?",BigDecimal.class,pplReview.id()).compareTo(new BigDecimal("2"))==0
                &&text("select component_detail_json from qc_it_sample_verdict where verdict_id=?",effective)!=null&&deduct(workflow.frozen(ppl),"1"));
        decide(pplReview,"扣分","2",totalTwo,null,reviewKey);
        check("CS12 identical component request retry returns the one existing verdict",()->number("select count(*) from qc_it_sample_verdict where review_task_id=?",pplReview.id())==1);
        var zero=facts("PPL",Map.of());
        check("CS13 lowering completed component verdict requires correction reason",()->denied(()->{decide(pplReview,"扣分","0",zero,null,key());return true;})&&number("select effective_verdict_id from qc_it_sample_review_task where review_task_id=?",pplReview.id())==effective);
        decide(pplReview,"扣分","0",zero,"原证据误判，经核对更正",key());
        check("CS14 correcting replaces effective result while preserving immutable initial material and former verdict",()->
            number("select count(*) from qc_it_sample_verdict where review_task_id=?",pplReview.id())==2
                &&db.queryForObject("select effective_deduct from qc_it_sample_review_task where review_task_id=?",BigDecimal.class,pplReview.id()).signum()==0
                &&deduct(workflow.frozen(ppl),"1")&&number("select frozen_sub_id from qc_it_task_freeze where task_id=?",ppl)==pplSub);

        at("2026-05-05T04:00:00Z");long smcn=configured("SMCN","SMCN零分母",LocalDate.of(YEAR,5,11),"DEFAULT");user(filler);
        var smcnValues=values("SMCN",smcn);smcnValues.put("should",0);smcnValues.put("signed",0);long smcnSub=save(smcn,smcnValues);
        var invalid=JSON.parseObject(smcnValues.toJSONString());invalid.put("signed",1);
        check("CS15 SMCN numerator cannot exceed zero denominator and creates no second version",()->denied(()->{save(smcn,invalid);return true;})&&number("select count(*) from qc_it_submission where task_id=?",smcn)==1);
        at("2026-05-12T04:00:00Z");var smcnFreeze=workflow.freeze(smcn);var smcnBatch=sampling.sampleCohort("V2",workflow.window(smcn).getFinalEndAt());
        check("CS16 formal SMCN zero zero retains material deducts two and uses ordinary sixty percent cohort",()->
            deduct(smcnFreeze,"2")&&Objects.equals(smcnFreeze.getFrozenSubId(),smcnSub)&&smcnBatch.getPopulationSize()==1&&smcnBatch.getSampleSize()==1);

        at("2026-05-05T04:00:00Z");long mmsq=configured("MMSQ","MMSQ明确否",LocalDate.of(YEAR,5,12),"DEFAULT");user(filler);
        var mmsqValues=values("MMSQ",mmsq);var unanswered=JSON.parseObject(mmsqValues.toJSONString());unanswered.remove("chk_len");
        check("CS17A explicit yes no answer is required and absence cannot silently mean false",()->denied(()->{save(mmsq,unanswered);return true;})&&number("select count(*) from qc_it_submission where task_id=?",mmsq)==0);
        mmsqValues.put("chk_len",false);mmsqValues.put("nsup","不支持且已商议，说明不自动免扣");save(mmsq,mmsqValues);
        at("2026-05-13T04:00:00Z");var mmsqFreeze=workflow.freeze(mmsq);
        check("CS17 formal MMSQ explicit no deducts fifty hundredths despite unsupported explanation",()->deduct(mmsqFreeze,"0.5")&&JSON.parseObject(mmsqFreeze.getValuesSnapshotJson()).getBoolean("chk_len")==Boolean.FALSE);

        at("2026-05-05T04:00:00Z");long mm=configured("MM","MM普通批",LocalDate.of(YEAR,5,13),"ORDINARY");user(filler);
        var mmValues=values("MM",mm);mmValues.put("system_changes",JSONArray.of(JSONArray.of("HIS","2026-04-28"),JSONArray.of("OA","2026-05-01")));
        var tampered=JSON.parseObject(mmValues.toJSONString());tampered.put("batch_type","特权");
        check("CS18 MM submission cannot change server-selected batch using a hidden client field",()->denied(()->{save(mm,tampered);return true;})&&number("select count(*) from qc_it_submission where task_id=?",mm)==0);
        save(mm,mmValues);at("2026-05-14T04:00:00Z");var mmFreeze=workflow.freeze(mm);
        check("CS19 MM stores each system date in one independent ordinary task without anomaly penalties",()->
            deduct(mmFreeze,"0")&&"普通批".equals(text("select batch from qc_it_task where task_id=?",mm))
                &&JSON.parseObject(mmFreeze.getValuesSnapshotJson()).getJSONArray("system_changes").size()==2);

        at("2026-05-05T04:00:00Z");long pldc=configured("PLDC","PLDC零报备",LocalDate.of(YEAR,5,14),"DEFAULT");user(filler);
        var pldcValues=values("PLDC",pldc);var positive=JSON.parseObject(pldcValues.toJSONString());positive.put("pldc_cnt",1);
        check("CS20 PLDC positive activity still requires ledger before any submission",()->denied(()->{save(pldc,positive);return true;})&&number("select count(*) from qc_it_submission where task_id=?",pldc)==0);
        save(pldc,pldcValues);at("2026-05-15T04:00:00Z");var pldcFreeze=workflow.freeze(pldc);
        check("CS21 PLDC explicit active zero report is valid and distinct from total nonreport",()->deduct(pldcFreeze,"0")&&pldcFreeze.getFrozenSubId()!=null);

        at("2026-05-05T04:00:00Z");long qxqd=configured("QXQD","QXQD请求台账",LocalDate.of(YEAR,5,15),"QUARTER");user(filler);
        var qxqdValues=values("QXQD",qxqd);var inconsistent=JSON.parseObject(qxqdValues.toJSONString());inconsistent.put("overdues",1);
        check("CS22 QXQD zero request cannot simultaneously declare an overdue incident",()->denied(()->{save(qxqd,inconsistent);return true;})&&number("select count(*) from qc_it_submission where task_id=?",qxqd)==0);
        qxqdValues.put("qxqd_cnt",3);qxqdValues.put("qxqd_ok",0);qxqdValues.put("overdues",0);qxqdValues.put("unexplained_refusals",0);save(qxqd,qxqdValues);
        at("2026-05-16T04:00:00Z");var qxqdFreeze=workflow.freeze(qxqd);
        check("CS23 QXQD uncompleted but legally processing requests are not automatically fabricated as overdue",()->deduct(qxqdFreeze,"0"));

        intervalChecks();declarationChecks();annualChecks();user(filler);
        rbChecks();
        check("CS32 whole service flow preserves all legacy forms and score rows",()->beforeForms.equals(legacyForms())&&beforeScores.equals(scores()));
    }

    static void rbChecks()throws Exception {
        at("2026-11-03T04:00:00Z");LocalDate due=LocalDate.of(YEAR,11,10);long rb=taskFor("RB","RB季度逐件",due,"Q4");
        var config=config(rb,due);config.setOpeningDate(date(LocalDate.of(YEAR,10,1)));catalog.configureTask(rb,"Q4",config);
        check("CS31 approved RB creates one immutable calendar and one ordinary quarterly membership",()->workflow.window(rb)!=null&&number("select count(*) from qc_it_rb_calendar where task_id=? and assessment_year=2026 and quarter_no=4 and expected_reports=7",rb)==1&&number("select count(*) from qc_it_sample_member where task_id=?",rb)==1);
        user(filler);var input=values("RB",rb);long report=proof(rb,"report_files");input.put("reports",JSONArray.of(JSONArray.of("MONTHLY","2026-10-31",String.valueOf(report))));input.put("report_files",JSONArray.of(report));
        check("CS31A filler input fixture does not fabricate server derived numerator denominator or unclosed quantity",()->!input.containsKey("expected_reports")&&!input.containsKey("present_reports")&&!input.containsKey("major_unclosed"));
        long sub=save(rb,input);var saved=JSON.parseObject(text("select values_json from qc_it_submission where sub_id=?",sub));
        check("CS31B ordinary submission derives seven expected and one real calendar report before form validation",()->saved.getIntValue("expected_reports")==7&&saved.getIntValue("present_reports")==1&&saved.getIntValue("major_unclosed")==0&&number("select count(*) from qc_it_submission_attachment where sub_id=? and att_id=?",sub,report)==1);
        var forged=JSON.parseObject(input.toJSONString());forged.put("expected_reports",0);forged.put("present_reports",999);forged.put("major_unclosed",999);
        long corrected=save(rb,forged);var derived=JSON.parseObject(text("select values_json from qc_it_submission where sub_id=?",corrected));
        check("CS31C client supplied derived counts cannot change the actual report denominator or closure facts",()->derived.getIntValue("expected_reports")==7&&derived.getIntValue("present_reports")==1&&derived.getIntValue("major_unclosed")==0&&number("select count(*) from qc_it_submission where task_id=?",rb)==2);
        at("2026-11-11T04:00:00Z");var frozen=workflow.freeze(rb);
        check("CS31D final quarter freezes exact calendar report evidence and deducts1.71 without an invented closure penalty",()->deduct(frozen,"1.71")&&JSON.parseObject(frozen.getValuesSnapshotJson()).getIntValue("expected_reports")==7&&JSON.parseObject(frozen.getValuesSnapshotJson()).getIntValue("present_reports")==1);
    }

    static void intervalChecks()throws Exception {
        at("2026-04-16T04:00:00Z");long q1=configured("QXSC","第一次审查",LocalDate.of(YEAR,4,20),"DEFAULT");user(filler);
        var first=values("QXSC",q1);first.put("review_date","2026-04-15");first.put("perm_list",JSONArray.of(proof(q1,"perm_list")));save(q1,first);
        at("2026-10-15T04:00:00Z");long q2=configured("QXSC","不足六个月",LocalDate.of(YEAR,10,20),"DEFAULT");user(filler);
        var second=values("QXSC",q2);second.put("review_date","2026-10-14");second.put("perm_list",JSONArray.of(proof(q2,"perm_list")));
        var fake=JSON.parseObject(second.toJSONString());fake.put("_qc_previous_date","2025-01-01");
        check("CS25 client cannot forge trusted previous-round context",()->denied(()->{save(q2,fake);return true;})&&number("select count(*) from qc_it_submission where task_id=?",q2)==0);
        save(q2,second);at("2026-10-21T04:00:00Z");
        check("CS25O interval-dependent later batch cannot freeze before the registered prior batch and leaves no partial freeze",()->
            denied(()->{workflow.freeze(q2);return true;})&&workflow.frozen(q2)==null
                &&number("select count(*) from qc_it_task_freeze where task_id=?",q2)==0);
        at("2026-04-21T04:00:00Z");var firstFreeze=workflow.freeze(q1);
        check("CS24 QXSC actual first round does not invent an earlier execution date",()->deduct(firstFreeze,"0"));
        at("2026-10-21T04:00:00Z");var secondFreeze=workflow.freeze(q2);
        check("CS26 QXSC just below six natural months uses the server prior actual date and deducts one round",()->deduct(secondFreeze,"1.5"));
        at("2026-10-21T04:00:00Z");long q3=configured("QXSC","恰好六个月",LocalDate.of(YEAR,10,22),"DEFAULT");user(filler);
        var third=values("QXSC",q3);third.put("review_date","2026-10-15");third.put("perm_list",JSONArray.of(proof(q3,"perm_list")));save(q3,third);
        at("2026-10-23T04:00:00Z");var thirdFreeze=workflow.freeze(q3);
        check("CS27 interval-invalid second round does not become a new baseline that wrongly penalizes valid third round",()->deduct(thirdFreeze,"0"));
        long retro=taskFor("QXSC","禁止补登记早期轮次",LocalDate.of(YEAR,10,1),"DEFAULT");
        check("CS27R an earlier interval batch cannot be retroactively registered after a later batch froze",()->
            denied(()->{catalog.configureTask(retro,"DEFAULT",config(retro,LocalDate.of(YEAR,10,1)));return true;})
                &&workflow.window(retro)==null&&number("select count(*) from qc_it_sample_member where task_id=?",retro)==0);
        at("2026-04-16T04:00:00Z");long h1=configured("HFTL","恢复验证缺件",LocalDate.of(YEAR,4,21),"DEFAULT");user(filler);
        var hftl=values("HFTL",h1);hftl.put("drill_date","2026-04-15");hftl.put("rec",JSONArray.of(proof(h1,"rec")));save(h1,hftl);
        at("2026-04-22T04:00:00Z");var hftlFreeze=workflow.freeze(h1);
        check("CS28 HFTL may report without verification evidence and deducts only the stated half point",()->deduct(hftlFreeze,"0.5")&&hftlFreeze.getFrozenSubId()!=null);
    }
    static void annualChecks()throws Exception {
        at("2026-04-29T04:00:00Z");long anchor=configured("PX","年度培训收口",LocalDate.of(YEAR,11,4),"FINAL");user(filler);
        long stage=taskFor("PX","年度培训阶段",LocalDate.of(YEAR,5,31),"PHASE");var stageConfig=config(stage,LocalDate.of(YEAR,5,31));
        check("CS29S annual phase configuration cannot silently create a second final collection",()->
            denied(()->{catalog.configureTask(stage,"PHASE",stageConfig);return true;})&&workflow.window(stage)==null);
        catalog.configureAnnualStage(stage,anchor,stageConfig);
        user(filler);var training=values("PX",anchor);training.put("date","2026-04-28");training.put("attend",10);
        var emptyProof=JSON.parseObject(training.toJSONString());emptyProof.put("signin",new JSONArray());
        check("CS29A annual blank proof declaration cannot manufacture a countable training event",()->
            denied(()->{annual.saveRecord(anchor,null,emptyProof.toJSONString(),key(),revision(anchor),null);return true;})
                &&number("select count(*) from qc_it_annual_record where collection_task_id=?",anchor)==0);
        var saved=annual.saveRecord(anchor,null,training.toJSONString(),key(),revision(anchor),null);
        long record=((Number)saved.get("recordId")).longValue(),sub=((Number)saved.get("subId")).longValue();
        at("2026-06-01T04:00:00Z");var phaseFreeze=workflow.freeze(stage);Review review=sampled(stage);user(review.reviewer());
        var pass=new HashMap<String,Object>();pass.put("recordId",record);pass.put("subId",sub);pass.put("conclusion","通过");
        sampleReviews.decideAnnual(review.id(),List.of(pass),"保留本场缺考核初判",null,reviewRevision(review.id()),key());
        check("CS29 PX missing exam may submit, phase deducts half point without future missing-session penalty, pass locks material",()->
            deduct(phaseFreeze,"0.5")&&number("select locked_sub_id from qc_it_annual_record where record_id=?",record)==sub
                &&db.queryForObject("select effective_deduct from qc_it_sample_review_task where review_task_id=?",BigDecimal.class,review.id()).compareTo(new BigDecimal("0.5"))==0);
        user(filler);check("CS30 completed annual review cannot be escaped by withdrawing or replacing its record",()->
            denied(()->{annual.withdrawRecord(anchor,record,number("select record_revision from qc_it_annual_record where record_id=?",record));return true;})
                &&denied(()->{annual.saveRecord(anchor,record,training.toJSONString(),key(),revision(anchor),number("select record_revision from qc_it_annual_record where record_id=?",record));return true;}));
        at("2026-07-02T04:00:00Z");user(filler);var next=values("PX",anchor);next.put("date","2026-07-01");next.put("exam",JSONArray.of(proof(anchor,"exam")));
        annual.saveRecord(anchor,null,next.toJSONString(),key(),revision(anchor),null);
        at("2026-11-05T04:00:00Z");var finalFreeze=workflow.freeze(anchor);
        var result=context.getBean(QcAnnualResultResolver.class).resolve(finalFreeze,workflow.window(anchor));
        check("CS30F final automatically reuses two real records and old half-point defect without duplicate stage scoring",()->
            ((Number)result.get("recordCount")).intValue()==2&&new BigDecimal(String.valueOf(result.get("effectiveDeduct"))).compareTo(new BigDecimal("0.5"))==0
                &&result.get("effectiveComponentDetailJson")!=null&&number("select count(*) from qc_it_annual_record_verdict where record_id=? and sub_id=?",record,sub)==1);
    }

    static JSONObject declaration(long collection) {
        return JSON.parseObject(JSON.toJSONString(annual.data(collection).get("declaration")));
    }
    static void declarationChecks()throws Exception {
        at("2026-04-29T04:00:00Z");
        long collection=configured("ZHLC","账号年度类型声明",LocalDate.of(YEAR,11,2),"FINAL");user(filler);
        long revisionBefore=revision(collection);
        var saved=annual.saveDeclaration(collection,List.of("禁用"),"本年度尚未发生禁用案例",revisionBefore);
        var first=declaration(collection);
        check("CS-D01 yearly no-occurrence declaration saves actor and version without creating any countable case or submission",()->
            first.getJSONArray("types").equals(JSONArray.of("禁用"))&&first.getIntValue("revision")==1&&first.getLongValue("actorId")==filler
                &&first.getLong("acceptedAt")!=null&&((Number)saved.get("rowRevision")).longValue()==revisionBefore+1
                &&number("select count(*) from qc_it_annual_record where collection_task_id=?",collection)==0
                &&number("select count(*) from qc_it_submission where task_id=?",collection)==0);
        String historyBefore=text("select declaration_json from qc_it_annual_collection where collection_task_id=?",collection);
        check("CS-D02 unrecognized operation types reject without changing declaration history or task revision",()->
            denied(()->{annual.saveDeclaration(collection,List.of("删除"),"不支持的操作类型",revision(collection));return true;})
                &&historyBefore.equals(text("select declaration_json from qc_it_annual_collection where collection_task_id=?",collection))
                &&revision(collection)==revisionBefore+1);
        check("CS-D03 stale collection revision cannot replace a newer declaration",()->
            denied(()->{annual.saveDeclaration(collection,List.of("变更"),"过期页面覆盖",revisionBefore);return true;})
                &&historyBefore.equals(text("select declaration_json from qc_it_annual_collection where collection_task_id=?",collection)));
        long nonAccount=configured("LZDG","离转岗不接受账号类型声明",LocalDate.of(YEAR,11,3),"FINAL");user(filler);
        check("CS-D04 no-occurrence declaration is restricted to ZHLC and cannot attach to another annual item",()->
            denied(()->{annual.saveDeclaration(nonAccount,List.of("禁用"),"非账号事项不适用",revision(nonAccount));return true;})
                &&text("select declaration_json from qc_it_annual_collection where collection_task_id=?",nonAccount)==null);
        user(filler);var accountCase=values("ZHLC",collection);accountCase.put("case_type","新增");accountCase.put("case_date","2026-04-28");
        annual.saveRecord(collection,null,accountCase.toJSONString(),key(),revision(collection),null);
        long stage=taskFor("ZHLC","账号类型声明中期快照",LocalDate.of(YEAR,6,30),"PHASE");var stageConfig=config(stage,LocalDate.of(YEAR,6,30));
        catalog.configureAnnualStage(stage,collection,stageConfig);
        at("2026-07-01T04:00:00Z");var phase=workflow.freeze(stage);sampled(stage);user(filler);
        annual.saveDeclaration(collection,List.of("变更","禁用"),"年度声明更新，已有新增案例另行保留",revision(collection));
        var second=declaration(collection);
        check("CS-D05 declaration updates append version history while keeping the submitted case count unchanged",()->
            second.getIntValue("revision")==2&&second.getJSONArray("types").equals(JSONArray.of("变更","禁用"))
                &&JSON.parseArray(text("select declaration_json from qc_it_annual_collection where collection_task_id=?",collection)).size()==2
                &&number("select count(*) from qc_it_annual_record where collection_task_id=?",collection)==1
                &&number("select count(*) from qc_it_submission where task_id=?",collection)==1);
        at("2026-11-03T04:00:00Z");var finalFreeze=workflow.freeze(collection);
        var snapshot=JSON.parseObject(finalFreeze.getRuleSnapshotJson()).getJSONObject("declarationSnapshot");
        check("CS-D06 each immutable freeze retains the declaration effective at its own cutoff",()->
            JSON.parseObject(phase.getRuleSnapshotJson()).getJSONObject("declarationSnapshot").getIntValue("revision")==1
                &&snapshot.getIntValue("revision")==2&&snapshot.getJSONArray("types").equals(JSONArray.of("变更","禁用"))
                &&number("select count(*) from qc_it_annual_snapshot_record where freeze_id=?",finalFreeze.getFreezeId())==1);
        Review review=sampled(collection);user(review.reviewer());
        check("CS-D07 assigned reviewer sees the frozen declaration beside case material without an extra fabricated record",()->{
            var data=sampleReviews.material(review.id());var declaration=JSON.parseObject(JSON.toJSONString(data.get("declarationSnapshot")));
            return declaration.getIntValue("revision")==2&&declaration.getJSONArray("types").equals(JSONArray.of("变更","禁用"))
                &&((List<?>)data.get("annualRecords")).size()==1;
        });
        user(filler);String frozenHistory=text("select declaration_json from qc_it_annual_collection where collection_task_id=?",collection);
        check("CS-D08 declaration cannot be changed after final cutoff and existing history remains intact",()->
            denied(()->{annual.saveDeclaration(collection,List.of(),"截止后撤销声明",revision(collection));return true;})
                &&frozenHistory.equals(text("select declaration_json from qc_it_annual_collection where collection_task_id=?",collection)));
    }

    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0",
                "--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),
                "--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            if(number("select count(*) from qc_it_workflow_task")!=0)throw new IllegalStateException("Existing V2 tasks; do not mix real cohorts with fixtures");
            if(number("select count(*) from qc_it_workflow_year where assessment_year=?",YEAR)!=0)throw new IllegalStateException("Existing annual control; refuse fixture year reuse");
            if(number("select count(*) from information_schema.columns where table_schema=database() and table_name in ('qc_it_sample_verdict','qc_it_annual_record_verdict') and column_name='component_detail_json'")!=2)throw new IllegalStateException("Apply component migration to the retained test database first");
            if(number("select count(*) from information_schema.columns where table_schema=database() and table_name='qc_it_annual_collection' and column_name='declaration_json'")!=1)throw new IllegalStateException("Apply non-counting annual declaration migration first");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            submissions=context.getBean(IQcSubmissionService.class);catalog=context.getBean(QcRuleCatalogService.class);workflow=context.getBean(QcWorkflowService.class);
            sampling=context.getBean(QcSamplingService.class);sampleReviews=context.getBean(QcSampleReviewService.class);annual=context.getBean(QcAnnualMaterialService.class);
            clock(workflow);clock(sampling);clock(sampleReviews);clock(annual);clock(context.getBean(QcYearService.class));clock(context.getBean(QcRbService.class));
            String oldForms=legacyForms();int before=installedCurrentFormIds().size();long formTotalBefore=number("select count(*) from qc_it_form_def");
            int installed=catalog.installForms();
            check("CS01 installing current37 definitions adds only missing immutable IDs and preserves superseded V3 forms",()->installed==37-before&&installedCurrentFormIds().size()==37&&number("select count(*) from qc_it_form_def")==formTotalBefore+installed&&oldForms.equals(legacyForms()));
            check("CS02 identical formal form installation is idempotent and leaves legacy definitions intact",()->catalog.installForms()==0&&oldForms.equals(legacyForms()));
            long tasksBefore=number("select count(*) from qc_it_task"),subsBefore=number("select count(*) from qc_it_submission"),attsBefore=number("select count(*) from qc_it_attachment");String scoresBefore=scores();
            var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status->{try{exercise();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
            check("CS33 complete fixture rollback preserves old tasks materials scores and the explicitly installed forms",()->
                number("select count(*) from qc_it_task")==tasksBefore&&number("select count(*) from qc_it_submission")==subsBefore&&number("select count(*) from qc_it_attachment")==attsBefore
                    &&number("select count(*) from qc_it_workflow_task")==0&&number("select count(*) from qc_it_workflow_year where assessment_year=?",YEAR)==0
                    &&scoresBefore.equals(scores())&&oldForms.equals(legacyForms())&&installedCurrentFormIds().size()==37&&number("select count(*) from qc_it_form_def")==formTotalBefore+installed);
        } finally {
            for(var binding:clocks)binding.field().set(binding.target(),binding.original());for(Path file:ownFiles)Files.deleteIfExists(file);
            if(rolledBack)check("CS34 own physical proof files are removed after SQL rollback",()->ownFiles.stream().noneMatch(Files::exists));
            Files.writeString(root.resolve(".local/catalog-service-results-20261207.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"ownTaskIds",ownTasks,
                "physicalFilesRemoved",ownFiles.stream().noneMatch(Files::exists),"formalFormsPersisted",true,"browserAcceptance",false,
                "scope","real catalog form submission freeze sampling component review and annual inheritance; no original database or real task conversion").toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
        System.out.println("SUMMARY "+results.size()+" formal catalog service checks passed; own task SQL rolled back and own uploads removed");
    }
}
