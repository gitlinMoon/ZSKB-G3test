import java.nio.file.*;
import java.util.*;
import java.math.BigDecimal;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;

/** Actual corrections and score projection, all mutation fixtures roll back. */
public class ReviewCorrectionProbe extends SubmissionVersionProbe {
    static long auto(String label,int days){
        long t=task(label,days,"RQJS");
        db.update("insert into qc_it_submission(task_id,form_version,values_json,status,submitted_by,submit_source,version_no) values(?,1,?,'自动计分',?,'web',1)",t,"{\"rqjs_major\":true}",filler);
        long s=number("select sub_id from qc_it_submission where task_id=?",t);
        var task=context.getBean(QcTaskMapper.class).selectTaskById(t);
        var sub=context.getBean(QcSubmissionMapper.class).selectSubmissionById(s);
        scoring.scoreOnSubmit(task,sub);db.update("update qc_it_task set status='已计分' where task_id=?",t);return s;
    }
    static long taskFor(long sub){return number("select task_id from qc_it_submission where sub_id=?",sub);}
    static void correct(long sub,String amount,String reason,long revision,String key,boolean returning){
        reviews.correct(sub,new BigDecimal(amount).signum()==0?"通过":"扣分",new BigDecimal(amount),"更正后扣分",null,returning,returning?"材料需补全":null,returning?"补充完整证明":null,reason,revision,key);
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try{
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong DB");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            reviews=context.getBean(IQcReviewService.class);scoring=context.getBean(IQcScoringService.class);user(admin);
            long beforeTasks=number("select count(*) from qc_it_task"),beforeReviews=number("select count(*) from qc_it_review"),beforeMessages=number("select count(*) from qc_it_task_message");
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try{
                long a=auto("correct-auto",20),t=taskFor(a),rev=revision(t);
                check("C01 automatic result remains final with no new pending review task",()->points(t,"submit").compareTo(new BigDecimal("0.4"))==0&&Boolean.TRUE.equals(reviews.getReviewMaterial(a).get("canCorrect"))&&Boolean.FALSE.equals(reviews.getReviewMaterial(a).get("canReview")));
                user(filler);check("C02 filler cannot correct scores",()->denied(()->{correct(a,"0.25","误判",rev,key(),false);return true;}));user(admin);
                check("C03 reason and revision required",()->denied(()->{correct(a,"0.25"," ",rev,key(),false);return true;})&&denied(()->{correct(a,"0.25","误判",rev+10,key(),false);return true;}));
                String request=key();correct(a,"0.25","自动结果需调整",rev,request,false);
                check("C04 correction replaces automatic deduction rather than adding",()->points(t,"submit").signum()==0&&points(t,"review").compareTo(new BigDecimal("0.25"))==0&&"复核扣分".equals(text("select status from qc_it_submission where sub_id=?",a)));
                var snapshot=JSON.parseObject(text("select before_result_json from qc_it_review where sub_id=?",a));
                check("C05 original automatic facts stored before replacement",()->"自动计分".equals(snapshot.getString("submissionStatus"))&&snapshot.getJSONArray("periodDeductions").toJSONString().contains("0.4")&&snapshot.getLong("rowRevision")==rev);
                correct(a,"0.25","自动结果需调整",rev,request,false);
                check("C06 identical correction retry is idempotent despite stale revision",()->number("select count(*) from qc_it_review where sub_id=?",a)==1&&revision(t)==rev+1);
                check("C07 reused request with changed content refused",()->denied(()->{correct(a,"0.50","自动结果需调整",rev,request,false);return true;}));
                check("C08 stale independent correction refused",()->denied(()->{correct(a,"0.50","另一次调整",rev,key(),false);return true;}));
                correct(a,"0","改为通过",revision(t),key(),false);
                check("C09 human verdict can also be corrected with all prior reviews retained",()->points(t,null).signum()==0&&number("select count(*) from qc_it_review where sub_id=?",a)==2&&"复核通过".equals(text("select status from qc_it_submission where sub_id=?",a)));
                check("C10 ordinary confirm still refuses duplicate finalized adjudication",()->denied(()->{reviews.confirm(a,"通过",null,null,null);return true;}));
                long late=auto("correct-late",-1),lateTask=taskFor(late);
                check("C11 after deadline correction cannot return or reopen",()->denied(()->{correct(late,"0.25","逾期检查",revision(lateTask),key(),true);return true;})&&number("select count(*) from qc_it_review where sub_id=?",late)==0);
                correct(late,"0.25","仅更正得分",revision(lateTask),key(),false);
                check("C12 score-only correction allowed after item deadline",()->points(lateTask,"review").compareTo(new BigDecimal("0.25"))==0&&Boolean.FALSE.equals(reviews.getReviewMaterial(late).get("canReturn")));
                long ret=auto("correct-return",20),retTask=taskFor(ret);correct(ret,"0.25","需要材料补正",revision(retTask),key(),true);
                check("C13 correction may return before deadline with immutable reminder",()->"待重报".equals(text("select status from qc_it_task where task_id=?",retTask))&&number("select count(*) from qc_it_task_message where sub_id=?",ret)==1);
                correct(ret,"0","撤销误打回",revision(retTask),key(),false);
                check("C14 correction cancelling return updates tracking without deleting event",()->context.getBean(QcTaskMessageService.class).selectMessages(false,false).stream().filter(m->((Number)m.get("subId")).longValue()==ret).allMatch(m->"本轮结果已更正，补正要求已取消".equals(m.get("progress"))&&Boolean.FALSE.equals(m.get("canSubmit"))));
                db.update("insert into qc_it_submission(task_id,form_version,values_json,status,submitted_by,submit_source,version_no) values(?,1,'{}','待复核',?,'web',2)",retTask,filler);db.update("update qc_it_task set status='待复核',row_revision=row_revision+1 where task_id=?",retTask);
                check("C15 superseded material cannot be corrected",()->denied(()->{correct(ret,"0.25","旧轮更正",revision(retTask),key(),false);return true;}));
                check("C16 pending current material must use ordinary review",()->denied(()->{long pending=number("select sub_id from qc_it_submission where task_id=? and version_no=2",retTask);correct(pending,"0.25","待审更正",revision(retTask),key(),false);return true;}));
                check("C17 correction history exposed with original snapshot and reason",()->context.getBean(IQcSubmissionService.class).getFillData(t,a,false).get("reviews").toString().contains("自动结果需调整")&&context.getBean(IQcSubmissionService.class).getFillData(t,a,false).get("reviews").toString().contains("beforeResult"));
                check("C18 corrected task does not create a compulsory A review queue",()->reviews.selectReviewList(Map.of("q","pending","autoLevel","A")).stream().noneMatch(m->((Number)m.get("subId")).longValue()==a));
            }catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();}});
            check("C19 all correction fixtures and projections rolled back",()->beforeTasks==number("select count(*) from qc_it_task")&&beforeReviews==number("select count(*) from qc_it_review")&&beforeMessages==number("select count(*) from qc_it_task_message"));
        }finally{Files.writeString(root.resolve(".local/review-correction-results-20261202.json"),results.toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();}
        System.out.println("SUMMARY "+results.size()+" correction checks passed");
    }
}
