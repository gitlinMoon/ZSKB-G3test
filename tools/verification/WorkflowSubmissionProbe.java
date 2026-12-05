import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.math.BigDecimal;
import java.time.*;
import java.lang.reflect.Field;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.aop.framework.Advised;
import org.springframework.web.multipart.MultipartFile;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.config.RuoYiConfig;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.QcWorkflowMapper;
import com.ca.report.it.service.*;

/** Real V2 submit/withdraw/freeze regression. Only self-created fixtures are used.
 * SQL rolls back; own physical uploads are removed. No global batch scanner is run. */
public class WorkflowSubmissionProbe extends SubmissionVersionProbe {
    static final List<Path> createdFiles=new ArrayList<>();
    static final List<Long> taskIds=new ArrayList<>(),attachmentIds=new ArrayList<>();
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final LocalDate OPEN=LocalDate.of(2026,12,1),DUE=LocalDate.of(2026,12,10);
    static final String RULE="{\"version\":2,\"missing_submission\":{\"points\":0.75,\"reason\":\"本批未有效提交\"},\"checks\":[{\"op\":\"bool_false\",\"field\":\"answer\",\"per\":0.25,\"desc\":\"自报选否\"},{\"op\":\"count_lt\",\"field\":\"samples\",\"expected\":5,\"per\":0.80,\"desc\":\"样本不足\"}]}";
    static QcWorkflowService workflow;
    static QcWorkflowMapper workflowMapper;
    static Object clockTarget;
    static Field clockField;
    static Clock previousClock;
    static String formId;

    static java.util.Date date(LocalDate day){return java.util.Date.from(day.atStartOfDay(ZONE).toInstant());}
    static void at(String instant)throws Exception {clockField.set(clockTarget,Clock.fixed(Instant.parse(instant),ZoneOffset.UTC));}
    static void prepareClock()throws Exception {
        clockTarget=workflow;
        while(clockTarget instanceof Advised advised)clockTarget=advised.getTargetSource().getTarget();
        clockField=clockTarget.getClass().getDeclaredField("clock");clockField.setAccessible(true);
        previousClock=(Clock)clockField.get(clockTarget);
    }
    static long newTask(String label) {
        long id=task(label,20,"MMSQ");taskIds.add(id);
        db.update("update qc_it_task set form_id=?,due_date=? where task_id=?",formId,java.sql.Date.valueOf(DUE),id);
        return id;
    }
    static QcWorkflowTask config(long taskId,boolean late,int days) {
        var c=new QcWorkflowTask();c.setTaskId(taskId);c.setWorkflowVersion(2);c.setAssessmentYear(2026);
        c.setOpeningDate(date(OPEN));c.setNormalDueDate(date(DUE));c.setLateEnabled(late);c.setGraceDays(days);
        c.setSourceKind("FORM");c.setPolicyVersion("V2");c.setInitialRuleJson(RULE);c.setFullScoreSnapshot(new BigDecimal("3.00"));return c;
    }
    static long screenshot(long taskId)throws Exception {
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",bytes);byte[] payload=bytes.toByteArray();
        MultipartFile file=new MultipartFile() {
            public String getName(){return "file";}public String getOriginalFilename(){return "workflow-submission-probe.png";}
            public String getContentType(){return "image/png";}public boolean isEmpty(){return false;}public long getSize(){return payload.length;}
            public byte[] getBytes(){return payload;}public InputStream getInputStream(){return new ByteArrayInputStream(payload);}
            public void transferTo(File dest)throws IOException{Files.write(dest.toPath(),payload);}
        };
        var attachment=context.getBean(QcAttachmentService.class).upload(file,"proof",taskId);
        Path base=Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        if(!attachment.getFilePath().startsWith("/profile/"))throw new IllegalStateException("Unexpected own upload path");
        Path own=base.resolve(attachment.getFilePath().substring("/profile/".length())).normalize();
        if(!own.startsWith(base))throw new IllegalStateException("Upload outside test profile");
        createdFiles.add(own);attachmentIds.add(attachment.getAttId());return attachment.getAttId();
    }
    static JSONObject values(long att,boolean answer,int samples){return JSONObject.of("answer",answer,"samples",samples,"proof",JSONArray.of(att));}
    static long submitValues(long taskId,JSONObject value){return ((Number)submissions.submit(taskId,value.toJSONString(),key(),revision(taskId)).get("subId")).longValue();}
    static String oldScoreState(){return JSON.toJSONString(db.queryForList("select score_id,final_score,deduct_json from qc_it_score_detail where org_id=? and year=2026 order by score_id",org));}
    static boolean rejectsNewWorkflow(Check action)throws Exception {
        try { action.run();return false; }
        catch(com.ruoyi.common.exception.ServiceException e){return e.getMessage()!=null&&e.getMessage().contains("新流程");}
    }
    static long countFreezes(long taskId){return number("select count(*) from qc_it_task_freeze where task_id=?",taskId);}
    static void replaceFormSchema(String schema) {
        db.update("update qc_it_form_def set form_json=? where form_id=?",schema,formId);
        // Direct JDBC fixture mutations must invalidate this transaction's MyBatis local cache.
        context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();
    }
    static void createForm() {
        formId="F_V2_"+UUID.randomUUID().toString().replace("-","").substring(0,10);
        String schema=JSONObject.of("fields",JSONArray.of(
            JSONObject.of("key","answer","label","是否符合","type","boolean","required",true),
            JSONObject.of("key","samples","label","上报样本数","type","number","required",true),
            JSONObject.of("key","proof","label","证明截图","type","photo","required",true))).toJSONString();
        db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"V2隔离服务回归表单",schema);
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        boolean cleaned=false;
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            if(number("select count(*) from information_schema.tables where table_schema=database() and table_name in ('qc_it_workflow_task','qc_it_task_freeze')")!=2)throw new IllegalStateException("Apply V2 migration to retained test DB first");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");other=number("select user_id from sys_user where login_name='verify_a_other'");
            submissions=context.getBean(IQcSubmissionService.class);workflow=context.getBean(QcWorkflowService.class);workflowMapper=context.getBean(QcWorkflowMapper.class);prepareClock();user(filler);
            String scoreBefore=oldScoreState();
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try {
                createForm();at("2026-12-05T04:00:00Z");
                long main=newTask("workflow-main");var definition=config(main,true,15);workflow.register(definition);
                check("WS01 explicit V2 window stores 15-day Beijing cutoff",()->{
                    var c=workflow.window(main);return c!=null&&c.getWorkflowVersion()==2&&Boolean.TRUE.equals(c.getLateEnabled())&&c.getGraceDays()==15&&c.getFinalEndAt().toInstant().equals(Instant.parse("2026-12-25T16:00:00Z"));
                });
                check("WS02 duplicate registration cannot silently reconfigure task",()->denied(()->{workflow.register(config(main,false,0));return true;})&&Boolean.TRUE.equals(workflow.window(main).getLateEnabled()));
                at("2026-11-30T15:59:59.999Z");
                check("WS03 before-opening UI and service both reject without material",()->!Boolean.TRUE.equals(submissions.getFillData(main).get("canSubmit"))&&denied(()->{submitValues(main,values(1,true,5));return true;})&&number("select count(*) from qc_it_submission where task_id=?",main)==0);
                at("2026-12-05T04:00:00Z");long att=screenshot(main);String request=key();String firstJson=values(att,true,5).toJSONString();long beforeRevision=revision(main);
                var firstResult=submissions.submit(main,firstJson,request,beforeRevision);long first=((Number)firstResult.get("subId")).longValue();
                check("WS04 V2 submit is retained without immediate score or review status",()->"已提交".equals(text("select status from qc_it_submission where sub_id=?",first))&&"已提交".equals(text("select status from qc_it_task where task_id=?",main))&&countFreezes(main)==0&&scoreBefore.equals(oldScoreState()));
                check("WS04T ordinary submission persists the injected business time instead of database now",()->
                    db.queryForObject("select submitted_time from qc_it_submission where sub_id=?",java.sql.Timestamp.class,first)
                        .toInstant().equals(Instant.parse("2026-12-05T04:00:00Z")));
                check("WS05 identical retry keeps one material version",()->Boolean.TRUE.equals(submissions.submit(main,firstJson,request,beforeRevision).get("replayed"))&&number("select count(*) from qc_it_submission where task_id=?",main)==1);
                check("WS06 request key cannot be reused with changed content",()->denied(()->{submissions.submit(main,values(att,false,3).toJSONString(),request,beforeRevision);return true;}));
                long second=submitValues(main,values(att,false,4));
                check("WS07 direct resubmission creates new immutable version in open window",()->second!=first&&number("select version_no from qc_it_submission where sub_id=?",second)==2&&firstJson.equals(text("select values_json from qc_it_submission where sub_id=?",first)));
                check("WS08 stale revision cannot withdraw current version",()->denied(()->{submissions.withdraw(main,second,beforeRevision);return true;}));
                at("2026-12-05T05:17:19.987Z");
                submissions.withdraw(main,second,revision(main));
                check("WS09 withdrawal records actor and allows a new submission",()->"已撤回".equals(text("select status from qc_it_submission where sub_id=?",second))&&number("select withdrawn_by from qc_it_submission where sub_id=?",second)==filler&&Boolean.TRUE.equals(submissions.getFillData(main).get("canSubmit")));
                check("WS09T ordinary withdrawal uses the same business clock and truncates the persisted second",()->
                    db.queryForObject("select withdrawn_time from qc_it_submission where sub_id=?",java.sql.Timestamp.class,second)
                        .toInstant().equals(Instant.parse("2026-12-05T05:17:19Z")));
                check("WS09L real task list exposes resubmission after withdrawal without withdraw button",()->{
                    var listed=context.getBean(IQcTaskService.class).selectTaskList(new QcTask()).stream().filter(t->Objects.equals(t.getTaskId(),main)).findFirst();
                    return listed.isPresent()&&listed.get().isCanSubmit()&&!listed.get().isCanWithdraw();
                });
                long third=submitValues(main,values(att,false,3));
                check("WS10 new version retains screenshot references without moving old association",()->number("select version_no from qc_it_submission where sub_id=?",third)==3&&number("select count(*) from qc_it_submission_attachment where att_id=?",att)==3&&number("select biz_id from qc_it_attachment where att_id=?",att)==first);
                check("WS11 before final deadline cannot freeze or create initial result",()->denied(()->{workflow.freeze(main);return true;})&&countFreezes(main)==0);
                at("2026-12-10T15:59:59.999Z");check("WS12 last normal-deadline millisecond still allows changes",()->Boolean.TRUE.equals(submissions.getFillData(main).get("canSubmit"))&&Boolean.TRUE.equals(submissions.getFillData(main).get("canWithdraw")));
                at("2026-12-10T16:00:00Z");long grace=submitValues(main,values(att,false,3));
                check("WS13 normal deadline enters grace without grading or late fine",()->"已提交".equals(text("select status from qc_it_submission where sub_id=?",grace))&&countFreezes(main)==0&&scoreBefore.equals(oldScoreState()));
                user(other);check("WS14 another filler cannot use new-window submission or material",()->denied(()->{submissions.getFillData(main);return true;})&&denied(()->{context.getBean(QcAttachmentService.class).resolveForDownload(att);return true;}));user(filler);
                at("2026-12-25T15:59:59.999Z");check("WS15 final deadline includes its last millisecond",()->Boolean.TRUE.equals(submissions.getFillData(main).get("canSubmit")));
                at("2026-12-25T16:00:00Z");
                check("WS16 exact final boundary rejects submission and withdrawal before scanner runs",()->!Boolean.TRUE.equals(submissions.getFillData(main).get("canSubmit"))&&!Boolean.TRUE.equals(submissions.getFillData(main).get("canWithdraw"))&&denied(()->{submitValues(main,values(att,true,5));return true;})&&denied(()->{submissions.withdraw(main,grace,revision(main));return true;}));
                check("WS17 final boundary rejects new file uploads",()->denied(()->{screenshot(main);return true;}));
                var frozen=workflow.freeze(main);
                check("WS18 freeze binds latest effective material and exact values snapshot",()->Objects.equals(frozen.getFrozenSubId(),grace)&&"SUBMITTED".equals(frozen.getFreezeReason())&&JSON.parseObject(frozen.getValuesSnapshotJson()).equals(JSON.parseObject(values(att,false,3).toJSONString()))&&frozen.getFormSnapshotJson()!=null);
                check("WS19 freeze calculates explicit false plus two missing samples as 1.85",()->frozen.getInitialDeduct().compareTo(new BigDecimal("1.85"))==0&&JSON.parseObject(frozen.getRuleSnapshotJson()).getIntValue("version")==2&&JSON.parseObject(frozen.getInitialDetailJson()).getJSONArray("entries").size()==2&&!JSON.parseObject(frozen.getInitialDetailJson()).getBooleanValue("materialContentReviewed"));
                var again=workflow.freeze(main);
                check("WS20 repeated freeze returns same immutable result without duplicate",()->Objects.equals(frozen.getFreezeId(),again.getFreezeId())&&countFreezes(main)==1&&again.getInitialDeduct().compareTo(new BigDecimal("1.85"))==0);
                String activeSchema=text("select form_json from qc_it_form_def where form_id=?",formId);
                replaceFormSchema(JSONObject.of("fields",new JSONArray()).toJSONString());
                check("WS20V frozen edit entry displays frozen schema and values even if current form changes",()->{
                    var view=submissions.getFillData(main);
                    return Boolean.TRUE.equals(view.get("forceReadOnly"))&&!Boolean.TRUE.equals(view.get("canSubmit"))
                        &&JSON.parseObject(String.valueOf(view.get("formJson"))).equals(JSON.parseObject(frozen.getFormSnapshotJson()))
                        &&JSON.parseObject(String.valueOf(view.get("valuesJson"))).equals(JSON.parseObject(frozen.getValuesSnapshotJson()));
                });
                replaceFormSchema(activeSchema);
                check("WS20H older material keeps its own values without displaying another version verdict",()->{
                    var historic=submissions.getFillData(main,first,false);
                    return historic.get("freeze")==null&&JSON.parseObject(String.valueOf(historic.get("valuesJson"))).getBooleanValue("answer");
                });
                at("2026-12-05T04:00:00Z");long withdrawn=newTask("workflow-withdrawn-last");workflow.register(config(withdrawn,true,15));long withdrawnAtt=screenshot(withdrawn);long earlier=submitValues(withdrawn,values(withdrawnAtt,true,5));long last=submitValues(withdrawn,values(withdrawnAtt,false,3));submissions.withdraw(withdrawn,last,revision(withdrawn));
                at("2026-12-25T16:00:00Z");var noMaterial=workflow.freeze(withdrawn);
                check("WS21 withdrawn latest does not resurrect older submitted version",()->noMaterial.getFrozenSubId()==null&&"WITHDRAWN".equals(noMaterial.getFreezeReason())&&noMaterial.getInitialDeduct().compareTo(new BigDecimal("0.75"))==0&&"已提交".equals(text("select status from qc_it_submission where sub_id=?",earlier)));
                check("WS21V withdrawn final material view stays empty instead of showing an older version",()->{
                    var view=submissions.getFillData(withdrawn);
                    return view.get("submission")==null&&JSON.parseObject(String.valueOf(view.get("valuesJson"))).isEmpty()&&view.get("freeze")!=null;
                });
                at("2026-12-05T04:00:00Z");long zero=newTask("workflow-zero-grace");workflow.register(config(zero,true,0));long zeroAtt=screenshot(zero);long zeroSub=submitValues(zero,values(zeroAtt,true,5));
                check("WS22 zero-day grace ignores enabled switch and ends at normal deadline",()->workflow.window(zero).getFinalEndAt().toInstant().equals(Instant.parse("2026-12-10T16:00:00Z")));
                at("2026-12-10T16:00:00Z");var zeroFrozen=workflow.freeze(zero);check("WS23 zero-day window freezes at normal cutoff with zero deduction",()->Objects.equals(zeroFrozen.getFrozenSubId(),zeroSub)&&zeroFrozen.getInitialDeduct().signum()==0&&denied(()->{submitValues(zero,values(zeroAtt,true,5));return true;}));
                at("2026-12-05T04:00:00Z");long disabled=newTask("workflow-disabled-grace");workflow.register(config(disabled,false,15));at("2026-12-10T16:00:00Z");var missing=workflow.freeze(disabled);
                check("WS24 disabled grace missing material has one explicit missing deduction",()->missing.getFrozenSubId()==null&&"MISSING".equals(missing.getFreezeReason())&&missing.getInitialDeduct().compareTo(new BigDecimal("0.75"))==0&&countFreezes(disabled)==1);
                at("2026-12-10T15:59:59.999Z");long timed=newTask("workflow-business-time-boundary");workflow.register(config(timed,false,0));
                long timedSub=submitValues(timed,values(screenshot(timed),true,5));
                at("2026-12-10T16:00:00Z");var timedFreeze=workflow.freeze(timed);
                check("WS24T last valid millisecond is stored before cutoff and remains the frozen material",()->
                    db.queryForObject("select submitted_time from qc_it_submission where sub_id=?",java.sql.Timestamp.class,timedSub)
                        .toInstant().equals(Instant.parse("2026-12-10T15:59:59Z"))
                    &&Objects.equals(timedFreeze.getFrozenSubId(),timedSub)&&timedFreeze.getInitialDeduct().signum()==0);
                at("2026-12-05T04:00:00Z");long invalid=newTask("workflow-invalid-source");var invalidDefinition=config(invalid,true,15);invalidDefinition.setSourceKind("UNSUPPORTED");
                check("WS25 unsupported source cannot register disguised unimplemented channel",()->denied(()->{workflow.register(invalidDefinition);return true;})&&workflow.window(invalid)==null);
                long withMaterial=newTask("workflow-cannot-convert-history");long historicAtt=screenshot(withMaterial);
                var historic=new QcSubmission();historic.setTaskId(withMaterial);historic.setVersionNo(1);historic.setFormVersion(1);historic.setRequestKey(key());historic.setRequestHash("0".repeat(64));
                historic.setFormSnapshotJson(text("select form_json from qc_it_form_def where form_id=?",formId));historic.setRuleSnapshotJson("{}");historic.setValuesJson(values(historicAtt,true,5).toJSONString());historic.setStatus("已提交");historic.setSubmitSource("pc");historic.setSubmittedBy(filler);
                context.getBean(com.ca.report.it.mapper.QcSubmissionMapper.class).insertSubmission(historic);
                check("WS26T legacy material without an explicit acceptance date retains database real-time insertion",()->
                    Math.abs(number("select timestampdiff(second,submitted_time,now()) from qc_it_submission where sub_id=?",historic.getSubId()))<=10);
                var attachmentMapper=context.getBean(com.ca.report.it.mapper.QcAttachmentMapper.class);attachmentMapper.referenceAttachment(historic.getSubId(),historicAtt,"proof");attachmentMapper.linkAttachments("submission",historic.getSubId(),List.of(historicAtt));
                check("WS26 task with existing legacy material cannot silently become V2",()->denied(()->{workflow.register(config(withMaterial,true,15));return true;})&&workflow.window(withMaterial)==null);
                long legacy=task("workflow-legacy-isolation",20,"QDB");taskIds.add(legacy);at("2026-12-25T16:00:00Z");
                check("WS27 legacy tasks remain outside new freeze and ready-task selection",()->workflow.window(legacy)==null&&denied(()->{workflow.freeze(legacy);return true;})&&!workflowMapper.selectReadyTaskIds(java.util.Date.from(Instant.parse("2026-12-25T16:00:00Z")),10000).contains(legacy)&&countFreezes(legacy)==0);
                check("WS28 V2 does not write legacy aggregate scores or old review rows",()->scoreBefore.equals(oldScoreState())&&taskIds.stream().allMatch(t->number("select count(*) from qc_it_review r join qc_it_submission s on s.sub_id=r.sub_id where s.task_id=?",t)==0));
                at("2026-12-05T04:00:00Z");long wrongField=newTask("workflow-invalid-field"),wrongType=newTask("workflow-invalid-field-type");
                var nonexistent=config(wrongField,true,15);var absentRule=JSON.parseObject(RULE);absentRule.getJSONArray("checks").getJSONObject(0).put("field","missing_field");nonexistent.setInitialRuleJson(absentRule.toJSONString());
                var mismatched=config(wrongType,true,15);var typeRule=JSON.parseObject(RULE);typeRule.getJSONArray("checks").getJSONObject(0).put("field","samples");mismatched.setInitialRuleJson(typeRule.toJSONString());
                check("WS29 nonexistent or wrongly typed initial-rule fields reject registration",()->denied(()->{workflow.register(nonexistent);return true;})&&denied(()->{workflow.register(mismatched);return true;})&&workflow.window(wrongField)==null&&workflow.window(wrongType)==null);
                var optionalSchema=JSON.parseObject(text("select form_json from qc_it_form_def where form_id=?",formId));
                optionalSchema.getJSONArray("fields").getJSONObject(1).put("required",false);
                replaceFormSchema(optionalSchema.toJSONString());
                long contractTask=newTask("workflow-declared-value-contract");workflow.register(config(contractTask,true,15));long contractAtt=screenshot(contractTask);
                var absentCount=values(contractAtt,true,5);absentCount.remove("samples");
                check("WS29V optional missing value required by initial policy rejects before saving material",()->denied(()->{submitValues(contractTask,absentCount);return true;})&&number("select count(*) from qc_it_submission where task_id=?",contractTask)==0&&countFreezes(contractTask)==0);
                replaceFormSchema(activeSchema);
                long v2Overdue=newTask("workflow-legacy-scanner-isolation");LocalDate yesterday=LocalDate.now(ZONE).minusDays(1);
                db.update("update qc_it_task set due_date=? where task_id in (?,?)",java.sql.Date.valueOf(yesterday),v2Overdue,legacy);
                var expiredConfig=config(v2Overdue,false,0);expiredConfig.setOpeningDate(null);expiredConfig.setNormalDueDate(date(yesterday));workflow.register(expiredConfig);
                check("WS30 old overdue scan excludes V2 but still returns an own legacy overdue task",()->{
                    var overdue=context.getBean(com.ca.report.it.mapper.QcTaskMapper.class).selectOverdueTasks();
                    return overdue.stream().noneMatch(t->Objects.equals(t.getTaskId(),v2Overdue))&&overdue.stream().anyMatch(t->Objects.equals(t.getTaskId(),legacy));
                });
                admin=number("select user_id from sys_user where login_name='qc_local_admin'");user(admin);var legacyReview=context.getBean(IQcReviewService.class);
                check("WS31 disabled legacy review service blocks all unassigned review queues",()->denied(()->{legacyReview.selectReviewList(Map.of("q","all"));return true;}));
                check("WS32 disabled legacy material confirm and correction paths cannot bypass assignments",()->denied(()->{legacyReview.getReviewMaterial(grace);return true;})&&denied(()->{legacyReview.confirm(grace,"通过",null,null,null);return true;})&&denied(()->{legacyReview.correct(grace,"通过",null,null,null,false,null,null,"旧入口不应绕过分派",revision(main),key());return true;}));
                user(filler);
                check("WS33 legacy yearly aggregators exclude new-flow material versions",()->{
                    var mapper=context.getBean(com.ca.report.it.mapper.QcSubmissionMapper.class);long item=number("select item_id from qc_it_task where task_id=?",main);
                    long count=mapper.countYearBatches(org,item,prefix+"%").stream().mapToLong(row->((Number)row.get("cnt")).longValue()).sum();
                    var oldValues=mapper.selectYearSubValues(org,item,prefix+"%");
                    return count==1&&oldValues.size()==1&&JSON.parseObject(oldValues.get(0)).equals(JSON.parseObject(historic.getValuesJson()))&&scoreBefore.equals(oldScoreState());
                });
            }catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();}});
            check("WS34 all own fixtures roll back and existing scores remain unchanged",()->{
                for(long t:taskIds)if(number("select count(*) from qc_it_task where task_id=?",t)!=0||number("select count(*) from qc_it_submission where task_id=?",t)!=0||number("select count(*) from qc_it_workflow_task where task_id=?",t)!=0||countFreezes(t)!=0)return false;
                for(long a:attachmentIds)if(number("select count(*) from qc_it_attachment where att_id=?",a)!=0||number("select count(*) from qc_it_submission_attachment where att_id=?",a)!=0)return false;
                return number("select count(*) from qc_it_form_def where form_id=?",formId)==0&&scoreBefore.equals(oldScoreState());
            });
        }finally {
            try {if(clockField!=null&&clockTarget!=null&&previousClock!=null)clockField.set(clockTarget,previousClock);for(Path path:createdFiles)Files.deleteIfExists(path);cleaned=createdFiles.stream().noneMatch(Files::exists);}
            finally {Files.writeString(root.resolve(".local/workflow-submission-results-20261204.json"),JSON.toJSONString(Map.of("checks",results,"own_physical_uploads_removed",cleaned,"scope","real service/MySQL plus test Clock; rollback own fixtures; no browser, no sampling/assignment or annual score aggregation claim"),JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();}
        }
        if(!cleaned)throw new AssertionError("Own upload cleanup failed");
        System.out.println("SUMMARY "+results.size()+" V2 submit/freeze checks passed; own fixtures rolled back and uploads removed");
    }
}
