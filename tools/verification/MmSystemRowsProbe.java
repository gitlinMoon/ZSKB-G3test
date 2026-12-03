import java.nio.file.*;
import java.io.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.config.RuoYiConfig;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;

/** MM rows and legacy-view regression. Existing automatic score rules remain out of scope.
 * Only self-created tasks/materials/uploads are used; SQL rolls back and own physical files are removed. */
public class MmSystemRowsProbe extends SubmissionVersionProbe {
    static final List<Path> createdFiles=new ArrayList<>();
    static final List<Long> taskIds=new ArrayList<>(),attachmentIds=new ArrayList<>();
    static long newTask(String label) {
        long id=task(label,20,"MM");taskIds.add(id);
        db.update("update qc_it_task set batch='普通批' where task_id=?",id);
        return id;
    }
    static long evidence(long taskId)throws Exception {
        byte[] payload="MM system/date rows regression evidence".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        MultipartFile file=new MultipartFile() {
            public String getName(){return "file";}
            public String getOriginalFilename(){return "mm-system-rows-probe.txt";}
            public String getContentType(){return "text/plain";}
            public boolean isEmpty(){return false;}
            public long getSize(){return payload.length;}
            public byte[] getBytes(){return payload;}
            public InputStream getInputStream(){return new ByteArrayInputStream(payload);}
            public void transferTo(File dest)throws IOException{Files.write(dest.toPath(),payload);}
        };
        QcAttachment att=context.getBean(QcAttachmentService.class).upload(file,"rec",taskId);
        Path base=Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        if(!att.getFilePath().startsWith("/profile/"))throw new IllegalStateException("Unexpected upload path");
        Path physical=base.resolve(att.getFilePath().substring("/profile/".length())).normalize();
        if(!physical.startsWith(base))throw new IllegalStateException("Fixture outside test upload profile");
        createdFiles.add(physical);attachmentIds.add(att.getAttId());return att.getAttId();
    }
    static JSONObject values(long att) {
        return JSONObject.of("batch_type","普通批","system_changes",JSONArray.of(JSONArray.of("手填系统甲","2026-11-30"),JSONArray.of("手填系统乙","2026-12-02")),"rec",JSONArray.of(att));
    }
    static long submitValues(long taskId,JSONObject values) {
        return ((Number)submissions.submit(taskId,values.toJSONString(),key(),revision(taskId)).get("subId")).longValue();
    }
    static boolean rejectedWithoutVersion(long taskId,JSONObject value)throws Exception {
        long count=number("select count(*) from qc_it_submission where task_id=?",taskId),beforeRevision=revision(taskId);
        return denied(()->{submitValues(taskId,value);return true;})&&count==number("select count(*) from qc_it_submission where task_id=?",taskId)&&beforeRevision==revision(taskId);
    }
    static JSONObject schema(Map<String,Object> data){return JSON.parseObject(String.valueOf(data.get("formJson")));}
    static JSONObject dataValues(Map<String,Object> data){return JSON.parseObject(String.valueOf(data.get("valuesJson")));}
    static JSONObject field(JSONObject schema,String key) {
        return schema.getJSONArray("fields").stream().map(x->(JSONObject)x).filter(x->key.equals(x.getString("key"))).findFirst().orElse(null);
    }
    static String scoreState() {
        return JSON.toJSONString(db.queryForList("select final_score,deduct_json from qc_it_score_detail where org_id=? and item_id=(select item_id from qc_it_item where code='MM') and year=2026",org));
    }
    static long legacyMaterial(long taskId,long att) {
        JSONObject oldSchema=JSONObject.of("fields",JSONArray.of(
            JSONObject.of("key","batch_type","label","批次类型","type","select","required",true,"options",JSONArray.of("普通批","特权批")),
            JSONObject.of("key","systems","label","更换系统","type","text","required",true),
            JSONObject.of("key","done_date","label","完成日期","type","date","required",true),
            JSONObject.of("key","rec","label","更换记录附件","type","file","required",true)
        ));
        JSONObject oldValues=JSONObject.of("batch_type","普通批","systems","旧系统甲、旧系统乙","done_date","2026-11-29","rec",JSONArray.of(att));
        QcSubmission sub=new QcSubmission();sub.setTaskId(taskId);sub.setVersionNo(1);sub.setFormVersion(1);
        sub.setRequestKey(key());sub.setRequestHash("0".repeat(64));sub.setFormSnapshotJson(oldSchema.toJSONString());
        long itemId=number("select item_id from qc_it_task where task_id=?",taskId);
        sub.setRuleSnapshotJson(JSON.toJSONString(context.getBean(QcItemMapper.class).selectItemById(itemId)));
        sub.setValuesJson(oldValues.toJSONString());sub.setStatus("自动计分");sub.setSubmitSource("pc");sub.setSubmittedBy(filler);
        context.getBean(QcSubmissionMapper.class).insertSubmission(sub);
        var attachments=context.getBean(QcAttachmentMapper.class);
        attachments.referenceAttachment(sub.getSubId(),att,"rec");attachments.linkAttachments("submission",sub.getSubId(),List.of(att));
        db.update("update qc_it_task set status='已计分' where task_id=?",taskId);
        return sub.getSubId();
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        boolean cleaned=false;
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            submissions=context.getBean(IQcSubmissionService.class);
            String beforeScore=scoreState(),beforeForm=text("select form_json from qc_it_form_def where form_id='F_MM'");long beforeFormVersion=number("select version from qc_it_form_def where form_id='F_MM'");
            user(filler);
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try {
                long taskId=newTask("mm-system-rows"),att=evidence(taskId);var valid=values(att);
                check("MR01 current MM schema has required system/date rows and preserves manual batch selection",()->{
                    var fj=schema(submissions.getFillData(taskId));var rows=field(fj,"system_changes");var batch=field(fj,"batch_type");
                    return rows!=null&&Boolean.TRUE.equals(rows.getBoolean("required"))&&"table".equals(rows.getString("type"))
                        &&rows.getJSONArray("columns").size()==2&&rows.getJSONArray("column_types").equals(JSONArray.of("text","date"))
                        &&field(fj,"systems")==null&&field(fj,"done_date")==null&&batch!=null&&"select".equals(batch.getString("type"));
                });
                var missing=values(att);missing.remove("system_changes");
                check("MR02 missing required rows rejected without new version",()->rejectedWithoutVersion(taskId,missing));
                var empty=values(att);empty.put("system_changes",new JSONArray());
                check("MR03 empty rows rejected without new version",()->rejectedWithoutVersion(taskId,empty));
                var partial=values(att);partial.put("system_changes",JSONArray.of(JSONArray.of("手填系统","")));
                check("MR04 incomplete row rejected without new version",()->rejectedWithoutVersion(taskId,partial));
                var blank=values(att);blank.put("system_changes",JSONArray.of(JSONArray.of("  ","2026-12-02")));
                check("MR05 blank system name rejected without new version",()->rejectedWithoutVersion(taskId,blank));
                var invalidDate=values(att);invalidDate.put("system_changes",JSONArray.of(JSONArray.of("手填系统","2026-02-30")));
                check("MR06 impossible date rejected without new version",()->rejectedWithoutVersion(taskId,invalidDate));
                var wrongFormat=values(att);wrongFormat.put("system_changes",JSONArray.of(JSONArray.of("手填系统","2026/12/02")));
                check("MR07 wrong date format rejected without new version",()->rejectedWithoutVersion(taskId,wrongFormat));
                var wrongShape=values(att);wrongShape.put("system_changes",JSONArray.of(JSONArray.of("手填系统")));
                check("MR08 wrong column count rejected without new version",()->rejectedWithoutVersion(taskId,wrongShape));
                var wrongType=values(att);wrongType.put("system_changes",JSONArray.of(JSONArray.of(123,"2026-12-02")));
                check("MR09 non-text system rejected without new version",()->rejectedWithoutVersion(taskId,wrongType));
                long first=submitValues(taskId,valid);
                check("MR10 different manually named systems and dates saved exactly",()->{
                    var saved=JSON.parseObject(text("select values_json from qc_it_submission where sub_id=?",first));
                    return valid.getJSONArray("system_changes").equals(saved.getJSONArray("system_changes"))&&"自动计分".equals(text("select status from qc_it_submission where sub_id=?",first));
                });
                check("MR11 new form snapshot and history preserve both date rows",()->{
                    var read=submissions.getFillData(taskId,first,false);var fj=schema(read);
                    return field(fj,"system_changes")!=null&&field(fj,"systems")==null&&valid.getJSONArray("system_changes").equals(dataValues(read).getJSONArray("system_changes"))
                        &&number("select form_version from qc_it_submission where sub_id=?",first)==beforeFormVersion;
                });
                var later=values(att);later.put("system_changes",JSONArray.of(JSONArray.of("自行填写的新系统","2027-01-02")));
                long second=submitValues(taskId,later);
                check("MR12 future or widely separated valid dates do not activate deferred anomaly review",()->"自动计分".equals(text("select status from qc_it_submission where sub_id=?",second))&&later.getJSONArray("system_changes").equals(dataValues(submissions.getFillData(taskId,second,false)).getJSONArray("system_changes")));
                check("MR13 resubmission keeps previous rows and remains one task batch",()->{
                    long item=number("select item_id from qc_it_task where task_id=?",taskId);String period=text("select period_key from qc_it_task where task_id=?",taskId);
                    long counted=context.getBean(QcSubmissionMapper.class).countYearBatches(org,item,period).stream().mapToLong(x->((Number)x.get("cnt")).longValue()).sum();
                    return submissions.history(taskId).size()==2&&counted==1&&valid.getJSONArray("system_changes").equals(dataValues(submissions.getFillData(taskId,first,false)).getJSONArray("system_changes"));
                });
                long legacyTask=newTask("mm-system-rows-legacy"),legacyAtt=evidence(legacyTask),legacy=legacyMaterial(legacyTask,legacyAtt);
                String oldJson=text("select values_json from qc_it_submission where sub_id=?",legacy),oldSnapshot=text("select form_snapshot_json from qc_it_submission where sub_id=?",legacy);
                check("MR14 legacy readonly material keeps original single-system-text and date schema",()->{
                    var read=submissions.getFillData(legacyTask,legacy,false);var fj=schema(read);var v=dataValues(read);
                    return field(fj,"systems")!=null&&field(fj,"done_date")!=null&&field(fj,"system_changes")==null&&"旧系统甲、旧系统乙".equals(v.getString("systems"))&&"2026-11-29".equals(v.getString("done_date"));
                });
                var edit=submissions.getFillData(legacyTask);var converted=dataValues(edit);
                check("MR15 legacy edit maps one original text value and date to one row without guessing names",()->converted.getJSONArray("system_changes").equals(JSONArray.of(JSONArray.of("旧系统甲、旧系统乙","2026-11-29")))&&!converted.containsKey("systems")&&!converted.containsKey("done_date")&&Boolean.TRUE.equals(edit.get("mmLegacyRows")));
                long migrated=submitValues(legacyTask,converted);
                check("MR16 resubmitted legacy material gets new snapshot without rewriting old version",()->{
                    var current=submissions.getFillData(legacyTask,migrated,false);
                    return oldJson.equals(text("select values_json from qc_it_submission where sub_id=?",legacy))&&oldSnapshot.equals(text("select form_snapshot_json from qc_it_submission where sub_id=?",legacy))
                        &&field(schema(current),"system_changes")!=null&&submissions.history(legacyTask).size()==2&&"自动计分".equals(text("select status from qc_it_submission where sub_id=?",migrated));
                });
                check("MR17 attachment references remain tied to each material version",()->number("select count(*) from qc_it_submission_attachment where sub_id in (?,?) and att_id=? and field_key='rec'",first,second,att)==2&&number("select biz_id from qc_it_attachment where att_id=?",att)==first&&number("select count(*) from qc_it_submission_attachment where sub_id in (?,?) and att_id=? and field_key='rec'",legacy,migrated,legacyAtt)==2&&number("select biz_id from qc_it_attachment where att_id=?",legacyAtt)==legacy);
            }catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();}});
            check("MR18 own fixtures rolled back and existing score/form unchanged",()->{
                for(long t:taskIds)if(number("select count(*) from qc_it_task where task_id=?",t)!=0||number("select count(*) from qc_it_submission where task_id=?",t)!=0)return false;
                for(long a:attachmentIds)if(number("select count(*) from qc_it_attachment where att_id=?",a)!=0||number("select count(*) from qc_it_submission_attachment where att_id=?",a)!=0)return false;
                return beforeScore.equals(scoreState())&&beforeForm.equals(text("select form_json from qc_it_form_def where form_id='F_MM'"))&&beforeFormVersion==number("select version from qc_it_form_def where form_id='F_MM'");
            });
        } finally {
            try {for(Path path:createdFiles)Files.deleteIfExists(path);cleaned=createdFiles.stream().noneMatch(Files::exists);}
            finally {
                Files.writeString(root.resolve(".local/mm-system-rows-results-20261203.json"),JSON.toJSONString(Map.of("checks",results,"own_physical_uploads_removed",cleaned,"scope","real service/database; outer rollback; no browser; score correctness and anomaly rules explicitly not tested"),JSONWriter.Feature.PrettyFormat));
                ThreadContext.unbindSubject();if(context!=null)context.close();
            }
        }
        if(!cleaned)throw new AssertionError("Physical fixture cleanup failed");
        System.out.println("SUMMARY "+results.size()+" MM row checks passed; fixtures rolled back and uploads removed");
    }
}
