import java.lang.reflect.*;
import java.math.BigDecimal;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.shiro.util.ThreadContext;
import org.springframework.aop.framework.Advised;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;
import com.ruoyi.RuoYiApplication;

/** Actual read projection against real workflow/freeze/review SQL. Exact 2026 batch counts for tested
 * items copy the real catalog form contract, but use controlled raw submission facts. This checks
 * score projection, not end-user form validation or browser acceptance. */
public class ProgressScoreProbe extends SubmissionVersionProbe {
    static Object progress;static QcWorkflowService workflow;static QcSamplingService sampling;static QcRuleCatalogService catalog;static QcAnnualMaterialService annual;
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");static final List<ClockBinding> clocks=new ArrayList<>();static final List<Long> ownTasks=new ArrayList<>();static final List<String> ownForms=new ArrayList<>();static boolean rolledBack;
    record ClockBinding(Object target,Field field,Clock previous){}
    static void bind(Object bean)throws Exception{while(bean instanceof Advised proxy)bean=proxy.getTargetSource().getTarget();var field=bean.getClass().getDeclaredField("clock");field.setAccessible(true);clocks.add(new ClockBinding(bean,field,(Clock)field.get(bean)));}
    static void at(String time)throws Exception{for(var binding:clocks)binding.field().set(binding.target(),Clock.fixed(Instant.parse(time),ZoneOffset.UTC));}
    static java.util.Date date(String day){return java.util.Date.from(LocalDate.parse(day).atStartOfDay(ZONE).toInstant());}
    @SuppressWarnings("unchecked") static Map<String,Object> summary(Long orgId)throws Exception{try{return (Map<String,Object>)progress.getClass().getMethod("summary",int.class,Long.class).invoke(progress,2026,orgId);}catch(InvocationTargetException e){if(e.getCause() instanceof RuntimeException r)throw r;throw e;}}
    @SuppressWarnings("unchecked") static List<Map<String,Object>> rows(Map<String,Object> map,String key){return (List<Map<String,Object>>)map.get(key);}
    static Map<String,Object> orgResult(Map<String,Object> map,long id){return rows(map,"orgs").stream().filter(row->((Number)row.get("orgId")).longValue()==id).findFirst().orElseThrow();}
    static Map<String,Object> item(Map<String,Object> data,String code){return rows(orgResult(data,org),"items").stream().filter(row->code.equals(row.get("itemCode"))).findFirst().orElseThrow();}
    static BigDecimal amount(Object value){return new BigDecimal(String.valueOf(value));}
    /** Direct JDBC fixture mutations bypass MyBatis' normal mapper-write cache invalidation. */
    static void clearMapperFixtureCache(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
    static String fixtureRule(String code,String variant,BigDecimal loss){var rule=JSON.parseObject(catalog.rule(code,variant));String component=rule.getJSONObject("scorePolicy").getJSONArray("components").getJSONObject(0).getString("id");return JSONObject.of("version",3,"scorePolicy",rule.getJSONObject("scorePolicy"),"missing_submission",JSONObject.of("facts",JSONArray.of(JSONObject.of("componentId",component,"ruleId","fixture_missing","factCode","fixture_missing","points",loss,"reason","=SUM(1,2)"))),"checks",new JSONArray()).toJSONString();}
    static final class ExportResponse {
        final ByteArrayOutputStream bytes=new ByteArrayOutputStream();final Map<String,String> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);String contentType;
        final ServletOutputStream output=new ServletOutputStream(){public boolean isReady(){return true;}public void setWriteListener(WriteListener listener){}public void write(int value){bytes.write(value);}public void write(byte[] values,int offset,int length){bytes.write(values,offset,length);}};
        final HttpServletResponse response=(HttpServletResponse)Proxy.newProxyInstance(ProgressScoreProbe.class.getClassLoader(),new Class[]{HttpServletResponse.class},(proxy,method,args)->{
            switch(method.getName()) {case "getOutputStream":return output;case "setContentType":contentType=(String)args[0];return null;case "setHeader":case "addHeader":headers.put((String)args[0],String.valueOf(args[1]));return null;case "getHeader":return headers.get((String)args[0]);case "getCharacterEncoding":return "UTF-8";}
            if(method.getReturnType().isPrimitive()){if(method.getReturnType()==boolean.class)return false;if(method.getReturnType()==long.class)return 0L;return 0;}return null;
        });
    }
    static void export(Long orgId,ExportResponse response)throws Exception {
        Object service=context.getBean(Class.forName("com.ca.report.it.service.QcProgressExportService"));
        try{service.getClass().getMethod("export",int.class,Long.class,HttpServletResponse.class).invoke(service,2026,orgId,response.response);}catch(InvocationTargetException e){if(e.getCause() instanceof RuntimeException r)throw r;throw e;}
    }
    static void exportBeforeFreeze()throws Exception {
        var response=new ExportResponse();export(org,response);
        try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(response.bytes.toByteArray()))) {
            check("PS-E01 actual export is an XLSX workbook with the three approved sheets and download headers",()->
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet".equals(response.contentType)
                &&response.headers.getOrDefault("Content-Disposition","").contains(".xlsx")&&workbook.getNumberOfSheets()==3
                &&workbook.getSheetName(0).equals("得分汇总")&&workbook.getSheetName(1).equals("扣分明细")&&workbook.getSheetName(2).equals("待处理事项"));
            check("PS-E02 unclosed pending work is exported as progress without creating deduction rows",()->{
                if(workbook.getSheet("扣分明细").getPhysicalNumberOfRows()!=1 || workbook.getSheet("待处理事项").getPhysicalNumberOfRows()<2)return false;
                for(var row:workbook.getSheet("待处理事项"))if(row.getRowNum()>0 && row.getCell(5).getStringCellValue().equals("已提交待冻结"))return true;return false;});
            check("PS-E03 filler workbook contains only the institution already authorized by the score projection",()->{
                if(workbook.getSheet("得分汇总").getPhysicalNumberOfRows()!=2)return false;
                for(var sheet:workbook)for(var row:sheet)if(row.getRowNum()>0&&!row.getCell(0).getStringCellValue().equals("CA011"))return false;return true;});
        }
        var forbidden=new ExportResponse();long otherOrg=number("select org_id from qc_it_org where org_code='CA012'");
        check("PS-E04 filler cross-institution export is denied before any workbook body is written",()->denied(()->{export(otherOrg,forbidden);return true;})&&forbidden.bytes.size()==0);
        user(number("select user_id from sys_user where login_name='qc_local_reviewer'"));var reviewerResponse=new ExportResponse();
        check("PS-E05 dedicated reviewer cannot export institution score data",()->denied(()->{export(org,reviewerResponse);return true;})&&reviewerResponse.bytes.size()==0);
        user(filler);
    }
    static void exportAfterFreeze(Map<String,Object> projected)throws Exception {
        var response=new ExportResponse();export(org,response);
        try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(response.bytes.toByteArray()))) {
            check("PS-E06 final workbook numeric totals match the visible scoped projection",()->
                BigDecimal.valueOf(workbook.getSheet("得分汇总").getRow(1).getCell(3).getNumericCellValue()).compareTo(amount(orgResult(projected,org).get("tentativeScore")))==0
                &&BigDecimal.valueOf(workbook.getSheet("得分汇总").getRow(1).getCell(6).getNumericCellValue()).compareTo(amount(orgResult(projected,org).get("totalDeduct")))==0);
            check("PS-E07 formula-shaped actual deduction reasons remain STRING cells and no workbook cell executes a formula",()->{
                boolean literal=false;for(var sheet:workbook)for(var row:sheet)for(var cell:row){if(cell.getCellType()==CellType.FORMULA)return false;if(cell.getCellType()==CellType.STRING && cell.getStringCellValue().equals("=SUM(1,2)"))literal=true;}return literal;});
        }
    }
    static long rawTask(String code,String label,String due,String rule,String mode,String phase,Long anchor)throws Exception {
        String formId;
        if("STAGE".equals(phase)) {
            if(anchor==null)throw new IllegalArgumentException("Annual stage fixture requires its actual final anchor");
            formId=context.getBean(com.ca.report.it.mapper.QcTaskMapper.class).selectTaskById(anchor).getFormId();
        }else {
            formId="F_PR_"+UUID.randomUUID().toString().replace("-","").substring(0,10);ownForms.add(formId);
            db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,3,'0')",formId,"得分投影测试",catalog.form(code).getJSONObject("formJson").toJSONString());
        }
        String period="2026-pr-"+UUID.randomUUID().toString().substring(0,14);db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,?,?,?,?,'待填报',? from qc_it_item where code=?",org,formId,period,label,java.sql.Date.valueOf(due),filler,code);
        long task=number("select task_id from qc_it_task where period_key=?",period);ownTasks.add(task);var w=new QcWorkflowTask();w.setTaskId(task);w.setAssessmentYear(2026);w.setOpeningDate(date("2026-01-01"));w.setNormalDueDate(date(due));w.setLateEnabled(false);w.setGraceDays(0);w.setInitialRuleJson(rule);w.setFullScoreSnapshot(catalog.item(code).getBigDecimal("fullScore"));w.setPolicyVersion("V2");w.setSourceKind("FORM");w.setScoringMode(mode);w.setAssessmentPhase(phase);w.setCollectionTaskId(anchor);
        if(mode.equals("ANNUAL_COUNT")&&phase.equals("FINAL")){
            var annualConfig=catalog.item(code).getJSONObject("annual");workflow.registerAnnual(w,annualConfig.getIntValue("requiredCount"),annualConfig.getBigDecimal("missingPerRecord"),annualConfig.getJSONObject("recordRule").toJSONString(),annualConfig.getString("eventDateField"));
        }else workflow.register(w);return task;
    }
    static void rawSubmitted(long task)throws Exception {
        var t=context.getBean(com.ca.report.it.mapper.QcTaskMapper.class).selectTaskById(task);var form=context.getBean(com.ca.report.it.mapper.QcFormDefMapper.class).selectFormById(t.getFormId());
        var sub=new QcSubmission();sub.setTaskId(task);sub.setVersionNo(1);sub.setRequestKey(key());sub.setRequestHash("f".repeat(64));sub.setFormVersion(form.getVersion());sub.setFormSnapshotJson(form.getFormJson());sub.setRuleSnapshotJson("{}");sub.setValuesJson("{}");sub.setStatus("已提交");sub.setSubmitSource("pc");sub.setSubmittedBy(filler);sub.setSubmittedTime(date("2026-02-01"));context.getBean(com.ca.report.it.mapper.QcSubmissionMapper.class).insertSubmission(sub);db.update("update qc_it_task set status='已提交' where task_id=?",task);
    }
    static void exercise()throws Exception {
        user(filler);at("2026-02-10T04:00:00Z");var empty=summary(org);
        check("PS01 all 37 items remain visible before configuration without invented deductions or confirmed score",()->rows(orgResult(empty,org),"items").size()==37&&amount(orgResult(empty,org).get("tentativeScore")).compareTo(new BigDecimal("100"))==0&&amount(orgResult(empty,org).get("confirmedScore")).signum()==0&&((Number)orgResult(empty,org).get("unconfiguredItems")).intValue()==37);
        var mm=new ArrayList<Long>();String mmRule=fixtureRule("MM","ORDINARY",new BigDecimal("0.30"));for(int i=0;i<9;i++)mm.add(rawTask("MM","普通独立批次"+i,i==0?"2026-02-20":"2026-10-20",mmRule,"BATCH","BATCH",null));
        rawSubmitted(mm.get(1));var future=summary(org);
        check("PS02 future required batches do not cause early missing penalties or annual confirmation",()->amount(item(future,"MM").get("effectiveDeduct")).signum()==0&&!Boolean.TRUE.equals(item(future,"MM").get("confirmed"))&&((Number)item(future,"MM").get("expectedBatches")).intValue()==9);
        check("PS03 submitted but unclosed batch is progress only and has no deduction pretending to be unfinished score loss",()->rows(item(future,"MM"),"batches").stream().anyMatch(b->"已提交待冻结".equals(b.get("status"))&&b.get("effectiveDeduct")==null));
        exportBeforeFreeze();
        at("2026-02-21T04:00:00Z");workflow.freeze(mm.get(0));sampling.sampleCohort("V2",workflow.window(mm.get(0)).getFinalEndAt());var first=summary(org);
        check("PS04 one closed missing MM batch changes annual temporary deduction by only its own0.30",()->amount(item(first,"MM").get("effectiveDeduct")).compareTo(new BigDecimal("0.30"))==0&&amount(item(first,"MM").get("currentScore")).compareTo(catalog.item("MM").getBigDecimal("fullScore").subtract(new BigDecimal("0.30")))==0&&((Number)item(first,"MM").get("completedBatches")).intValue()==1&&!Boolean.TRUE.equals(item(first,"MM").get("confirmed")));
        check("PS05 deduction facts and incomplete progress remain separate lists",()->!rows(item(first,"MM"),"deductionFacts").isEmpty()&&rows(item(first,"MM"),"batches").size()==9);
        long otherFiller=number("select user_id from sys_user where login_name='verify_a_other'");db.update("update qc_it_task set assignee_id=? where task_id=?",otherFiller,mm.get(0));clearMapperFixtureCache();var scoped=summary(org);
        check("PS06 filler can read own institution score reasons but not another assignee material link",()->
            number("select assignee_id from qc_it_task where task_id=?",mm.get(0))==otherFiller
            &&denied(()->{context.getBean(QcScopeService.class).checkTaskAccess(context.getBean(com.ca.report.it.mapper.QcTaskMapper.class).selectTaskById(mm.get(0)));return true;})
            &&rows(item(scoped,"MM"),"batches").stream().filter(row->((Number)row.get("taskId")).longValue()==mm.get(0)).allMatch(row->Boolean.FALSE.equals(row.get("canViewMaterial"))));
        long anotherOrg=number("select org_id from qc_it_org where org_code='CA012'");check("PS07 direct cross-institution score selection is rejected",()->denied(()->{summary(anotherOrg);return true;}));
        check("PS08 unfiltered filler view still contains one authorized institution only",()->rows(summary(null),"orgs").size()==1&&((Number)rows(summary(null),"orgs").get(0).get("orgId")).longValue()==org);
        user(number("select user_id from sys_user where login_name='qc_local_reviewer'"));check("PS09 dedicated reviewers cannot use fill-side institution score projection",()->denied(()->{summary(org);return true;}));
        user(admin);check("PS10 operators can inspect the whole enabled institution set",()->rows(summary(null),"orgs").size()==number("select count(*) from qc_it_org where status='0'"));
        at("2026-03-01T04:00:00Z");long ppl=rawTask("PPL","单年度事项","2026-02-25",catalog.rule("PPL","DEFAULT"),"BATCH","BATCH",null);workflow.freeze(ppl);sampling.sampleCohort("V2",workflow.window(ppl).getFinalEndAt());var confirmed=summary(org);
        check("PS11 only fully adjudicated full-year item contributes to confirmed earned/full range",()->Boolean.TRUE.equals(item(confirmed,"PPL").get("confirmed"))&&amount(orgResult(confirmed,org).get("confirmedFullScore")).compareTo(new BigDecimal("3"))==0&&amount(orgResult(confirmed,org).get("confirmedScore")).signum()==0);
        String pxFinal=catalog.rule("PX","FINAL"),pxStage=catalog.rule("PX","PHASE");long annualTask=rawTask("PX","年度收口","2026-11-04",pxFinal,"ANNUAL_COUNT","FINAL",null);long stage=rawTask("PX","阶段检查","2026-05-31",pxStage,"ANNUAL_COUNT","STAGE",annualTask);
        at("2026-06-01T04:00:00Z");workflow.freeze(stage);sampling.sampleCohort("V2",workflow.window(stage).getFinalEndAt());var staged=summary(org);
        check("PS12 absent annual stage material does not charge future record shortfall or add another annual scoring batch",()->amount(item(staged,"PX").get("effectiveDeduct")).signum()==0&&((Number)item(staged,"PX").get("expectedBatches")).intValue()==1&&((Number)item(staged,"PX").get("completedBatches")).intValue()==0&&rows(item(staged,"PX"),"batches").stream().anyMatch(row->"阶段检查".equals(row.get("phase"))&&Boolean.FALSE.equals(row.get("countsTowardYear"))));
        at("2026-11-05T04:00:00Z");for(long task:mm)workflow.freeze(task);workflow.freeze(annualTask);sampling.sampleCohort("V2",workflow.window(mm.get(1)).getFinalEndAt());sampling.sampleCohort("V2",workflow.window(annualTask).getFinalEndAt());var finalData=summary(org);
        check("PS13 annual missing record penalty is charged exactly once at FINAL and stage remains excluded",()->amount(item(finalData,"PX").get("effectiveDeduct")).compareTo(new BigDecimal("3"))==0&&rows(item(finalData,"PX"),"batches").size()==2);
        check("PS13b actual annual quantity shortfall is labeled missing quantity rather than manual quality judgment",()->rows(item(finalData,"PX"),"deductionFacts").stream().anyMatch(f->"缺件或缺量".equals(f.get("category"))));
        check("PS14 eight missing MM batches total2.40 but one annual component cap keeps deduction at2.00",()->amount(item(finalData,"MM").get("effectiveDeduct")).compareTo(new BigDecimal("2"))==0);
        check("PS15 pending sampled submitted batch prevents confirmed annual range despite current initial result",()->((Number)item(finalData,"MM").get("pendingReviews")).intValue()==1&&!Boolean.TRUE.equals(item(finalData,"MM").get("confirmed")));
        check("PS16 summary is read-only and does not seal an incomplete 37-item annual manifest",()->number("select count(*) from qc_it_workflow_year where assessment_year=2026 and score_frozen_at is not null")==0&&number("select count(*) from qc_it_year_result where assessment_year=2026")==0);
        exportAfterFreeze(finalData);
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(v->v.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try{
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");if(number("select count(*) from qc_it_workflow_task")!=0)throw new IllegalStateException("Existing new tasks; refuse fixture cohort collisions");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            progress=context.getBean(Class.forName("com.ca.report.it.service.QcProgressScoreService"));workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);catalog=context.getBean(QcRuleCatalogService.class);annual=context.getBean(QcAnnualMaterialService.class);
            for(Object bean:List.of(progress,workflow,sampling,annual,context.getBean(QcYearService.class)))bind(bean);
            String before=JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")),scoresBefore=JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));
            var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status->{try{exercise();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
            check("PS17 all projection fixtures roll back preserving existing tasks and legacy score rows",()->before.equals(JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")))&&scoresBefore.equals(JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id")))&&number("select count(*) from qc_it_workflow_task")==0);
        }finally{for(var binding:clocks)binding.field().set(binding.target(),binding.previous());ThreadContext.unbindSubject();if(context!=null)context.close();Files.writeString(root.resolve(".local/progress-score-results-20261205.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"formSemanticsClaimed",false,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));}
        System.out.println("SUMMARY "+results.size()+" progress-score projection checks passed; all fixtures rolled back");
    }
}
