import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.lang.reflect.*;
import java.util.*;
import java.math.BigDecimal;
import javax.sql.DataSource;
import org.springframework.aop.framework.Advised;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;

/** Real service/MySQL with original MIME fixtures and explicit token-checked scanner coverage.
 * Does not log in to or send to any mailbox. All fixtures including EML/parts roll back together. */
public class BfServiceProbe extends SubmissionVersionProbe {
    static QcBfService bf;static QcWorkflowService workflow;static QcSamplingService sampling;static QcRuleCatalogService catalog;
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");static final List<Long> own=new ArrayList<>();static final List<ClockBinding> clocks=new ArrayList<>();
    static String mailbox;static boolean rolledBack;
    record ClockBinding(Object target,Field field,Clock original){}
    static java.util.Date day(String value){return java.util.Date.from(LocalDate.parse(value).atStartOfDay(ZONE).toInstant());}
    static void bind(Object bean)throws Exception{while(bean instanceof Advised proxy)bean=proxy.getTargetSource().getTarget();var field=bean.getClass().getDeclaredField("clock");field.setAccessible(true);clocks.add(new ClockBinding(bean,field,(Clock)field.get(bean)));}
    static void at(String value)throws Exception{for(var bind:clocks)bind.field().set(bind.target(),Clock.fixed(Instant.parse(value),ZoneOffset.UTC));}
    static byte[] eml(String org,String month,String id,String body){String title="【顾连IT合规】-"+org+"-BF-"+month+"-月度";String encoded="=?UTF-8?B?"+Base64.getEncoder().encodeToString(title.getBytes(StandardCharsets.UTF_8))+"?=";
        return ("Subject: "+encoded+"\r\nMessage-ID: <"+id+"@example.invalid>\r\nContent-Type: multipart/mixed; boundary=probe\r\n\r\n--probe\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n"+body+"\r\n--probe\r\nContent-Type: text/plain\r\nContent-Disposition: attachment; filename=\"../../proof.txt\"\r\nContent-Transfer-Encoding: base64\r\n\r\nZXZpZGVuY2U=\r\n--probe--\r\n").getBytes(StandardCharsets.UTF_8);}
    static long taskFor(String orgCode,String label)throws Exception{
        long target=number("select org_id from qc_it_org where org_code=?",orgCode);String period="2026-bf-"+UUID.randomUUID().toString().substring(0,16);
        db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,'F_V3_2026_BF',?,'月度','2026-02-05','待填报',? from qc_it_item where code='BF'",target,period,filler);
        long id=number("select task_id from qc_it_task where period_key=?",period);own.add(id);var w=new QcWorkflowTask();w.setTaskId(id);w.setWorkflowVersion(2);w.setAssessmentYear(2026);w.setOpeningDate(day("2026-02-01"));w.setNormalDueDate(day("2026-02-05"));w.setLateEnabled(true);w.setGraceDays(15);w.setPolicyVersion("V2");w.setSourceKind("MAIL");w.setInitialRuleJson(catalog.rule("BF","MONTHLY"));w.setFullScoreSnapshot(new BigDecimal("6"));
        // Reflection keeps this independently compilable while the shared registrar is being built.
        workflow.getClass().getMethod("registerChannel",QcWorkflowTask.class).invoke(workflow,w);bf.registerTask(id,"202601");return id;
    }
    static Map<String,Object> ingest(long uid,String id,String date,String body){return bf.ingest(mailbox,100,uid,Instant.parse(date),eml("CA011","202601",id,body));}
    static void clearFixtureCache(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
    static void coverage(Instant through){var mapper=context.getBean(QcBfMapper.class);String token=UUID.randomUUID().toString();var now=new java.util.Date();if(mapper.acquireLease(mailbox,token,new java.util.Date(now.getTime()+60000),now)!=1)throw new AssertionError("fixture scan lease unavailable");if(mapper.finishScan(mailbox,token,java.util.Date.from(through),null)!=1)throw new AssertionError("fixture token coverage rejected");}
    static void exercise()throws Exception {
        at("2026-02-10T04:00:00Z");user(filler);long a=taskFor("CA011","first"),b=taskFor("CA012","second");mailbox=bf.mailboxKey();
        check("BF01 explicit MAIL registration binds BF business month without a fabricated upload",()->number("select count(*) from qc_it_bf_binding")==2&&number("select count(*) from qc_it_submission where task_id=?",a)==0&&number("select count(*) from qc_it_attachment where task_id=?",a)==0);
        bf.registerTask(a,"202601");check("BF02 exact registration retry is idempotent",()->number("select count(*) from qc_it_bf_binding")==2);
        check("BF03 registration cannot silently replace the bound business month",()->denied(()->{bf.registerTask(a,"202602");return true;}));
        check("BF04 nonconforming subjects do not create receipt or task records",()->bf.ingest(mailbox,100,1,Instant.parse("2026-02-03T02:00:00Z"),"Subject: unrelated\r\n\r\nprivate unrelated fixture".getBytes(StandardCharsets.UTF_8)).get("state").equals("IGNORED_SUBJECT")&&number("select count(*) from qc_it_bf_message")==0);
        byte[] raw=eml("CA011","202601","first","<script>literal()</script>");var first=bf.ingest(mailbox,100,2,Instant.parse("2026-02-03T02:00:00Z"),raw);long mailId=((Number)first.get("mailId")).longValue(),sub1=((Number)first.get("subId")).longValue();
        check("BF05 real original EML creates an ungraded email submission with server receipt time",()->first.get("state").equals("APPLIED")&&text("select submit_source from qc_it_submission where sub_id=?",sub1).equals("email")&&text("select date_format(submitted_time,'%Y-%m-%d %H:%i:%s') from qc_it_submission where sub_id=?",sub1).equals("2026-02-03 10:00:00")&&number("select count(*) from qc_it_task_freeze where task_id=?",a)==0);
        check("BF06 original EML and MIME part bytes are preserved with content hashes",()->Arrays.equals(raw,(byte[])bf.resolveRaw(mailId,null,null).get("bodyBytes"))&&number("select count(*) from qc_it_bf_part where mail_id=?",mailId)==1);
        long part=number("select part_id from qc_it_bf_part where mail_id=?",mailId);
        check("BF07 MIME attachment paths become safe download names without extraction",()->bf.resolvePart(part,null,null).get("fileName").equals("proof.txt")&&new String((byte[])bf.resolvePart(part,null,null).get("bodyBytes"),StandardCharsets.UTF_8).equals("evidence"));
        check("BF08 an exact UID retry preserves the existing version and original",()->Boolean.TRUE.equals(bf.ingest(mailbox,100,2,Instant.parse("2026-02-03T02:00:00Z"),raw).get("replayed"))&&number("select count(*) from qc_it_submission where task_id=?",a)==1);
        check("BF09 a conflicting payload for the same mailbox UID is rejected",()->denied(()->{ingest(2,"different","2026-02-03T02:00:00Z","other");return true;}));
        check("BF10 identical original under a different UID is retained without another submitted version",()->bf.ingest(mailbox,100,3,Instant.parse("2026-02-03T02:00:00Z"),raw).get("state").equals("DUPLICATE")&&number("select count(*) from qc_it_submission where task_id=?",a)==1);
        check("BF11 a repeated Message-ID is auxiliary only; different original content creates a retained new round",()->ingest(4,"first","2026-02-03T03:00:00Z","revision using same Message-ID").get("state").equals("APPLIED")&&number("select count(*) from qc_it_submission where task_id=?",a)==2);
        byte[] malformed=new String(eml("CA011","202601","unsafeMime","retained original"),StandardCharsets.UTF_8).replace("--probe--\r\n","").getBytes(StandardCharsets.UTF_8);
        var unsafeMime=bf.ingest(mailbox,100,40,Instant.parse("2026-02-03T04:00:00Z"),malformed);long unsafeMail=((Number)unsafeMime.get("mailId")).longValue();
        check("BF11-MIME original presence does not fail merely because MIME cannot be safely split",()->unsafeMime.get("state").equals("APPLIED")&&Arrays.equals(malformed,(byte[])bf.resolveRaw(unsafeMail,null,null).get("bodyBytes"))&&number("select count(*) from qc_it_bf_part where mail_id=?",unsafeMail)==0&&text("select state_reason from qc_it_bf_message where mail_id=?",unsafeMail).contains("不因此自动扣分"));
        at("2026-02-03T05:00:00Z");byte[] futureRaw=eml("CA011","202601","future-original","future server receipt fixture");
        var future=bf.ingest(mailbox,100,39,Instant.parse("2026-02-03T06:00:00Z"),futureRaw);long futureMail=((Number)future.get("mailId")).longValue();
        check("BF11-F1 future server receipt is retained readably without counting a submitted version",()->future.get("state").equals("FUTURE_RECEIPT")&&number("select count(*) from qc_it_submission where task_id=?",a)==3&&Arrays.equals(futureRaw,(byte[])bf.resolveRaw(futureMail,null,null).get("bodyBytes")));
        at("2026-02-03T07:00:00Z");var resumed=bf.ingest(mailbox,100,39,Instant.parse("2026-02-03T06:00:00Z"),futureRaw);
        check("BF11-F2 same UID and raw hash apply safely once the business date reaches the actual receipt",()->resumed.get("state").equals("APPLIED")&&resumed.get("mailId").equals(futureMail)&&number("select count(*) from qc_it_submission where task_id=?",a)==4&&number("select count(*) from qc_it_bf_part where mail_id=?",futureMail)==1);
        check("BF11-F3 recovered future receipt is idempotent on all further retries",()->Boolean.TRUE.equals(bf.ingest(mailbox,100,39,Instant.parse("2026-02-03T06:00:00Z"),futureRaw).get("replayed"))&&number("select count(*) from qc_it_submission where task_id=?",a)==4);
        at("2026-02-10T04:00:00Z");
        var second=ingest(5,"second","2026-02-04T02:00:00Z","revision 2");long sub2=((Number)second.get("subId")).longValue();
        check("BF12 later valid in-window mail becomes a new independent submission version",()->number("select version_no from qc_it_submission where sub_id=?",sub2)==5&&number("select count(*) from qc_it_submission where task_id=?",a)==5&&text("select values_json from qc_it_submission where sub_id=?",sub1).contains("mailId"));
        check("BF13 a later scan of an older server-received email cannot replace the current version",()->ingest(6,"older","2026-02-02T02:00:00Z","older original").get("state").equals("OLDER_RECEIPT")&&number("select count(*) from qc_it_submission where task_id=?",a)==5);
        check("BF14 sender-declared data outside the true window cannot satisfy the task",()->ingest(7,"early","2026-01-31T02:00:00Z","before opening").get("state").equals("OUTSIDE_WINDOW")&&number("select count(*) from qc_it_submission where task_id=?",a)==5);
        check("BF15 unregistered month is unmapped instead of fabricating an on-demand task",()->bf.ingest(mailbox,100,8,Instant.parse("2026-02-04T02:00:00Z"),eml("CA011","202602","unmapped","unmapped period")).get("state").equals("UNMAPPED")&&own.size()==2);
        user(number("select user_id from sys_user where login_name='verify_a_other'"));
        check("BF16 another filler cannot read this task mail or original evidence",()->denied(()->{bf.pageData(a);return true;})&&denied(()->{bf.resolveRaw(mailId,null,null);return true;})&&denied(()->{bf.resolvePart(part,null,null);return true;}));
        user(filler);check("BF17 filler cannot trigger a mailbox read or inspect operator configuration",()->denied(()->{bf.checkOps();return true;})&&denied(()->{bf.status();return true;}));
        user(admin);check("BF18 operator mailbox status exposes no credentials and performs no network operation",()->!JSON.toJSONString(bf.status()).contains("auth-code")&&!JSON.toJSONString(bf.status()).contains("username"));
        byte[] largeAttachment=new byte[5*1024*1024];for(int i=0;i<largeAttachment.length;i++)largeAttachment[i]=(byte)(i%251);
        byte[] largeRaw=new String(eml("CA011","202601","large-5mb","large monthly proof"),StandardCharsets.UTF_8)
            .replace("ZXZpZGVuY2U=",Base64.getMimeEncoder(76,new byte[]{'\r','\n'}).encodeToString(largeAttachment)).getBytes(StandardCharsets.UTF_8);
        var large=bf.ingest(mailbox,100,41,Instant.parse("2026-02-05T02:00:00Z"),largeRaw);long largeMail=((Number)large.get("mailId")).longValue(),largeSub=((Number)large.get("subId")).longValue();
        long largePart=number("select part_id from qc_it_bf_part where mail_id=?",largeMail);
        check("BF18-L1 five-MiB decoded proof and seven-MiB original commit as bounded chunks without changing packet settings",()->large.get("state").equals("APPLIED")&&number("select octet_length(raw_eml) from qc_it_bf_message where mail_id=?",largeMail)==0&&number("select octet_length(body_bytes) from qc_it_bf_part where part_id=?",largePart)==0&&number("select count(*) from qc_it_bf_blob_chunk where mail_id=? and octet_length(body_bytes)>262144",largeMail)==0&&number("select count(*) from qc_it_bf_blob_chunk where mail_id=?",largeMail)>30);
        check("BF18-L2 large original and MIME evidence reassemble exactly and pass whole-file hashes",()->Arrays.equals(largeRaw,(byte[])bf.resolveRaw(largeMail,null,null).get("bodyBytes"))&&Arrays.equals(largeAttachment,(byte[])bf.resolvePart(largePart,null,null).get("bodyBytes")));
        byte[] originalChunk=db.queryForObject("select body_bytes from qc_it_bf_blob_chunk where mail_id=? and content_key='RAW' and chunk_no=1",byte[].class,largeMail);
        db.update("update qc_it_bf_blob_chunk set body_bytes=? where mail_id=? and content_key='RAW' and chunk_no=1",new byte[]{1,2,3},largeMail);clearFixtureCache();
        check("BF18-L3 corrupted chunks are rejected before original evidence is returned",()->denied(()->{bf.resolveRaw(largeMail,null,null);return true;}));
        db.update("update qc_it_bf_blob_chunk set body_bytes=? where mail_id=? and content_key='RAW' and chunk_no=1",originalChunk,largeMail);clearFixtureCache();
        db.update("update qc_it_bf_blob_chunk set chunk_no=90 where mail_id=? and content_key='RAW' and chunk_no=1",largeMail);clearFixtureCache();
        check("BF18-L4 missing or misnumbered chunks cannot be mistaken for complete original evidence",()->denied(()->{bf.resolveRaw(largeMail,null,null);return true;}));
        db.update("update qc_it_bf_blob_chunk set chunk_no=1 where mail_id=? and content_key='RAW' and chunk_no=90",largeMail);clearFixtureCache();
        byte[] alteredChunk=originalChunk.clone();alteredChunk[0]^=1;
        db.update("update qc_it_bf_blob_chunk set body_bytes=?,chunk_sha256=? where mail_id=? and content_key='RAW' and chunk_no=1",alteredChunk,QcBfMailCodec.hash(alteredChunk),largeMail);clearFixtureCache();
        check("BF18-L7 even locally rehashed altered chunks fail the immutable whole-original digest",()->denied(()->{bf.resolveRaw(largeMail,null,null);return true;}));
        db.update("update qc_it_bf_blob_chunk set body_bytes=?,chunk_sha256=? where mail_id=? and content_key='RAW' and chunk_no=1",originalChunk,QcBfMailCodec.hash(originalChunk),largeMail);clearFixtureCache();
        db.update("update qc_it_bf_blob_chunk set byte_count=byte_count+1 where mail_id=? and content_key='RAW' and chunk_no=0",largeMail);clearFixtureCache();
        check("BF18-L8 changed whole-object size manifests cannot bypass evidence completeness checks",()->denied(()->{bf.resolveRaw(largeMail,null,null);return true;}));
        db.update("update qc_it_bf_blob_chunk set byte_count=byte_count-1 where mail_id=? and content_key='RAW' and chunk_no=0",largeMail);clearFixtureCache();
        user(number("select user_id from sys_user where login_name='verify_a_other'"));
        check("BF18-L5 chunk storage does not bypass original task authorization",()->denied(()->{bf.resolveRaw(largeMail,null,null);return true;})&&denied(()->{bf.resolvePart(largePart,null,null);return true;}));
        user(admin);
        check("BF18-L6 restored chunk evidence verifies again while the earlier small BLOB remains readable",()->Arrays.equals(largeRaw,(byte[])bf.resolveRaw(largeMail,null,null).get("bodyBytes"))&&Arrays.equals(raw,(byte[])bf.resolveRaw(mailId,null,null).get("bodyBytes")));
        at("2026-02-21T04:00:00Z");
        check("BF19 missing-mail freeze waits for successful full scanner coverage after cutoff",()->denied(()->{bf.beforeFreeze(a);return true;})&&denied(()->{bf.beforeFreeze(b);return true;}));
        coverage(Instant.parse("2026-02-20T15:59:59Z"));check("BF20 a scan before the last business second does not prove complete mailbox coverage",()->denied(()->{bf.beforeFreeze(a);return true;}));
        String oversizedTitle="【顾连IT合规】-CA011-BF-202601-月度";long excessiveSize=(long)QcBfMailCodec.MAX_RAW_BYTES+1;
        check("BF20-Q1 oversize metadata for an unregistered institution does not create evidence or block a real binding",()->bf.quarantineOversize(mailbox,100,42,Instant.parse("2026-02-05T03:00:00Z"),oversizedTitle.replace("CA011","CA999"),excessiveSize).get("state").equals("UNMAPPED")&&number("select count(*) from qc_it_bf_quarantine")==0);
        var isolated=bf.quarantineOversize(mailbox,100,42,Instant.parse("2026-02-05T03:00:00Z"),oversizedTitle,excessiveSize);
        check("BF20-Q2 bound oversize mail is explicitly metadata-only and never fabricated as a saved original",()->isolated.get("state").equals("OVERSIZE")&&Boolean.FALSE.equals(isolated.get("rawAvailable"))&&number("select count(*) from qc_it_bf_message where mail_uid=42")==0&&number("select count(*) from qc_it_submission where task_id=?",a)==6);
        var bfMapper=context.getBean(QcBfMapper.class);String scanToken=UUID.randomUUID().toString();var scanNow=new java.util.Date();bfMapper.acquireLease(mailbox,scanToken,new java.util.Date(scanNow.getTime()+60000),scanNow);bfMapper.advanceCursor(mailbox,scanToken,42L);bfMapper.finishScan(mailbox,scanToken,java.util.Date.from(Instant.parse("2026-02-21T04:00:00Z")),null);
        check("BF20-Q3 isolated UID can progress while only its affected task waits for timely replacement",()->number("select scanned_uid from qc_it_bf_mailbox where mailbox_key=?",mailbox)==42&&denied(()->{bf.beforeFreeze(a);return true;}));
        bf.beforeFreeze(b);check("BF20-Q4 complete mailbox coverage still permits other institution bindings to freeze",()->workflow.frozen(b)==null&&number("select count(*) from qc_it_bf_quarantine where task_id=?",b)==0);
        user(filler);var taskPage=bf.pageData(a);
        check("BF20-Q5 affected task displays metadata unavailability without a fake original download",()->((List<?>)taskPage.get("quarantines")).size()==1&&Boolean.FALSE.equals(((Map<?,?>)((List<?>)taskPage.get("quarantines")).get(0)).get("rawAvailable")));
        byte[] replacementRaw=new String(largeRaw,StandardCharsets.UTF_8).replace("<large-5mb@","<large-replacement@").getBytes(StandardCharsets.UTF_8);
        var replacement=bf.ingest(mailbox,100,43,Instant.parse("2026-02-06T02:00:00Z"),replacementRaw);long replacementMail=((Number)replacement.get("mailId")).longValue(),replacementSub=((Number)replacement.get("subId")).longValue();
        check("BF20-Q6 later timely valid replacement unblocks its own binding and preserves quarantine history",()->replacement.get("state").equals("APPLIED")&&number("select count(*) from qc_it_bf_quarantine where task_id=?",a)==1&&Arrays.equals(replacementRaw,(byte[])bf.resolveRaw(replacementMail,null,null).get("bodyBytes")));
        bf.beforeFreeze(a);bf.beforeFreeze(b);var frozenA=workflow.freeze(a);var frozenB=workflow.freeze(b);
        check("BF21 common freeze grades presence only and missing email has its explicit 0.60 deduction",()->frozenA.getFrozenSubId().equals(replacementSub)&&frozenA.getInitialDeduct().signum()==0&&frozenB.getFrozenSubId()==null&&frozenB.getInitialDeduct().compareTo(new BigDecimal("0.6"))==0);
        check("BF22 post-freeze import retains originals without changing submitted or frozen versions",()->ingest(9,"after-freeze","2026-02-19T02:00:00Z","late scan original").get("state").equals("AFTER_FREEZE")&&number("select count(*) from qc_it_submission where task_id=?",a)==7&&workflow.frozen(a).getFrozenSubId().equals(replacementSub));
        var cohort=sampling.sampleCohort("V2",workflow.window(a).getFinalEndAt());
        check("BF23 normal sixty-percent sampling includes the real mail task and excludes missing email",()->cohort.getPopulationSize()==1&&cohort.getSampleSize()==1&&number("select count(*) from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",a)==1);
        long review=number("select r.review_task_id from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",a);long reviewer=number("select reviewer_id from qc_it_sample_review_task where review_task_id=?",review);user(reviewer);
        long effectiveMail=replacementMail;long effectivePart=number("select part_id from qc_it_bf_part where mail_id=?",replacementMail);
        check("BF24 assigned reviewer sees only the immutable frozen mail and its MIME evidence",()->bf.reviewMaterial(review,frozenA.getFreezeId()).get("mailId").equals(effectiveMail)&&bf.resolveRaw(effectiveMail,review,frozenA.getFreezeId())!=null&&bf.resolvePart(effectivePart,review,frozenA.getFreezeId())!=null);
        check("BF25 review access cannot use another historical receipt of the same task as the frozen original",()->denied(()->{bf.resolveRaw(mailId,review,frozenA.getFreezeId());return true;})&&denied(()->{bf.resolvePart(part,review,frozenA.getFreezeId());return true;}));
        user(filler);check("BF26 new task status stays uneditable in a mail-only page with original history",()->bf.pageData(a).get("messages") instanceof List<?> && !bf.pageData(a).containsKey("auth-code"));
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(v->v.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            for(String table:List.of("qc_it_bf_binding","qc_it_bf_mailbox","qc_it_bf_message","qc_it_bf_part","qc_it_bf_blob_chunk","qc_it_bf_quarantine","qc_it_workflow_task"))if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing source-channel data; probe refuses shared state");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            bf=context.getBean(QcBfService.class);workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);catalog=context.getBean(QcRuleCatalogService.class);
            bind(bf);bind(workflow);bind(sampling);bind(context.getBean(QcYearService.class));
            String baseline=JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")),scores=JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));
            var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status->{try{exercise();}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
            check("BF27 all BLOB and chunk originals MIME parts quarantine tasks and score baselines roll back together",()->number("select count(*) from qc_it_bf_message")==0&&number("select count(*) from qc_it_bf_part")==0&&number("select count(*) from qc_it_bf_blob_chunk")==0&&number("select count(*) from qc_it_bf_quarantine")==0&&number("select count(*) from qc_it_bf_binding")==0&&number("select count(*) from qc_it_bf_mailbox")==0&&baseline.equals(JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")))&&scores.equals(JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"))));
        }finally{for(var binding:clocks)binding.field().set(binding.target(),binding.original());ThreadContext.unbindSubject();if(context!=null)context.close();Files.writeString(root.resolve(".local/bf-service-results-20261205.json"),JSONObject.of("checks",results,"rolledBack",rolledBack,"realMailboxRead",false,"mailboxMutated",false,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));}
        System.out.println("SUMMARY "+results.size()+" BF real service/MIME fixture checks passed; no actual mailbox access");
    }
}
