import java.nio.file.*;
import java.io.*;
import java.math.BigDecimal;
import java.time.*;
import java.lang.reflect.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.aop.framework.Advised;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.config.RuoYiConfig;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;
import com.ca.report.it.util.*;

/** Approved RB report/calendar service checks. Only own SQL fixtures and uploaded files; no plan activation. */
public class RbServiceProbe extends SubmissionVersionProbe {
    static QcRbService rb;static QcWorkflowService workflow;static QcRuleCatalogService catalog;
    static final List<Path> createdFiles=new ArrayList<>();static final List<ClockBinding> clocks=new ArrayList<>();
    record ClockBinding(Object target,Field field,Clock previous){}
    static long leader,reviewer;static boolean rolledBack;
    static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
    static void bindClock(Object bean)throws Exception {while(bean instanceof Advised proxy)bean=proxy.getTargetSource().getTarget();var field=bean.getClass().getDeclaredField("clock");field.setAccessible(true);clocks.add(new ClockBinding(bean,field,(Clock)field.get(bean)));}
    static void at(String day)throws Exception {var instant=LocalDate.parse(day).atTime(12,0).atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant();for(var binding:clocks)binding.field().set(binding.target(),Clock.fixed(instant,ZoneOffset.UTC));}
    static java.util.Date date(LocalDate day){return java.util.Date.from(day.atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant());}
    static long create(int q)throws Exception {
        var cal=QcRbCalendar.quarter(2026,q);LocalDate due=q==4?LocalDate.of(2026,11,10):cal.through().plusDays(1).withDayOfMonth(10);
        String period="2026-rb-"+UUID.randomUUID().toString().substring(0,8)+"-Q"+q;
        db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,?,?,'逐件报送',?,'待填报',? from qc_it_item where code='RB'",org,QcRbService.FORM_ID,period,java.sql.Date.valueOf(due),filler);
        long id=number("select task_id from qc_it_task where period_key=?",period);clear();
        var w=new QcWorkflowTask();w.setTaskId(id);w.setAssessmentYear(2026);w.setOpeningDate(date(cal.from()));w.setNormalDueDate(date(due));w.setLateEnabled(q!=4);w.setGraceDays(q==4?0:15);w.setSourceKind("FORM");w.setInitialRuleJson(QcRbService.rule(2026,q));w.setFullScoreSnapshot(new BigDecimal("4"));workflow.register(w);rb.register(id,2026,q);return id;
    }
    static long evidence(long task,String field)throws Exception {
        byte[] body="RB approved report fixture; not a real business report".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        MultipartFile file=new MultipartFile(){public String getName(){return "file";}public String getOriginalFilename(){return "rb-report.txt";}public String getContentType(){return "text/plain";}public boolean isEmpty(){return false;}public long getSize(){return body.length;}public byte[] getBytes(){return body;}public InputStream getInputStream(){return new ByteArrayInputStream(body);}public void transferTo(File target)throws IOException{Files.write(target.toPath(),body);}};
        var attachment=context.getBean(QcAttachmentService.class).upload(file,field,task);Path base=Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        if(!attachment.getFilePath().startsWith("/profile/"))throw new IllegalStateException("Own upload path is invalid");var path=base.resolve(attachment.getFilePath().substring(9)).normalize();if(!path.startsWith(base))throw new IllegalStateException("Own upload escaped profile");createdFiles.add(path);return attachment.getAttId();
    }
    static JSONObject values(String type,String end,long...files){var ids=new JSONArray();for(long id:files)ids.add(id);var reports=new JSONArray();if(type!=null)reports.add(JSONArray.of(type,end,ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","))));return JSONObject.of("reports",reports,"report_files",ids,"major_expected",0,"major_closed",0,"major",new JSONArray(),"material_note","");}
    static long submit(long task,JSONObject v){return ((Number)submissions.submit(task,v.toJSONString(),key(),revision(task)).get("subId")).longValue();}
    static BigDecimal component(JSONObject detail,String id){return detail.getJSONArray("componentTotals").stream().map(raw->(JSONObject)raw).filter(row->id.equals(row.getString("componentId"))).findFirst().orElseThrow().getBigDecimal("deductAmount");}
    static void exercise()throws Exception {
        user(admin);catalog.installForms();user(filler);at("2026-01-15");long q1=create(1),q2=create(2),q4=create(4);
        check("RB01 registration persists system report periods without a leader denominator",()->number("select expected_reports from qc_it_rb_calendar where task_id=?",q1)==16&&number("select expected_reports from qc_it_rb_calendar where task_id=?",q4)==7&&number("select count(*) from qc_it_rb_baseline where task_id=?",q1)==0);
        rb.register(q1,2026,1);check("RB02 identical calendar registration is idempotent",()->number("select count(*) from qc_it_rb_calendar where task_id=?",q1)==1);
        check("RB03 registration cannot silently relabel a task as a different quarter",()->denied(()->{rb.register(q2,2026,1);return true;}));
        for(long actor:List.of(leader,filler,admin,reviewer)){user(actor);check("RB04 abandoned leader denominator write remains rejected for role "+actor,()->denied(()->{rb.saveExpected(q1,1,0L,"retired");return true;}));}
        user(filler);long first=evidence(q1,"report_files"),second=evidence(q1,"report_files"),another=evidence(q1,"report_files"),major=evidence(q1,"major");
        var input=values("WEEKLY","2026-01-04",first,second);input.put("expected_reports",1);input.put("present_reports",999);input.put("major_unclosed",999);input.put("major_expected",2);input.put("major_closed",1);
        var normalized=rb.normalize(q1,input);
        check("RB05 two proof attachments for one report period count as exactly one of sixteen expected reports",()->normalized.getIntValue("expected_reports")==16&&normalized.getIntValue("present_reports")==1&&normalized.getIntValue("major_unclosed")==1&&input.getIntValue("present_reports")==999);
        check("RB06 unresolved future report periods cannot be claimed as completed",()->denied(()->{rb.normalize(q1,values("MONTHLY","2026-01-31",another));return true;}));
        check("RB07 malformed types and report periods outside this quarter are rejected",()->denied(()->{rb.normalize(q1,values("WEEKLY","2026-01-05",another));return true;})&&denied(()->{rb.normalize(q1,values("MONTHLY","2026-04-30",another));return true;}));
        var duplicate=values("WEEKLY","2026-01-04",first);duplicate.getJSONArray("reports").add(JSONArray.of("WEEKLY","2026-01-04",String.valueOf(second)));duplicate.getJSONArray("report_files").add(second);
        check("RB08 duplicate weekly identity cannot inflate the reported numerator",()->denied(()->{rb.normalize(q1,duplicate);return true;}));
        var repeated=values("WEEKLY","2026-01-04",first);repeated.getJSONArray("reports").add(JSONArray.of("WEEKLY","2026-01-11",String.valueOf(first)));
        check("RB09 one attachment cannot satisfy two different report periods",()->denied(()->{rb.normalize(q1,repeated);return true;}));
        var unlinked=values("WEEKLY","2026-01-04",first);unlinked.getJSONArray("report_files").add(second);
        check("RB10 unassigned extra proof and rows without proof are rejected",()->denied(()->{rb.normalize(q1,unlinked);return true;})&&denied(()->{rb.normalize(q1,values("WEEKLY","2026-01-04"));return true;}));
        check("RB11 evidence from another form field cannot masquerade as a report",()->denied(()->{rb.normalize(q1,values("WEEKLY","2026-01-04",major));return true;}));
        long otherTask=create(1),foreign=evidence(otherTask,"report_files");check("RB12 a valid attachment uploaded for another task is denied",()->denied(()->{rb.normalize(q1,values("WEEKLY","2026-01-04",foreign));return true;}));
        db.update("update qc_it_attachment set uploaded_by=? where att_id=?",other,another);clear();
        check("RB13 another person's unsubmitted evidence cannot be adopted",()->denied(()->{rb.normalize(q1,values("WEEKLY","2026-01-11",another));return true;}));db.update("update qc_it_attachment set uploaded_by=? where att_id=?",filler,another);clear();
        var impossible=values(null,null);impossible.put("major_expected",1);impossible.put("major_closed",2);check("RB14 actual closure count cannot exceed known actual issues",()->denied(()->{rb.normalize(q1,impossible);return true;}));
        long sub=submit(q1,input);var saved=JSON.parseObject(text("select values_json from qc_it_submission where sub_id=?",sub));
        check("RB15 real ordinary FORM submission stores trusted calendar counts but no premature score",()->saved.getIntValue("expected_reports")==16&&saved.getIntValue("present_reports")==1&&saved.getIntValue("major_unclosed")==1&&number("select count(*) from qc_it_task_freeze where task_id=?",q1)==0&&number("select count(*) from qc_it_submission_attachment where sub_id=?",sub)==2);
        submissions.withdraw(q1,sub,revision(q1));
        check("RB16 a previously submitted attachment cannot move to a different report period in a new version",()->denied(()->{rb.normalize(q1,values("WEEKLY","2026-01-11",first));return true;}));
        long resub=submit(q1,input);check("RB17 unchanged report identity supports withdrawal and resubmission with distinct history",()->number("select count(*) from qc_it_submission where task_id=?",q1)==2&&resub!=sub&&number("select count(*) from qc_it_submission_attachment where sub_id=?",resub)==2);
        check("RB18 scoped fill page exposes calendar and report filenames without an editable denominator",()->((Map<?,?>)rb.taskPage(q1,null,false).get("rbCalendar")).get("expectedReports").equals(16)&&Boolean.TRUE.equals(rb.taskPage(q1,null,false).get("canSubmit"))&&Boolean.FALSE.equals(rb.taskPage(q1,sub,true).get("canSubmit")));
        user(reviewer);check("RB19 dedicated reviewers cannot use filler report editing pages",()->denied(()->{rb.taskPage(q1,null,false);return true;}));user(admin);check("RB20 operator's report page is read-only",()->Boolean.FALSE.equals(rb.taskPage(q1,null,false).get("canSubmit")));user(filler);
        db.update("update qc_it_rb_calendar set expected_reports=1 where task_id=?",q1);clear();check("RB21 calendar corruption blocks scoring and is never silently repaired",()->denied(()->{rb.normalize(q1,input);return true;}));db.update("update qc_it_rb_calendar set expected_reports=16 where task_id=?",q1);clear();
        String originalPeriod=text("select period_key from qc_it_task where task_id=?",q1);db.update("update qc_it_task set period_key=? where task_id=?",originalPeriod.replace("-Q1","-Q2"),q1);clear();
        check("RB21P a mismatched task quarter cannot reuse another quarter's equal report denominator",()->denied(()->{rb.normalize(q1,input);return true;}));db.update("update qc_it_task set period_key=? where task_id=?",originalPeriod,q1);clear();
        db.update("update qc_it_workflow_task set grace_days=0 where task_id=?",q1);clear();check("RB21W changed window grace cannot silently alter the immutable report calendar",()->denied(()->{rb.normalize(q1,input);return true;}));db.update("update qc_it_workflow_task set grace_days=15 where task_id=?",q1);clear();
        at("2026-04-26");workflow.freeze(q1);var frozen=workflow.frozen(q1);var detail=JSON.parseObject(frozen.getInitialDetailJson());
        System.out.println("RB-FREEZE total="+frozen.getInitialDeduct()+" reporting="+component(detail,"timely_reporting")+" closure="+component(detail,"major_issue_closure"));
        check("RB22 final freeze scores one of sixteen reports using HALF_UP plus one genuine open issue",()->frozen.getInitialDeduct().compareTo(new BigDecimal("2.38"))==0&&component(detail,"timely_reporting").compareTo(new BigDecimal("1.88"))==0&&component(detail,"major_issue_closure").compareTo(new BigDecimal("0.50"))==0);
        var missing=rb.evaluate(q2,workflow.window(q2),null,false);check("RB23 fully missing quarter deducts only reporting2 without invented closure problems",()->missing.deductAmount().compareTo(new BigDecimal("2"))==0&&component(JSON.parseObject(missing.detailJson()),"major_issue_closure").signum()==0);
        check("RB24 an unsubmitted new quarter still has a correct snapshotted calendar denominator",()->JSON.parseObject(missing.detailJson()).getJSONArray("facts").stream().map(v->(JSONObject)v).anyMatch(f->f.get("denominator")!=null&&f.getIntValue("denominator")==16));
        var policy=QcScoreComponents.scorePolicy(QcRbService.rule(2026,1),new BigDecimal("4"));var annual=QcScoreComponents.aggregate(policy,List.of(new QcScoreComponents.Contribution("Q1",detail.toJSONString()),new QcScoreComponents.Contribution("Q2",missing.detailJson())));
        check("RB25 annual reporting independently sums quarter deductions and caps only reporting at2",()->annual.deductAmount().compareTo(new BigDecimal("2.50"))==0&&component(JSON.parseObject(annual.detailJson()),"timely_reporting").compareTo(new BigDecimal("2"))==0);
        check("RB26 final cutoff prevents withdrawal and resubmission",()->denied(()->{submissions.withdraw(q1,resub,revision(q1));return true;})&&denied(()->{submit(q1,input);return true;}));
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(v->v.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");if(number("select count(*) from qc_it_rb_calendar")!=0)throw new IllegalStateException("Actual RB calendars exist; do not adopt them as fixtures");
            org=number("select org_id from qc_it_org where org_code='CA011'");leader=number("select leader_id from qc_it_org where org_id=?",org);filler=number("select user_id from sys_user where login_name='verify_a_filler'");other=number("select user_id from sys_user where login_name='verify_a_other'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");reviewer=number("select user_id from sys_user where login_name='qc_local_reviewer'");
            rb=context.getBean(QcRbService.class);workflow=context.getBean(QcWorkflowService.class);catalog=context.getBean(QcRuleCatalogService.class);submissions=context.getBean(IQcSubmissionService.class);bindClock(rb);bindClock(workflow);
            String before=JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")),beforeSubs=JSON.toJSONString(db.queryForList("select * from qc_it_submission order by sub_id")),beforeScores=JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));
            var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);tx.executeWithoutResult(status->{try{exercise();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
            check("RB27 all report/calendar/submission fixtures roll back preserving actual tasks material and scores",()->number("select count(*) from qc_it_rb_calendar")==0&&before.equals(JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")))&&beforeSubs.equals(JSON.toJSONString(db.queryForList("select * from qc_it_submission order by sub_id")))&&beforeScores.equals(JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"))));
        } finally {
            for(var binding:clocks)binding.field().set(binding.target(),binding.previous());for(Path path:createdFiles)Files.deleteIfExists(path);
            Files.writeString(root.resolve(".local/rb-calendar-service-results-20261207.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"approvedCalendarScoring",true,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();
        }
        System.out.println("SUMMARY "+results.size()+" approved RB calendar/report service checks passed; own fixtures rolled back");
    }
}
