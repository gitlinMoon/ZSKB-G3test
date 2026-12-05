import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.apache.shiro.util.ThreadContext;
import org.springframework.aop.framework.Advised;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.JSONWriter;
import com.ca.report.it.service.QcScheduleService;
import com.ca.report.it.service.QcScopeService;
import com.ca.report.it.service.IQcTaskService;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.util.QcSchedulePlan;
import com.ruoyi.RuoYiApplication;

/** Real schedule activation is exercised in one rollback-only transaction on the retained test DB.
 * No original database, physical upload, external notification, old-task migration or OS-clock mutation. */
public class ScheduleServiceProbe extends SubmissionVersionProbe
{
    static QcScheduleService schedule;
    static QcSchedulePlan plan = new QcSchedulePlan();
    static long ops, reviewer, leader, orgCount;
    static boolean rolledBack;
    static Object clockTarget;
    static Field clockField;
    static Clock previousClock;
    static String baselineTasks, baselineMaterials, baselineScores;

    static void clear() { context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache(); }
    static boolean rejectsFor(String message, Check action) throws Exception
    {
        try { action.run(); return false; }
        catch (com.ruoyi.common.exception.ServiceException exception) { return exception.getMessage().contains(message); }
    }

    static void comparisonChecks() throws Exception
    {
        var semantic = QcScheduleService.class.getDeclaredMethod("sameJson", Object.class, Object.class); semantic.setAccessible(true);
        var millis = QcScheduleService.class.getDeclaredMethod("instantMillis", Object.class); millis.setAccessible(true);
        check("SS-N01 JSON numeric scale changes are semantic equals, but changed values types and keys remain distinct", () ->
            Boolean.TRUE.equals(semantic.invoke(null, JSON.parseObject("{\"cap\":1.00,\"list\":[0.5]}"), JSON.parseObject("{\"cap\":1,\"list\":[0.50]}")))
            && Boolean.FALSE.equals(semantic.invoke(null, JSON.parseObject("{\"cap\":1.00}"), JSON.parseObject("{\"cap\":1.01}")))
            && Boolean.FALSE.equals(semantic.invoke(null, JSON.parseObject("{\"cap\":1}"), JSON.parseObject("{\"cap\":\"1\"}")))
            && Boolean.FALSE.equals(semantic.invoke(null, JSON.parseObject("{\"cap\":1}"), JSON.parseObject("{}"))));
        java.time.LocalDateTime local = java.time.LocalDateTime.of(2026, 3, 26, 0, 0);
        java.util.Date timestamp = java.util.Date.from(local.atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant());
        check("SS-N02 JDBC Timestamp and LocalDateTime represent the same Beijing cutoff without accepting a shifted instant", () ->
            millis.invoke(null, timestamp).equals(millis.invoke(null, local))
            && !millis.invoke(null, timestamp).equals(millis.invoke(null, local.plusSeconds(1)))
            && millis.invoke(null, "2026-03-26T00:00:00") == null);
    }

    static void damageChecks() throws Exception
    {
        long task = taskFor("RQJS", "DEFAULT", "Q1");
        String snapshot = text("select snapshot_json from qc_it_schedule_registration where task_id=?", task);
        JSONObject changed = JSON.parseObject(snapshot); changed.put("periodLabel", "corrupted display snapshot");
        try
        {
            db.update("update qc_it_schedule_registration set snapshot_json=? where task_id=?", changed.toJSONString(), task); clear();
            check("SS-D01 changed display snapshot is rejected without a silent repair", () ->
                rejectsFor("展示快照", () -> { schedule.persist(); return true; })
                && text("select snapshot_json from qc_it_schedule_registration where task_id=?", task).contains("corrupted display snapshot"));
        }
        finally { db.update("update qc_it_schedule_registration set snapshot_json=? where task_id=?", snapshot, task); clear(); }
        String rule = text("select initial_rule_json from qc_it_workflow_task where task_id=?", task);
        changed = JSON.parseObject(rule); changed.put("version", 4);
        try
        {
            db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?", changed.toJSONString(), task); clear();
            check("SS-D02 changed scoring rule remains a real drift despite semantic numeric comparison", () ->
                rejectsFor("ruleJson", () -> { schedule.persist(); return true; }));
        }
        finally { db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?", rule, task); clear(); }
        long packageId = number("select batch_id from qc_it_package_member where task_id=?", task);
        try
        {
            db.update("delete from qc_it_package_member where task_id=?", task); clear();
            check("SS-D03 deleted package membership is rejected and never rebuilt by retry", () ->
                rejectsFor("合并包成员缺失", () -> { schedule.persist(); return true; })
                && number("select count(*) from qc_it_package_member where task_id=?", task) == 0);
        }
        finally { db.update("insert into qc_it_package_member(batch_id,task_id) values(?,?)", packageId, task); clear(); }
        Map<String, Object> reminder = db.queryForMap("select * from qc_it_schedule_reminder where task_id=? order by reminder_id limit 1", task);
        try
        {
            db.update("delete from qc_it_schedule_reminder where reminder_id=?", reminder.get("reminder_id")); clear();
            check("SS-D04 missing scheduled reminder is rejected and not regenerated", () ->
                rejectsFor("提醒日期不完整", () -> { schedule.persist(); return true; })
                && number("select count(*) from qc_it_schedule_reminder where reminder_id=?", reminder.get("reminder_id")) == 0);
        }
        finally
        {
            db.update("insert into qc_it_schedule_reminder(reminder_id,task_id,remind_date,ready_at,status,released_at,created_at) values(?,?,?,?,?,?,?)",
                reminder.get("reminder_id"), reminder.get("task_id"), reminder.get("remind_date"), reminder.get("ready_at"),
                reminder.get("status"), reminder.get("released_at"), reminder.get("created_at")); clear();
        }
        check("SS-D05 restored private damage fixtures return to valid idempotent activation", () ->
            ((Number) schedule.persist().get("createdTaskCount")).intValue() == 0);
    }

    static void queryChecks() throws Exception
    {
        IQcTaskService taskService = context.getBean(IQcTaskService.class);
        QcTask formal = new QcTask(); formal.setOrgId(org); formal.getParams().put("workflowMode", "FORMAL");
        List<QcTask> formalRows = taskService.selectTaskList(formal);
        check("SS-Q01 FORMAL task query returns only the ninety-six new workflow tasks for the selected institution", () ->
            formalRows.size() == 96 && formalRows.stream().allMatch(task -> task.getPeriodKey().startsWith("2026-N05-")));
        QcTask legacy = new QcTask(); legacy.setOrgId(org); legacy.getParams().put("workflowMode", "LEGACY");
        List<QcTask> legacyRows = taskService.selectTaskList(legacy);
        check("SS-Q02 LEGACY task query excludes all formally scheduled workflow tasks", () ->
            !legacyRows.isEmpty() && legacyRows.stream().noneMatch(task -> task.getPeriodKey().startsWith("2026-N05-"))
            && legacyRows.size() == number("select count(*) from qc_it_task t where t.org_id=? and not exists(select 1 from qc_it_workflow_task w where w.task_id=t.task_id)", org));
        QcTask invalid = new QcTask(); invalid.getParams().put("workflowMode", "UNAPPROVED");
        check("SS-Q03 invalid task workflow filter is rejected before query", () -> denied(() -> { taskService.selectTaskList(invalid); return true; }));
    }

    @SuppressWarnings("unchecked") static <T> T servlet(Class<T> type, Map<String, Object> values)
    {
        Map<String, Object> attributes = new HashMap<>();
        return (T) java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class[]{type}, (proxy, method, args) ->
        {
            switch (method.getName())
            {
                case "getAttribute": return attributes.get(args[0]);
                case "getAttributeNames": return java.util.Collections.enumeration(attributes.keySet());
                case "setAttribute": attributes.put((String) args[0], args[1]); return null;
                case "removeAttribute": attributes.remove(args[0]); return null;
                case "encodeURL": case "encodeRedirectURL": return args[0];
                case "toString": return "ScheduleReminderServletFixture";
            }
            if (values.containsKey(method.getName())) { return values.get(method.getName()); }
            Class<?> result = method.getReturnType();
            if (!result.isPrimitive()) { return null; }
            if (result == boolean.class) { return false; }
            if (result == long.class) { return 0L; }
            if (result == char.class) { return '\0'; }
            if (result == double.class) { return 0d; }
            if (result == float.class) { return 0f; }
            return 0;
        });
    }

    static void renderReminders(List<Map<String, Object>> reminders) throws Exception
    {
        var servlet = servlet(jakarta.servlet.ServletContext.class, Map.of("getContextPath", ""));
        var session = servlet(jakarta.servlet.http.HttpSession.class, Map.of("getServletContext", servlet));
        Map<String, Object> requestValues = new HashMap<>();
        requestValues.putAll(Map.of("getContextPath", "", "getRequestURI", "/qc/schedule/reminders", "getServletPath", "/qc/schedule/reminders",
            "getScheme", "http", "getServerName", "127.0.0.1", "getServerPort", 8089, "getMethod", "GET"));
        requestValues.putAll(Map.of("getServletContext", servlet, "getSession", session, "getParameterMap", Map.of(), "getLocale", Locale.SIMPLIFIED_CHINESE));
        var request = servlet(jakarta.servlet.http.HttpServletRequest.class, requestValues);
        var response = servlet(jakarta.servlet.http.HttpServletResponse.class, Map.of());
        var app = JakartaServletWebApplication.buildApplication(servlet);
        String html = context.getBean(org.thymeleaf.spring6.SpringTemplateEngine.class).process("qc/schedule/reminders",
            new org.thymeleaf.context.WebContext(app.buildExchange(request, response), Locale.SIMPLIFIED_CHINESE, Map.of("reminders", reminders)));
        Files.writeString(Path.of(".local/schedule-service-reminders-render.html"), html);
        var inline = java.util.regex.Pattern.compile("QcScheduleView.reminders\\(document.getElementById\\('reminder-list'\\),(.*?),ctx\\);", java.util.regex.Pattern.DOTALL).matcher(html);
        check("SS-R01 actual reminder mapper results render with production SpringTemplateEngine and inline readable date strings", () ->
            inline.find() && JSON.parseArray(inline.group(1)).size() == reminders.size()
            && !html.contains("[[${") && !html.contains("java.time.LocalDateTime"));
    }

    static void setClock(String instant) throws Exception
    {
        clockField.set(clockTarget, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    static String oldTasks()
    { return JSON.toJSONString(db.queryForList("select * from qc_it_task where period_key not like '2026-N05-%' order by task_id")); }
    static String oldMaterials()
    { return JSON.toJSONString(db.queryForList("select * from qc_it_submission order by sub_id")); }
    static String oldScores()
    { return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id")); }
    static long taskFor(String code, String variant, String period)
    {
        return number("select task_id from qc_it_schedule_registration where assessment_year=2026 and org_id=? and batch_key=?",
            org, "2026:" + code + ":" + variant + ":" + period);
    }

    static void exercise() throws Exception
    {
        user(ops);
        comparisonChecks();
        Map<String, Object> preview = schedule.preview();
        long expected = orgCount * 96;
        check("SS01 preview covers enabled institutions and 33 ordinary items without changing a legacy row", () ->
            ((Number) preview.get("orgCount")).longValue() == orgCount
            && ((Number) preview.get("expectedTaskCount")).longValue() == expected
            && ((Number) preview.get("ordinaryItemCount")).intValue() == 33
            && Boolean.FALSE.equals(preview.get("completeAnnualManifest"))
            && number("select count(*) from qc_it_schedule_registration") == 0);
        check("SS02 stale configuration preview is rejected before activation", () ->
            denied(() -> { schedule.persist("stale", String.valueOf(preview.get("orgScopeHash"))); return true; })
            && number("select count(*) from qc_it_schedule_plan") == 0);
        check("SS03 stale institution preview is rejected before activation", () ->
            denied(() -> { schedule.persist(String.valueOf(preview.get("configHash")), "stale"); return true; })
            && number("select count(*) from qc_it_schedule_plan") == 0);
        Map<String, Object> activated = schedule.persist(String.valueOf(preview.get("configHash")), String.valueOf(preview.get("orgScopeHash")));
        check("SS04 activation persists all ordinary task registrations with windows atomically", () ->
            ((Number) activated.get("createdTaskCount")).longValue() == expected
            && schedule.isActivatedYear(2026) && !schedule.isActivatedYear(2027)
            && number("select count(*) from qc_it_schedule_registration") == expected
            && number("select count(*) from qc_it_task where period_key like '2026-N05-%'") == expected
            && number("select count(*) from qc_it_workflow_task") == expected);
        long remindersBefore = number("select count(*) from qc_it_schedule_reminder");
        Map<String, Object> again = schedule.persist();
        check("SS05 identical activation returns zero new tasks and leaves reminder dates unique", () ->
            Boolean.TRUE.equals(again.get("idempotent")) && ((Number) again.get("createdTaskCount")).intValue() == 0
            && number("select count(*) from qc_it_schedule_registration") == expected
            && number("select count(*) from qc_it_schedule_reminder") == remindersBefore
            && number("select count(*) from (select task_id,remind_date,count(*) n from qc_it_schedule_reminder group by task_id,remind_date having n>1) x") == 0);
        damageChecks(); queryChecks();
        check("SS06 paused RB and special adapters are not impersonated by ordinary form tasks or complete manifests", () ->
            number("select count(*) from qc_it_schedule_registration where item_code in ('RB','BF','SJXH','ZGZL')") == 0
            && number("select count(*) from qc_it_year_expected_item where assessment_year=2026") == 0
            && number("select count(*) from qc_it_workflow_year where assessment_year=2026 and manifest_sealed_at is not null") == 0
            && JSON.parseArray(text("select blockers_json from qc_it_schedule_plan where assessment_year=2026")).size() == 4);
        check("SS07 P4 Q4 keeps quarter and annual variants as distinct tasks under one common window", () ->
            number("select count(*) from qc_it_schedule_registration where org_id=? and batch_key in ('2026:DWTG:QUARTER:Q4','2026:DWTG:ANNUAL_AUDIT:Q4','2026:QXQD:QUARTER:Q4','2026:QXQD:ANNUAL_PUBLICITY:Q4','2026:PLDC:DEFAULT:Q4')", org) == 5
            && number("select count(distinct t.period_key) from qc_it_schedule_registration r join qc_it_task t on t.task_id=r.task_id where r.org_id=? and r.item_code='DWTG' and r.batch_key like '%:Q4'", org) == 2
            && number("select count(*) from qc_it_schedule_registration r join qc_it_workflow_task w on w.task_id=r.task_id where r.org_id=? and r.batch_key in ('2026:DWTG:QUARTER:Q4','2026:DWTG:ANNUAL_AUDIT:Q4','2026:QXQD:QUARTER:Q4','2026:QXQD:ANNUAL_PUBLICITY:Q4','2026:PLDC:DEFAULT:Q4') and w.normal_due_date='2026-10-20' and w.final_end_at='2026-11-05 00:00:00'", org) == 5);
        check("SS08 both account stages point to their own annual final anchors", () ->
            number("select count(*) from qc_it_schedule_registration r join qc_it_workflow_task w on w.task_id=r.task_id join qc_it_schedule_registration a on a.task_id=w.collection_task_id where r.item_code in ('ZHLC','LZDG') and r.phase='STAGE' and a.item_code=r.item_code and a.org_id=r.org_id and a.phase='FINAL'") == orgCount * 2);
        check("SS09 annual anchor opens continuously before its October reminder", () ->
            number("select count(*) from qc_it_schedule_registration r join qc_it_workflow_task w on w.task_id=r.task_id where r.item_code in ('PX','ZHLC','LZDG') and r.phase='FINAL' and w.opening_date='2025-11-05' and w.normal_due_date='2026-10-20' and w.final_end_at='2026-11-05 00:00:00'") == orgCount * 3);
        check("SS10 stages have no duplicate human reminders", () ->
            number("select count(*) from qc_it_schedule_reminder n join qc_it_schedule_registration r on r.task_id=n.task_id where r.phase='STAGE'") == 0);
        check("SS11 independent annual SJXG samples retain November tenth while last month closes November fourth", () ->
            number("select count(*) from qc_it_schedule_registration r join qc_it_workflow_task w on w.task_id=r.task_id where r.item_code='SJXG' and r.variant='ANNUAL_SAMPLES' and w.normal_due_date='2026-11-10' and w.grace_days=0") == orgCount
            && number("select count(*) from qc_it_schedule_registration r join qc_it_workflow_task w on w.task_id=r.task_id where r.batch_key='2026:SJXG:MONTHLY:M10' and w.normal_due_date='2026-11-01' and w.final_end_at='2026-11-05 00:00:00'") == orgCount);

        List<Long> allIds = db.queryForList("select task_id from qc_it_schedule_registration order by task_id", Long.class);
        List<Long> largeRequest = new ArrayList<>(allIds);
        long max = allIds.get(allIds.size() - 1);
        for (int i = 1; i <= 1100; i++) { largeRequest.add(max + i); }
        check("SS12 scoped metadata handles more than one thousand requested IDs without losing current scope", () ->
            schedule.taskMetadata(largeRequest).size() == expected);
        Map<String, Object> account = schedule.taskMetadata(List.of(taskFor("ZHLC", "PHASE", "STAGE")))
            .get(taskFor("ZHLC", "PHASE", "STAGE"));
        check("SS13 annual package metadata links the final collection and provides readable dates and names", () ->
            Boolean.TRUE.equals(account.get("annualPackage"))
            && ((Number) account.get("packageAnchorTaskId")).longValue() == taskFor("ZHLC", "FINAL", "FINAL")
            && "年度账号材料组合".equals(account.get("packageName"))
            && "2026-06-15".equals(account.get("normalDue")) && "2026-06-30".equals(account.get("finalDue")));
        long ordinary = taskFor("RQJS", "DEFAULT", "Q1");
        Map<String, Object> ordinaryData = schedule.taskMetadata(List.of(ordinary)).get(ordinary);
        check("SS14 ordinary package metadata uses its own visible task as the grouping anchor", () ->
            !Boolean.TRUE.equals(ordinaryData.get("annualPackage"))
            && ((Number) ordinaryData.get("packageAnchorTaskId")).longValue() == ordinary
            && "P1".equals(ordinaryData.get("packageCode")));

        db.update("update qc_it_task set assignee_id=? where task_id=?", filler, ordinary);
        context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();
        user(filler);
        check("SS15 filler receives only current own assigned institution tasks", () ->
        {
            var visible = schedule.taskMetadata(largeRequest);
            return visible.containsKey(ordinary) && visible.keySet().stream().allMatch(id ->
                number("select count(*) from qc_it_task where task_id=? and org_id=? and assignee_id=?", id, org, filler) == 1);
        });
        check("SS16 filler cannot activate a schedule", () -> denied(() -> { schedule.persist(); return true; }));
        user(leader);
        check("SS17 leader metadata follows all explicitly bound institutions", () ->
        {
            Set<Long> managed = Set.copyOf(context.getBean(QcScopeService.class).managedOrgIds());
            return !schedule.taskMetadata(allIds).isEmpty() && schedule.taskMetadata(allIds).values().stream()
                .allMatch(row -> managed.contains(((Number) row.get("orgId")).longValue()));
        });
        user(reviewer);
        check("SS18 dedicated reviewer cannot read fill reminders or metadata or activate schedules", () ->
            denied(() -> { schedule.reminders(); return true; })
            && denied(() -> { schedule.taskMetadata(allIds); return true; })
            && denied(() -> { schedule.persist(); return true; }));
        user(ops);
        setClock("2026-03-01T04:00:00Z");
        int released = 0, changed;
        do { changed = schedule.remindReady(5000); released += changed; } while (changed > 0);
        final int totalReleased = released;
        check("SS19 due reminders release once into internal outbox without external delivery or duplicate rows", () ->
            totalReleased > 0 && schedule.remindReady(5000) == 0
            && number("select count(*) from qc_it_schedule_reminder where status='READY'") == totalReleased
            && number("select count(*) from qc_it_schedule_reminder") == remindersBefore);
        var rawReminders = context.getBean(com.ca.report.it.mapper.QcScheduleMapper.class).selectReminders(Map.of());
        String rawFingerprint = JSON.toJSONString(rawReminders);
        var firstView = schedule.reminders(); var secondView = schedule.reminders();
        check("SS20-C1 consecutive reminder reads produce equal independent views and preserve MyBatis cached snapshots", () ->
            !firstView.isEmpty() && firstView.equals(secondView) && firstView != secondView
            && firstView.get(0) != secondView.get(0) && firstView.get(0) != rawReminders.get(0)
            && rawReminders.get(0).containsKey("snapshotJson")
            && rawFingerprint.equals(JSON.toJSONString(rawReminders)));
        firstView.get(0).put("periodLabel", "caller-only change");
        check("SS20-C2 caller mutations cannot damage later reminder reads or cached database models", () ->
            schedule.reminders().equals(secondView) && rawFingerprint.equals(JSON.toJSONString(rawReminders))
            && number("select count(*) from qc_it_schedule_reminder") == remindersBefore);
        check("SS20 reminder view provides formatted dates and the same readable task metadata", () ->
            !schedule.reminders().isEmpty() && schedule.reminders().stream().allMatch(row ->
                row.get("remindDate") instanceof String && row.get("normalDue") instanceof String
                && row.get("finalDue") instanceof String && row.get("periodLabel") != null
                && row.get("itemCode") != null && row.get("itemName") != null && row.get("orgName") != null));
        renderReminders(schedule.reminders());
        user(filler);
        check("SS21 filler outbox visibility remains current-task assignment scoped", () ->
            schedule.reminders().stream().allMatch(row -> number("select count(*) from qc_it_task where task_id=? and org_id=? and assignee_id=?",
                row.get("taskId"), org, filler) == 1));
        user(ops);
        setClock("2026-12-05T04:00:00Z");
        check("SS22 expired reminders do not flood users when activated after the calendar year cutoff", () -> schedule.remindReady(5000) == 0);
        check("SS23 unsupported reminder batch limits fail before any release", () ->
            denied(() -> { schedule.remindReady(0); return true; }) && denied(() -> { schedule.remindReady(5001); return true; }));
    }

    public static void main(String[] args) throws Exception
    {
        Path root = Path.of("").toAbsolutePath();
        String database = "ca_report_verify_20261202_closeout_v2";
        String password = Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream()
            .filter(line -> line.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try
        {
            context = new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local",
                "--spring.config.additional-location=optional:file:./.local/", "--server.port=0",
                "--spring.quartz.auto-startup=false", "--qc.workflow.v2.enabled=false",
                "--ruoyi.profile=" + root.resolve(".local/verify-uploads"),
                "--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/" + database
                    + "?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8",
                "--spring.datasource.druid.master.password=" + password);
            db = new JdbcTemplate(context.getBean(DataSource.class));
            if (!database.equals(text("select database()"))) { throw new IllegalStateException("Wrong database"); }
            if (number("select count(*) from qc_it_workflow_task") != 0
                || number("select count(*) from qc_it_workflow_year where assessment_year=2026") != 0)
            { throw new IllegalStateException("Existing V2 workflows; refuse cohort/annual fixture collision"); }
            for (String table : List.of("qc_it_schedule_plan", "qc_it_schedule_registration", "qc_it_schedule_reminder"))
            {
                if (number("select count(*) from " + table) != 0) { throw new IllegalStateException("Existing schedule activation; refuse overwriting it"); }
            }
            org = number("select org_id from qc_it_org where org_code='CA011'");
            filler = number("select user_id from sys_user where login_name='verify_a_filler'");
            ops = number("select user_id from sys_user where login_name='qc_local_admin'");
            reviewer = number("select user_id from sys_user where login_name='qc_local_reviewer'");
            leader = number("select leader_id from qc_it_org where org_id=?", org);
            orgCount = number("select count(*) from qc_it_org where status='0'");
            schedule = context.getBean(QcScheduleService.class);
            clockTarget = schedule;
            while (clockTarget instanceof Advised proxy) { clockTarget = proxy.getTargetSource().getTarget(); }
            clockField = clockTarget.getClass().getDeclaredField("clock"); clockField.setAccessible(true);
            previousClock = (Clock) clockField.get(clockTarget);
            String tasksBefore = oldTasks(), materialsBefore = oldMaterials(), scoresBefore = oldScores();
            baselineTasks = tasksBefore; baselineMaterials = materialsBefore; baselineScores = scoresBefore;
            long formsBefore = number("select count(*) from qc_it_form_def");
            var tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status -> {
                try
                {
                    exercise();
                    check("SS24 full activation does not claim or change pre-existing tasks, submissions or scores", () ->
                        tasksBefore.equals(oldTasks()) && materialsBefore.equals(oldMaterials()) && scoresBefore.equals(oldScores()));
                }
                catch (Exception exception) { throw new RuntimeException(exception); }
                finally { status.setRollbackOnly(); }
            });
            rolledBack = true;
            check("SS25 fixture rollback removes new schedule windows memberships and outbox rows", () ->
                number("select count(*) from qc_it_schedule_plan") == 0
                && number("select count(*) from qc_it_schedule_registration") == 0
                && number("select count(*) from qc_it_schedule_reminder") == 0
                && number("select count(*) from qc_it_workflow_task") == 0
                && number("select count(*) from qc_it_workflow_year where assessment_year=2026") == 0
                && number("select count(*) from qc_it_form_def") == formsBefore
                && tasksBefore.equals(oldTasks()) && materialsBefore.equals(oldMaterials()) && scoresBefore.equals(oldScores()));
        }
        finally
        {
            if (clockField != null && previousClock != null) { clockField.set(clockTarget, previousClock); }
            if (db != null && baselineTasks != null)
            {
                rolledBack = number("select count(*) from qc_it_schedule_plan") == 0
                    && number("select count(*) from qc_it_schedule_registration") == 0
                    && number("select count(*) from qc_it_schedule_reminder") == 0
                    && number("select count(*) from qc_it_task where period_key like '2026-N05-%'") == 0
                    && baselineTasks.equals(oldTasks()) && baselineMaterials.equals(oldMaterials()) && baselineScores.equals(oldScores());
            }
            Files.writeString(root.resolve(".local/schedule-service-results-20261205.json"), JSONObject.of("checks", results,
                "rolledBack", rolledBack, "browserAcceptance", false, "scope",
                "real immutable schedule creation, ordinary/annual packages, scope and local reminder outbox; rollback only, no original DB or clock changes")
                .toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject(); if (context != null) { context.close(); }
        }
        System.out.println("SUMMARY " + results.size() + " schedule service checks passed; all own SQL rolled back");
    }
}
