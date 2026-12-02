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
import com.ruoyi.system.service.ISysConfigService;
import com.ca.report.it.service.*;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Real SQL/transaction checks, restricted to the retained candidate database. */
public class ReturnMessageProbe extends SubmissionVersionProbe {
    static QcTaskMessageService messages;
    static long message(long sub){return number("select message_id from qc_it_task_message where sub_id=?",sub);}
    static Map<String,Object> notice(long sub){return messages.selectMessages(false,false).stream().filter(m->((Number)m.get("subId")).longValue()==sub).findFirst().orElseThrow();}
    static void returned(long sub,String amount){reviews.confirm(sub, new BigDecimal(amount).signum()>0?"扣分":"通过",new BigDecimal(amount),"proof insufficient",null,true,"内容不完整 <script>no execution</script>","补充完整检查记录");}
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath(); Long configId=null; String configValue=null;
        String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));
            if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            org=number("select org_id from qc_it_org where org_code='CA011'");
            filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            other=number("select user_id from sys_user where login_name='verify_a_other'");
            admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            long leader=number("select user_id from sys_user where login_name='verify_a_leader'");
            submissions=context.getBean(IQcSubmissionService.class);reviews=context.getBean(IQcReviewService.class);scoring=context.getBean(IQcScoringService.class);messages=context.getBean(QcTaskMessageService.class);
            if (args.length==1 && "--browser-finalize".equals(args[0])) {
                long taskId=number("select task_id from qc_it_task where period_key='2026-verify-browser-submit' and org_id=?",org);
                long current=number("select sub_id from qc_it_submission where task_id=? order by version_no desc limit 1",taskId);
                user(filler);
                check("B01 browser correction is a new pending version",()->number("select version_no from qc_it_submission where sub_id=?",current)==4&&"待复核".equals(text("select status from qc_it_submission where sub_id=?",current)));
                check("B02 old browser verdict remains effective while pending",()->points(taskId,"review").compareTo(new BigDecimal("0.25"))==0);
                user(admin);reviews.confirm(current,"通过",null,null,"browser correction service adjudication");
                check("B03 final pass replaces score and preserves returned materials",()->points(taskId,null).signum()==0&&number("select count(*) from qc_it_submission where task_id=?",taskId)==4&&"已打回".equals(text("select status from qc_it_submission where task_id=? and version_no=3",taskId))&&number("select count(*) from qc_it_submission_attachment where att_id=17")==4);
                return;
            }
            user(filler);long t=task("return-main",20),att=upload(t),s=submit(t,att,8);
            check("R01 filler cannot return material",()->denied(()->{returned(s,"0.25");return true;}));
            user(admin);
            check("R02 reason and requirement both mandatory",()->denied(()->{reviews.confirm(s,"通过",null,null,null,true," ","补材料");return true;})&&denied(()->{reviews.confirm(s,"通过",null,null,null,true,"原因"," ");return true;}));
            check("R03 length and over-full-score rejected without side effects",()->denied(()->{reviews.confirm(s,"通过",null,null,null,true,"x".repeat(1001),"补材料");return true;})&&denied(()->{returned(s,"999");return true;})&&number("select count(*) from qc_it_review where sub_id=?",s)==0&&"待复核".equals(text("select status from qc_it_submission where sub_id=?",s)));
            check("R04 more than two decimals refused",()->denied(()->{returned(s,"0.251");return true;}));
            returned(s,"0.25");long mid=message(s);
            check("R05 return verdict and reminder committed together",()->"待重报".equals(text("select status from qc_it_task where task_id=?",t))&&"已打回".equals(text("select status from qc_it_submission where sub_id=?",s))&&number("select count(*) from qc_it_task_message where sub_id=?",s)==1&&number("select return_for_correction from qc_it_review where sub_id=?",s)==1);
            check("R06 quarter-point deduction survives SQL and scoring",()->new BigDecimal("0.25").compareTo(db.queryForObject("select deduct_amount from qc_it_review where sub_id=?",BigDecimal.class,s))==0&&points(t,"review").compareTo(new BigDecimal("0.25"))==0);
            check("R07 duplicate return cannot create another notice",()->denied(()->{returned(s,"0.25");return true;})&&number("select count(*) from qc_it_task_message where sub_id=?",s)==1);
            check("R08 returned version leaves pending and enters done",()->reviews.selectReviewList(Map.of("q","pending")).stream().noneMatch(m->((Number)m.get("subId")).longValue()==s)&&reviews.selectReviewList(Map.of("q","done")).stream().anyMatch(m->((Number)m.get("subId")).longValue()==s));
            user(other);check("R09 unassigned filler cannot list or mark notice",()->messages.selectMessages(false,false).stream().noneMatch(m->((Number)m.get("messageId")).longValue()==mid)&&denied(()->{messages.markRead(mid);return true;}));
            user(filler);check("R10 assigned filler sees instructions and retained historical review",()->"待补正重报".equals(notice(s).get("progress"))&&Boolean.TRUE.equals(notice(s).get("canSubmit"))&&submissions.getFillData(t,s,false).get("reviews").toString().contains("补充完整检查记录"));
            messages.markRead(mid);messages.markRead(mid);
            check("R11 repeated read is idempotent and does not complete task",()->number("select count(*) from qc_it_task_message_read where message_id=? and user_id=?",mid,filler)==1&&"待重报".equals(text("select status from qc_it_task where task_id=?",t)));
            user(leader);check("R12 leader own-org sees notice with independent read status",()->notice(s).get("readTime")==null);
            messages.markRead(mid);
            check("R13 read receipts isolated per user",()->number("select count(*) from qc_it_task_message_read where message_id=?",mid)==2);
            db.update("update qc_it_task set assignee_id=?,row_revision=row_revision+1 where task_id=?",other,t);
            user(filler);check("R14 reassigned old filler loses notice access",()->denied(()->{messages.markRead(mid);return true;})&&messages.selectMessages(false,false).stream().noneMatch(m->((Number)m.get("messageId")).longValue()==mid));
            user(other);check("R15 new assignee receives unread reminder automatically",()->notice(s).get("readTime")==null&&number("select recipient_at_issue from qc_it_task_message where message_id=?",mid)==filler);
            db.update("update qc_it_task set assignee_id=?,row_revision=row_revision+1 where task_id=?",filler,t);
            user(filler);long s2=submit(t,att,9);
            check("R16 resubmission preserves old verdict pending review",()->"已重报待复核".equals(notice(s).get("progress"))&&points(t,"review").compareTo(new BigDecimal("0.25"))==0);
            submissions.withdraw(t,s2,revision(t));
            check("R17 withdrawn correction is not falsely marked completed",()->"重报已撤回，待重新提交".equals(notice(s).get("progress"))&&Boolean.TRUE.equals(notice(s).get("canSubmit")));
            long s3=submit(t,att,10);user(admin);reviews.confirm(s3,"通过",null,null,null);
            check("R18 new verdict replaces old score preserving historical notice",()->points(t,null).signum()==0&&"新一轮已裁定".equals(notice(s).get("progress"))&&Boolean.FALSE.equals(notice(s).get("canSubmit"))&&number("select count(*) from qc_it_submission where task_id=?",t)==3&&number("select count(*) from qc_it_task_message where sub_id=?",s)==1);
            user(filler);long late=task("return-late",-1),lateSub=submit(late,upload(late),8);user(admin);
            check("R19 after deadline return forbidden without partial verdict",()->denied(()->{returned(lateSub,"0.25");return true;})&&number("select count(*) from qc_it_review where sub_id=?",lateSub)==0&&number("select count(*) from qc_it_task_message where sub_id=?",lateSub)==0);
            reviews.confirm(lateSub,"扣分",new BigDecimal("0.25"),"late adjudication",null);
            check("R20 after deadline ordinary review still works",()->"已计分".equals(text("select status from qc_it_task where task_id=?",late)));
            user(filler);long today=task("return-today",0),todaySub=submit(today,upload(today),8);user(admin);returned(todaySub,"0");
            check("R21 deadline day allows zero-deduction return",()->number("select count(*) from qc_it_task_message where sub_id=?",todaySub)==1&&points(today,null).signum()==0);
            db.update("update qc_it_task set due_date=date_sub(curdate(),interval 1 day) where task_id=?",today);
            user(filler);check("R22 expired correction freezes submission and shows deadline",()->!Boolean.TRUE.equals(notice(todaySub).get("canSubmit"))&&"已截止，保留本轮裁定".equals(notice(todaySub).get("progress"))&&denied(()->{submit(today,att,8);return true;}));
            long rollback=task("return-rollback",20),rollbackSub=submit(rollback,upload(rollback),8);user(admin);
            var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            try{tx.executeWithoutResult(status->{returned(rollbackSub,"0.25");throw new IllegalStateException("rollback fixture");});}catch(IllegalStateException expected){}
            check("R23 outer rollback removes verdict notice task and score changes",()->"待复核".equals(text("select status from qc_it_submission where sub_id=?",rollbackSub))&&"待复核".equals(text("select status from qc_it_task where task_id=?",rollback))&&number("select count(*) from qc_it_review where sub_id=?",rollbackSub)==0&&number("select count(*) from qc_it_task_message where sub_id=?",rollbackSub)==0&&points(rollback,null).signum()==0);
            user(filler);long raceTask=task("return-race",20),raceSub=submit(raceTask,upload(raceTask),8),rev=revision(raceTask);
            check("R24 concurrent return and withdrawal have only one winner",()->{var outcomes=race(filler,()->{submissions.withdraw(raceTask,raceSub,rev);return true;},admin,()->{returned(raceSub,"0.25");return true;});return Collections.frequency(outcomes,"OK")==1&&Collections.frequency(outcomes,"DENIED")==1&&number("select count(*) from qc_it_review where sub_id=?",raceSub)==number("select count(*) from qc_it_task_message where sub_id=?",raceSub);});
            user(filler);long annual=task("return-annual",20),annualSub=submit(annual,upload(annual),8);
            var ids=db.queryForList("select config_id from sys_config where config_key='qc.annual.submitDeadline.2026'",Long.class);
            if(ids.isEmpty()){
                db.update("insert into sys_config(config_name,config_key,config_value,config_type) values('return fixture','qc.annual.submitDeadline.2026','2099-12-31','N')");
                configId=number("select config_id from sys_config where config_key='qc.annual.submitDeadline.2026'");
            }else{configId=ids.get(0);configValue=text("select config_value from sys_config where config_id=?",configId);}
            db.update("update sys_config set config_value=date_sub(curdate(),interval 1 day) where config_id=?",configId);context.getBean(ISysConfigService.class).resetConfigCache();user(admin);
            check("R25 annual cut-off blocks return but permits ordinary adjudication",()->{boolean noReturn=denied(()->{returned(annualSub,"0.25");return true;});reviews.confirm(annualSub,"通过",null,null,null);return noReturn&&"复核通过".equals(text("select status from qc_it_submission where sub_id=?",annualSub));});
            check("R26 configured maximum is 100 without historic recalculation",()->db.queryForObject("select sum(score) from qc_it_item where status='0'",BigDecimal.class).compareTo(new BigDecimal("100"))==0);
            check("R27 annual cut-off disables return button in queue",()->reviews.selectReviewList(Map.of("q","pending")).stream().allMatch(m->Boolean.FALSE.equals(m.get("canReturn"))));
            var request=(jakarta.servlet.http.HttpServletRequest)java.lang.reflect.Proxy.newProxyInstance(ReturnMessageProbe.class.getClassLoader(),new Class[]{jakarta.servlet.http.HttpServletRequest.class},(proxy,method,arguments)->"getParameter".equals(method.getName())?Map.of("pageNum","1","pageSize","2").get((String)arguments[0]):null);
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
            try {
                user(filler);
                var page=context.getBean(com.ca.report.it.controller.QcTaskMessageController.class).list(false);
                check("R28 reminder controller paginates after scoped lookups",()->page.getRows().size()==2&&page.getTotal()==number("select count(*) from qc_it_task_message m join qc_it_task t on t.task_id=m.task_id where t.org_id=? and t.assignee_id=?",org,filler));
                var unread=messages.selectMessages(true,false);
                check("R29 unread filter uses current user receipts",()->unread.stream().allMatch(m->m.get("readTime")==null)&&unread.stream().noneMatch(m->((Number)m.get("messageId")).longValue()==mid));
                user(admin);
                var reviewPage=context.getBean(com.ca.report.it.controller.QcReviewController.class).list("pending",null,null,null);
                check("R30 review controller pagination remains correct",()->reviewPage.getRows().size()==2&&reviewPage.getTotal()==reviews.selectReviewList(Map.of("q","pending")).size());
            } finally { RequestContextHolder.resetRequestAttributes();com.github.pagehelper.PageHelper.clearPage(); }
            user(number("select user_id from sys_user where login_name='verify_b_leader'"));
            check("R31 foreign-org leader cannot read or mark reminder",()->messages.selectMessages(false,false).stream().noneMatch(m->((Number)m.get("messageId")).longValue()==mid)&&denied(()->{messages.markRead(mid);return true;}));
        } finally {
            if(db!=null&&configId!=null){if(configValue==null)db.update("delete from sys_config where config_id=?",configId);else db.update("update sys_config set config_value=? where config_id=?",configValue,configId);context.getBean(ISysConfigService.class).resetConfigCache();}
            String output=args.length==1&&"--browser-finalize".equals(args[0])?"return-browser-finalize-results-20261202.json":"return-message-results-20261202.json";
            Files.writeString(root.resolve(".local/"+output),results.toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
        System.out.println("SUMMARY "+results.size()+" return/message checks passed");
    }
}
