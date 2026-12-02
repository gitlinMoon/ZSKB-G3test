import java.nio.file.*;
import java.util.*;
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

/** S1 calendar and material review checks. Every mutation rolls back. */
public class S1AdminProbe extends SubmissionVersionProbe {
    static QcCalendar schedule(String code,String batch,String months,Integer remind,int deadline){
        var c=new QcCalendar();c.setCode(code);c.setBatch(batch);c.setMonths(months);c.setRemindDay(remind);c.setDeadlineDay(deadline);c.setDeadlineNextMonth("0");c.setEnabled("0");return c;
    }
    static long material(String code,String status,int days){
        long id=task("s1-"+code+status+days,days,code);
        db.update("insert into qc_it_submission(task_id,form_version,values_json,status,submitted_by,submit_source,version_no) values(?,1,'{}',?,?,'web',1)",id,status,filler);
        db.update("update qc_it_task set status=? where task_id=?","自动计分".equals(status)?"已计分":"待复核",id);
        return number("select sub_id from qc_it_submission where task_id=?",id);
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try{
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong DB");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            var calendar=context.getBean(QcCalendarService.class);reviews=context.getBean(IQcReviewService.class);
            long tasksBefore=number("select count(*) from qc_it_task"),subsBefore=number("select count(*) from qc_it_submission"),calBefore=number("select count(*) from qc_it_calendar");
            user(filler);check("A01 filler cannot manage calendars",()->denied(()->{calendar.targets();return true;})&&denied(()->{calendar.save(schedule("P1","s1","3",1,10));return true;}));
            user(admin);new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try{
                check("A02 targets restricted to existing items and P1-P5",()->calendar.targets().stream().anyMatch(t->"P1".equals(t.get("code")))&&calendar.targets().stream().noneMatch(t->"P10".equals(t.get("code"))));
                check("A03 nonexistent schedule target refused",()->denied(()->{calendar.save(schedule("P10","s1","3",1,10));return true;}));
                check("A04 zero negative and excessive remind days refused",()->denied(()->{calendar.save(schedule("P1","s1","3",0,10));return true;})&&denied(()->{calendar.save(schedule("P1","s1","3",-1,10));return true;})&&denied(()->{calendar.save(schedule("P1","s1","3",32,10));return true;}));
                check("A05 impossible date and malformed months refused",()->denied(()->{calendar.save(schedule("P1","s1","2",1,31));return true;})&&denied(()->{calendar.save(schedule("P1","s1","13",1,10));return true;})&&denied(()->{calendar.save(schedule("P1","s1","3,",1,10));return true;}));
                var c=schedule("P1","S1验证批次","9,3,3",1,10);calendar.save(c);
                check("A06 save normalizes months and uses zero as enabled",()->"3,9".equals(calendar.get(c.getCalId()).getMonths())&&context.getBean(QcCalendarMapper.class).selectEnabled().stream().anyMatch(row->row.getCalId().equals(c.getCalId())));
                check("A07 duplicate code and batch refused",()->denied(()->{calendar.save(schedule("P1","S1验证批次","3",1,10));return true;}));
                c.setRemindDay(null);calendar.save(c);check("A08 empty remind day actually clears old value",()->calendar.get(c.getCalId()).getRemindDay()==null);
                c.setEnabled("1");calendar.save(c);check("A09 disabled schedules not selected for generation",()->context.getBean(QcCalendarMapper.class).selectEnabled().stream().noneMatch(row->row.getCalId().equals(c.getCalId())));
                check("A10 ordinary item cannot use realtime batch",()->denied(()->{calendar.save(schedule("QDB","实时","",null,1));return true;}));
                long late=material("QDB","待复核",-1),future=material("QDB","待复核",20),aPending=material("SMCN","待复核",20),aAuto=material("RQJS","自动计分",20);
                var expired=reviews.getReviewMaterial(late);var pending=reviews.getReviewMaterial(future);
                check("A11 past deadline material still reviewable with return explanation",()->Boolean.TRUE.equals(expired.get("canReview"))&&Boolean.FALSE.equals(expired.get("canReturn"))&&expired.get("reviewUnavailableReason").toString().contains("截止"));
                check("A12 before deadline material exposes return and ordinary adjudication",()->Boolean.TRUE.equals(pending.get("canReview"))&&Boolean.TRUE.equals(pending.get("canReturn")));
                check("A13 A-level manual material is included and adjudicable",()->reviews.selectReviewList(Map.of("q","pending","autoLevel","A")).stream().anyMatch(m->((Number)m.get("subId")).longValue()==aPending)&&Boolean.TRUE.equals(reviews.getReviewMaterial(aPending).get("canReview")));
                check("A14 finalized A material is visible and ordinary review cannot overwrite it",()->reviews.selectReviewList(Map.of("q","automatic","autoLevel","A")).stream().anyMatch(m->((Number)m.get("subId")).longValue()==aAuto)&&Boolean.FALSE.equals(reviews.getReviewMaterial(aAuto).get("canReview"))&&denied(()->{reviews.confirm(aAuto,"通过",null,null,null);return true;}));
                check("A15 all range includes pending and automatic material",()->reviews.selectReviewList(Map.of("q","all")).stream().anyMatch(m->((Number)m.get("subId")).longValue()==aAuto)&&reviews.selectReviewList(Map.of("q","all")).stream().anyMatch(m->((Number)m.get("subId")).longValue()==future));
                check("A16 invalid review filters refused",()->denied(()->{reviews.selectReviewList(Map.of("q","unknown"));return true;})&&denied(()->{reviews.selectReviewList(Map.of("autoLevel","Z"));return true;}));
                user(filler);check("A17 filler cannot open review action page data",()->denied(()->{reviews.getReviewMaterial(future);return true;}));user(admin);
                reviews.confirm(aPending,"通过",null,null,"S1 rollback check");
                check("A18 A exception may be manually adjudicated without changing automation",()->"复核通过".equals(text("select status from qc_it_submission where sub_id=?",aPending)));
            }catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();}});
            check("A19 fixture task material and calendar data rolled back",()->tasksBefore==number("select count(*) from qc_it_task")&&subsBefore==number("select count(*) from qc_it_submission")&&calBefore==number("select count(*) from qc_it_calendar"));
        }finally{Files.writeString(root.resolve(".local/s1-admin-results-20261202.json"),results.toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();}
        System.out.println("SUMMARY "+results.size()+" S1 admin checks passed");
    }
}
