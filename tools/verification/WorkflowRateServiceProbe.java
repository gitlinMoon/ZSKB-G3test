import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.apache.shiro.util.ThreadContext;
import org.springframework.aop.framework.Advised;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.JSONWriter;
import com.ca.report.it.domain.QcSampleBatch;
import com.ca.report.it.domain.QcTaskFreeze;
import com.ca.report.it.domain.QcWorkflowTask;
import com.ca.report.it.service.IQcSubmissionService;
import com.ca.report.it.service.QcAttachmentService;
import com.ca.report.it.service.QcSamplingService;
import com.ca.report.it.service.QcWorkflowService;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.config.RuoYiConfig;

/** Real form/register/submit/freeze/sampling integration for coverage rates.
 * Only self-created fixtures in the retained test database are used. An outer
 * READ_COMMITTED transaction always rolls back; own physical files are removed.
 * This does not run a scanner or register real user tasks. */
public class WorkflowRateServiceProbe extends SubmissionVersionProbe
{
    static final int YEAR = 2094;
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static final LocalDate OPEN = LocalDate.of(YEAR, 5, 1), DUE = LocalDate.of(YEAR, 5, 10);
    static final List<Path> ownFiles = new ArrayList<>();
    static final List<Long> ownTasks = new ArrayList<>(), ownAttachments = new ArrayList<>();
    static final List<String> ownForms = new ArrayList<>();
    static final List<ClockBinding> clocks = new ArrayList<>();
    static QcWorkflowService workflow;
    static QcSamplingService sampling;
    static boolean sqlRolledBack;
    record ClockBinding(Object target, Field field, Clock original) { }

    static void bindClock(Object bean) throws Exception
    {
        Object target = bean;
        while (target instanceof Advised advised) { target = advised.getTargetSource().getTarget(); }
        Field field = target.getClass().getDeclaredField("clock"); field.setAccessible(true);
        clocks.add(new ClockBinding(target, field, (Clock) field.get(target)));
    }

    static void at(String instant) throws Exception
    {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        for (var binding : clocks) { binding.field().set(binding.target(), clock); }
    }

    static java.util.Date date(LocalDate value)
    { return java.util.Date.from(value.atStartOfDay(ZONE).toInstant()); }

    static String form(boolean rate, String numeratorType, String denominatorType)
    {
        String id = "F_RS_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        JSONArray fields = rate ? JSONArray.of(
                JSONObject.of("key", "signed", "label", "实签人数", "type", numeratorType, "required", true),
                JSONObject.of("key", "should", "label", "应签人数", "type", denominatorType, "required", true))
                : JSONArray.of(JSONObject.of("key", "answer", "label", "策略是否符合", "type", "boolean", "required", true),
                        JSONObject.of("key", "nsup", "label", "不支持说明", "type", "textarea", "required", false));
        fields.add(JSONObject.of("key", "proof", "label", "证明材料", "type", "file", "required", true));
        String schema = JSONObject.of("fields", fields).toJSONString();
        db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",
                id, "V2覆盖率隔离服务回归", schema);
        ownForms.add(id); return id;
    }

    static long fixture(String label, String itemCode, String form)
    {
        long id = task(label, 1, itemCode); ownTasks.add(id);
        db.update("update qc_it_task set form_id=?,due_date=? where task_id=?", form, java.sql.Date.valueOf(DUE), id);
        context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();
        return id;
    }

    static QcWorkflowTask config(long taskId, boolean rate)
    {
        var value = new QcWorkflowTask(); value.setTaskId(taskId); value.setWorkflowVersion(2); value.setAssessmentYear(YEAR);
        value.setOpeningDate(date(OPEN)); value.setNormalDueDate(date(DUE)); value.setLateEnabled(false); value.setGraceDays(0);
        value.setSourceKind("FORM"); value.setPolicyVersion("V2");
        value.setFullScoreSnapshot(rate ? new BigDecimal("2.00") : new BigDecimal("3.00"));
        JSONObject check = rate ? JSONObject.of("op", "rate", "num", "signed", "den", "should", "points", 2, "desc", "签署覆盖不足")
                : JSONObject.of("op", "bool_false", "field", "answer", "per", new BigDecimal("0.50"), "desc", "策略未满足");
        value.setInitialRuleJson(JSONObject.of("version", 2, "missing_submission",
                JSONObject.of("points", rate ? 2 : 3, "reason", "本批未提交"), "checks", JSONArray.of(check)).toJSONString());
        return value;
    }

    static long proof(long taskId) throws Exception
    {
        byte[] payload = "coverage rate service fixture".getBytes(StandardCharsets.UTF_8);
        MultipartFile file = new MultipartFile() {
            public String getName() { return "file"; }
            public String getOriginalFilename() { return "workflow-rate-service-probe.txt"; }
            public String getContentType() { return "text/plain"; }
            public boolean isEmpty() { return false; }
            public long getSize() { return payload.length; }
            public byte[] getBytes() { return payload; }
            public InputStream getInputStream() { return new ByteArrayInputStream(payload); }
            public void transferTo(File destination) throws IOException { Files.write(destination.toPath(), payload); }
        };
        var attachment = context.getBean(QcAttachmentService.class).upload(file, "proof", taskId);
        Path base = Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        if (!attachment.getFilePath().startsWith("/profile/")) { throw new IllegalStateException("Unexpected own upload path"); }
        Path own = base.resolve(attachment.getFilePath().substring("/profile/".length())).normalize();
        if (!own.startsWith(base)) { throw new IllegalStateException("Own upload escaped test profile"); }
        ownFiles.add(own); ownAttachments.add(attachment.getAttId()); return attachment.getAttId();
    }

    static JSONObject rateValues(long attachment, int signed, int should)
    { return JSONObject.of("signed", signed, "should", should, "proof", JSONArray.of(attachment)); }

    static long save(long taskId, JSONObject values)
    { return ((Number) submissions.submit(taskId, values.toJSONString(), key(), revision(taskId)).get("subId")).longValue(); }

    static String scoreState()
    { return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id")); }

    static long rows(String table, long taskId)
    { return number("select count(*) from " + table + " where task_id=?", taskId); }

    static boolean amount(QcTaskFreeze freeze, String expected)
    { return freeze.getInitialDeduct().compareTo(new BigDecimal(expected)) == 0; }

    public static void main(String[] args) throws Exception
    {
        Path root = Path.of("").toAbsolutePath(); String database = "ca_report_verify_20261202_closeout_v2";
        String password = Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream()
                .filter(line -> line.startsWith("password=")).findFirst().orElseThrow().substring(9);
        boolean physicalCleaned = false;
        try
        {
            prefix = YEAR + "-rs" + System.currentTimeMillis() + "-";
            context = new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local",
                    "--spring.config.additional-location=optional:file:./.local/", "--server.port=0",
                    "--spring.quartz.auto-startup=false", "--qc.workflow.v2.enabled=false",
                    "--ruoyi.profile=" + root.resolve(".local/verify-uploads"),
                    "--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/" + database
                            + "?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8",
                    "--spring.datasource.druid.master.password=" + password);
            db = new JdbcTemplate(context.getBean(DataSource.class));
            if (!database.equals(text("select database()"))) { throw new IllegalStateException("Wrong database"); }
            if (number("select count(*) from qc_it_workflow_task where assessment_year=?", YEAR) != 0)
            { throw new IllegalStateException("Existing year fixtures; refuse to include others in sampling"); }
            org = number("select org_id from qc_it_org where org_code='CA011'");
            filler = number("select user_id from sys_user where login_name='verify_a_filler'");
            submissions = context.getBean(IQcSubmissionService.class);
            workflow = context.getBean(QcWorkflowService.class); sampling = context.getBean(QcSamplingService.class);
            bindClock(workflow); bindClock(sampling); user(filler);
            String scoreBefore = scoreState();
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            transaction.executeWithoutResult(status -> {
                try
                {
                    at(YEAR + "-05-05T04:00:00Z");
                    String rateForm = form(true, "number", "number"), unsupportedForm = form(false, null, null);
                    String wrongNumerator = form(true, "text", "number"), wrongDenominator = form(true, "number", "text");
                    long zero = fixture("rate-zero", "SMCN", rateForm), partial = fixture("rate-partial", "SMCN", rateForm);
                    long invalid = fixture("rate-invalid-input", "SMCN", rateForm), missing = fixture("rate-missing", "SMCN", rateForm);
                    long unsupported = fixture("mmsq-explanation", "MMSQ", unsupportedForm);
                    long badNum = fixture("rate-bad-num-schema", "SMCN", wrongNumerator);
                    long badDen = fixture("rate-bad-den-schema", "SMCN", wrongDenominator);
                    workflow.register(config(zero, true)); workflow.register(config(partial, true)); workflow.register(config(invalid, true));
                    workflow.register(config(missing, true)); workflow.register(config(unsupported, false));
                    check("WRS01 actual number number file form registers the explicit rate contract", () ->
                            workflow.window(zero) != null && rows("qc_it_sample_member", zero) == 1
                            && "rate".equals(JSON.parseObject(workflow.window(zero).getInitialRuleJson()).getJSONArray("checks").getJSONObject(0).getString("op")));
                    check("WRS02 nonnumber numerator rejects registration without workflow or member", () ->
                            denied(() -> { workflow.register(config(badNum, true)); return true; })
                            && workflow.window(badNum) == null && rows("qc_it_sample_member", badNum) == 0);
                    check("WRS03 nonnumber denominator rejects registration without workflow or member", () ->
                            denied(() -> { workflow.register(config(badDen, true)); return true; })
                            && workflow.window(badDen) == null && rows("qc_it_sample_member", badDen) == 0);
                    long zeroAtt = proof(zero), partialAtt = proof(partial), invalidAtt = proof(invalid), unsupportedAtt = proof(unsupported);
                    long zeroSub = save(zero, rateValues(zeroAtt, 0, 0));
                    check("WRS04 actual zero denominator submission is retained without immediate grading", () ->
                            "已提交".equals(text("select status from qc_it_submission where sub_id=?", zeroSub))
                            && "已提交".equals(text("select status from qc_it_task where task_id=?", zero))
                            && rows("qc_it_task_freeze", zero) == 0 && scoreBefore.equals(scoreState()));
                    long partialSub = save(partial, rateValues(partialAtt, 7, 10));
                    check("WRS05 positive coverage submission preserves exact counts and file linkage", () ->
                            JSON.parseObject(text("select values_json from qc_it_submission where sub_id=?", partialSub)).getIntValue("signed") == 7
                            && JSON.parseObject(text("select values_json from qc_it_submission where sub_id=?", partialSub)).getIntValue("should") == 10
                            && number("select count(*) from qc_it_submission_attachment where sub_id=? and att_id=?", partialSub, partialAtt) == 1);
                    long invalidRevision = revision(invalid);
                    check("WRS06 numerator greater than denominator rejects with no partial submission", () ->
                            denied(() -> { save(invalid, rateValues(invalidAtt, 11, 10)); return true; })
                            && rows("qc_it_submission", invalid) == 0 && revision(invalid) == invalidRevision
                            && number("select count(*) from qc_it_submission_attachment where att_id=?", invalidAtt) == 0);
                    long unsupportedSub = save(unsupported, JSONObject.of("answer", false, "nsup", "系统不支持并已立项商议，说明不免扣", "proof", JSONArray.of(unsupportedAtt)));
                    check("WRS07 MMSQ unsupported explanation remains submitted without automatic review routing", () ->
                            "已提交".equals(text("select status from qc_it_submission where sub_id=?", unsupportedSub))
                            && rows("qc_it_task_freeze", unsupported) == 0 && scoreBefore.equals(scoreState()));
                    at(YEAR + "-05-10T16:00:00Z");
                    QcTaskFreeze zeroFreeze = workflow.freeze(zero), partialFreeze = workflow.freeze(partial);
                    QcTaskFreeze unsupportedFreeze = workflow.freeze(unsupported), missingFreeze = workflow.freeze(missing);
                    // Invalid input is still a real registered obligation; freeze it as missing before sealing its cohort.
                    workflow.freeze(invalid);
                    check("WRS08 zero denominator freezes valid submitted material with two point deduction", () ->
                            Objects.equals(zeroSub, zeroFreeze.getFrozenSubId()) && "SUBMITTED".equals(zeroFreeze.getFreezeReason())
                            && amount(zeroFreeze, "2.00")
                            && JSON.parseObject(zeroFreeze.getInitialDetailJson()).getJSONArray("entries").getJSONObject(0).getBooleanValue("zeroDenominator"));
                    check("WRS09 seven of ten actual frozen coverage deducts sixty hundredths", () ->
                            Objects.equals(partialSub, partialFreeze.getFrozenSubId()) && amount(partialFreeze, "0.60"));
                    check("WRS10 MMSQ false still deducts normally despite unsupported explanation", () ->
                            Objects.equals(unsupportedSub, unsupportedFreeze.getFrozenSubId()) && amount(unsupportedFreeze, "0.50")
                            && JSON.parseObject(unsupportedFreeze.getValuesSnapshotJson()).getString("nsup").contains("说明不免扣")
                            && !JSON.parseObject(unsupportedFreeze.getInitialDetailJson()).getBooleanValue("materialContentReviewed"));
                    check("WRS11 absent material freezes only its whole submission shortage", () ->
                            missingFreeze.getFrozenSubId() == null && "MISSING".equals(missingFreeze.getFreezeReason())
                            && amount(missingFreeze, "2.00") && JSON.parseObject(missingFreeze.getInitialDetailJson()).getJSONArray("entries").size() == 1);
                    QcSampleBatch batch = sampling.sampleCohort("V2", workflow.window(zero).getFinalEndAt());
                    check("WRS12 zero rate material enters ordinary three material sixty percent pool", () ->
                            batch.getRegisteredSize() == 5 && batch.getPopulationSize() == 3 && batch.getSampleSize() == 2
                            && number("select eligible from qc_it_sample_member where task_id=?", zero) == 1
                            && number("select eligible from qc_it_sample_member where task_id=?", partial) == 1
                            && number("select eligible from qc_it_sample_member where task_id=?", unsupported) == 1
                            && number("select eligible from qc_it_sample_member where task_id=?", missing) == 0
                            && number("select count(*) from qc_it_sample_review_task where batch_id=?", batch.getBatchId()) == 2);
                    QcSampleBatch again = sampling.sampleCohort("V2", workflow.window(zero).getFinalEndAt());
                    check("WRS13 freeze and sampling retries do not add exceptions or duplicate results", () ->
                            Objects.equals(workflow.freeze(zero).getFreezeId(), zeroFreeze.getFreezeId())
                            && Objects.equals(again.getBatchId(), batch.getBatchId()) && again.getSampleSize() == 2
                            && number("select count(*) from qc_it_sample_review_task where batch_id=?", batch.getBatchId()) == 2
                            && scoreBefore.equals(scoreState()));
                }
                catch (Exception failure) { throw new RuntimeException(failure); }
                finally { status.setRollbackOnly(); }
            });
            sqlRolledBack = true;
            check("WRS14 self created SQL fixtures roll back and all existing scores remain unchanged", () -> {
                for (long taskId : ownTasks)
                {
                    for (String table : List.of("qc_it_task", "qc_it_submission", "qc_it_workflow_task", "qc_it_task_freeze", "qc_it_sample_member"))
                        if (table.equals("qc_it_task") ? number("select count(*) from qc_it_task where task_id=?", taskId) != 0 : rows(table, taskId) != 0) { return false; }
                }
                for (long attachment : ownAttachments)
                    if (number("select count(*) from qc_it_attachment where att_id=?", attachment) != 0
                            || number("select count(*) from qc_it_submission_attachment where att_id=?", attachment) != 0) { return false; }
                for (String form : ownForms) if (number("select count(*) from qc_it_form_def where form_id=?", form) != 0) { return false; }
                return number("select count(*) from qc_it_workflow_task where assessment_year=?", YEAR) == 0 && scoreBefore.equals(scoreState());
            });
        }
        finally
        {
            try
            {
                for (var binding : clocks) { binding.field().set(binding.target(), binding.original()); }
                for (Path file : ownFiles) { Files.deleteIfExists(file); }
                physicalCleaned = ownFiles.stream().noneMatch(Files::exists);
                if (sqlRolledBack) { check("WRS15 own physical proof files are removed after rollback", () -> ownFiles.stream().noneMatch(Files::exists)); }
            }
            finally
            {
                Files.writeString(root.resolve(".local/workflow-rate-service-results-20261204.json"),
                        JSON.toJSONString(Map.of("checks", results, "sqlRolledBack", sqlRolledBack,
                                "own_physical_uploads_removed", physicalCleaned, "own_task_ids", ownTasks,
                                "scope", "real Spring form registration submission freeze sampling; no browser or production activation"), JSONWriter.Feature.PrettyFormat));
                ThreadContext.unbindSubject(); if (context != null) { context.close(); }
            }
        }
        if (!physicalCleaned) { throw new AssertionError("Own physical upload cleanup failed"); }
        System.out.println("SUMMARY " + results.size() + " V2 rate service checks passed; own fixtures rolled back and uploads removed");
    }
}
