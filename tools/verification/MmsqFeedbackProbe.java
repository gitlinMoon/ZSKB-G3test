import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.math.BigDecimal;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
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
import com.ca.report.it.domain.QcAttachment;
import com.ca.report.it.service.*;

/** Real MMSQ submit/score/history regression. All SQL fixtures roll back; own PNG uploads are removed. */
public class MmsqFeedbackProbe extends SubmissionVersionProbe {
    static final List<Path> createdFiles=new ArrayList<>();
    static final List<Long> taskIds=new ArrayList<>();
    static final List<Long> attachmentIds=new ArrayList<>();
    static final List<String> booleanKeys=List.of("chk_len","chk_case","chk_first","chk_valid","chk_lock","chk_idle","chk_log","chk_p_len","chk_p_valid","chk_p_hist");
    static long screenshot(long taskId)throws Exception {
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",bytes);
        byte[] payload=bytes.toByteArray();
        MultipartFile file=new MultipartFile() {
            public String getName(){return "file";}
            public String getOriginalFilename(){return "mmsq-feedback-probe.png";}
            public String getContentType(){return "image/png";}
            public boolean isEmpty(){return false;}
            public long getSize(){return payload.length;}
            public byte[] getBytes(){return payload;}
            public InputStream getInputStream(){return new ByteArrayInputStream(payload);}
            public void transferTo(File dest)throws IOException{Files.write(dest.toPath(),payload);}
        };
        QcAttachment att=context.getBean(QcAttachmentService.class).upload(file,"shots",taskId);
        Path base=Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        if(!att.getFilePath().startsWith("/profile/"))throw new IllegalStateException("Unexpected upload path");
        Path physical=base.resolve(att.getFilePath().substring("/profile/".length())).normalize();
        if(!physical.startsWith(base))throw new IllegalStateException("Fixture outside upload profile");
        createdFiles.add(physical);attachmentIds.add(att.getAttId());return att.getAttId();
    }
    static JSONObject values(long att) {
        var v=new JSONObject();for(String key:booleanKeys)v.put(key,true);v.put("shots",JSONArray.of(att));return v;
    }
    static long newTask(String label){long id=task(label,20,"MMSQ");taskIds.add(id);return id;}
    static long submitValues(long taskId,JSONObject values){return ((Number)submissions.submit(taskId,values.toJSONString(),key(),revision(taskId)).get("subId")).longValue();}
    static String scoreJson(){return text("select deduct_json from qc_it_score_detail where org_id=? and item_id=(select item_id from qc_it_item where code='MMSQ') and year=2026",org);}
    static BigDecimal finalScore(){return db.queryForObject("select final_score from qc_it_score_detail where org_id=? and item_id=(select item_id from qc_it_item where code='MMSQ') and year=2026",BigDecimal.class,org);}
    static boolean rejectedWithoutVersion(long taskId,JSONObject v)throws Exception {
        long count=number("select count(*) from qc_it_submission where task_id=?",taskId),revision=revision(taskId);
        return denied(()->{submitValues(taskId,v);return true;})&&count==number("select count(*) from qc_it_submission where task_id=?",taskId)&&revision==revision(taskId);
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        boolean cleaned=false;
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            submissions=context.getBean(IQcSubmissionService.class);scoring=context.getBean(IQcScoringService.class);
            String beforeScore=scoreJson();BigDecimal beforeFinal=finalScore();
            user(filler);
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try {
                long t=newTask("mmsq-feedback"),att=screenshot(t);var valid=values(att);
                var missing=values(att);missing.remove("chk_len");
                check("MF01 unanswered required boolean rejected without creating material",()->rejectedWithoutVersion(t,missing));
                var nul=values(att);nul.put("chk_len",null);
                check("MF02 explicit null boolean rejected without changing revision",()->rejectedWithoutVersion(t,nul));
                var text=values(att);text.put("chk_len","false");
                check("MF03 string false rejected; booleans cannot bypass scoring",()->rejectedWithoutVersion(t,text));
                valid.put("chk_log",false);valid.put("chk_p_hist",false);long first=submitValues(t,valid);
                check("MF04 false is a valid answer and auto-scored",()->"自动计分".equals(text("select status from qc_it_submission where sub_id=?",first))&&"已计分".equals(text("select status from qc_it_task where task_id=?",t)));
                check("MF05 ordinary no deducts 0.50 and privileged no deducts 0.25",()->{
                    var period=text("select period_key from qc_it_task where task_id=?",t);var d=deductions(t);
                    return d.stream().map(x->(JSONObject)x).filter(x->period.equals(x.getString("period"))&&x.getString("reason").contains("chk_log")).anyMatch(x->x.getBigDecimal("points").compareTo(new BigDecimal("0.50"))==0)
                        &&d.stream().map(x->(JSONObject)x).filter(x->period.equals(x.getString("period"))&&x.getString("reason").contains("chk_p_hist")).anyMatch(x->x.getBigDecimal("points").compareTo(new BigDecimal("0.25"))==0)
                        &&points(t,"submit").compareTo(new BigDecimal("0.75"))==0;
                });
                check("MF06 service retains Boolean false and true in saved values",()->{
                    var saved=JSON.parseObject(text("select values_json from qc_it_submission where sub_id=?",first));
                    return Boolean.FALSE.equals(saved.get("chk_log"))&&Boolean.TRUE.equals(saved.get("chk_len"));
                });
                long clearTask=newTask("mmsq-all-yes"),clearAtt=screenshot(clearTask);long clearSub=submitValues(clearTask,values(clearAtt));
                check("MF07 all yes scores without this period deductions",()->"自动计分".equals(text("select status from qc_it_submission where sub_id=?",clearSub))&&points(clearTask,null).signum()==0&&points(t,"submit").compareTo(new BigDecimal("0.75"))==0);
                String priorScore=scoreJson();BigDecimal priorFinal=finalScore();
                var unsupported=values(att);unsupported.put("chk_log",false);unsupported.put("nsup","测试夹具：不支持项已立项商议，需人工核验");long pending=submitValues(t,unsupported);
                check("MF08 no plus explanation enters review instead of immediate replacement",()->"待复核".equals(text("select status from qc_it_submission where sub_id=?",pending))&&"待复核".equals(text("select status from qc_it_task where task_id=?",t)));
                check("MF09 pending replacement preserves previous effective deduction and score",()->priorScore.equals(scoreJson())&&priorFinal.compareTo(finalScore())==0&&points(t,"submit").compareTo(new BigDecimal("0.75"))==0);
                check("MF10 historical false and true values remain readable after resubmission",()->{
                    var historic=JSON.parseObject(String.valueOf(submissions.getFillData(t,first,false).get("valuesJson")));
                    var current=JSON.parseObject(String.valueOf(submissions.getFillData(t,pending,false).get("valuesJson")));
                    return Boolean.FALSE.equals(historic.get("chk_log"))&&Boolean.FALSE.equals(historic.get("chk_p_hist"))&&Boolean.TRUE.equals(historic.get("chk_len"))
                        &&Boolean.FALSE.equals(current.get("chk_log"))&&Boolean.TRUE.equals(current.get("chk_p_hist"))&&submissions.history(t).size()==2;
                });
                check("MF11 submissions retain their own valid screenshot references",()->number("select count(*) from qc_it_submission_attachment where sub_id=? and att_id=? and field_key='shots'",first,att)==1&&number("select count(*) from qc_it_submission_attachment where sub_id=? and att_id=? and field_key='shots'",pending,att)==1&&number("select biz_id from qc_it_attachment where att_id=?",att)==first);
            }catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();}});
            check("MF12 all own task attachment and submission fixtures rolled back",()->{
                for(long t:taskIds)if(number("select count(*) from qc_it_task where task_id=?",t)!=0||number("select count(*) from qc_it_submission where task_id=?",t)!=0)return false;
                for(long a:attachmentIds)if(number("select count(*) from qc_it_attachment where att_id=?",a)!=0||number("select count(*) from qc_it_submission_attachment where att_id=?",a)!=0)return false;
                return Objects.equals(beforeScore,scoreJson())&&beforeFinal.compareTo(finalScore())==0;
            });
        } finally {
            try {for(Path path:createdFiles)Files.deleteIfExists(path);cleaned=createdFiles.stream().noneMatch(Files::exists);}
            finally {
                Files.writeString(root.resolve(".local/mmsq-feedback-results-20261203.json"),JSON.toJSONString(Map.of("checks",results,"own_physical_uploads_removed",cleaned,"scope","real service/database; outer rollback; no browser; only self-created files removed"),JSONWriter.Feature.PrettyFormat));
                ThreadContext.unbindSubject();if(context!=null)context.close();
            }
        }
        if(!cleaned)throw new AssertionError("Physical fixture cleanup failed");
        System.out.println("SUMMARY "+results.size()+" MMSQ checks passed; fixtures rolled back and uploads removed");
    }
}
