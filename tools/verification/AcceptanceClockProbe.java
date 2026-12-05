import java.nio.file.*;
import java.time.*;
import java.lang.reflect.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.aop.framework.Advised;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.config.*;
import com.ca.report.it.service.*;

/** Real acceptance profile, guards, shared business clock and local controller permissions.
 * Only a previously empty singleton QA clock is created; advances roll back and the own row is removed. */
public class AcceptanceClockProbe extends SubmissionVersionProbe {
    static final String DATABASE="ca_report_verify_20261202_closeout_v2";
    static final LocalDate FIRST=LocalDate.of(2026,3,5);
    static Object target(Object bean)throws Exception{while(bean instanceof Advised a)bean=a.getTargetSource().getTarget();return bean;}
    static boolean hasClock(Object bean,QcAcceptanceClock clock)throws Exception{Object raw=target(bean);var field=raw.getClass().getDeclaredField("clock");field.setAccessible(true);return field.get(raw)==clock;}
    static boolean refuses(Runnable action){try{action.run();return false;}catch(IllegalStateException e){return true;}}
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        // Guard before boot: a manual user's persistent clock must never be adopted or deleted by this probe.
        var plain=new org.springframework.jdbc.datasource.DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+DATABASE+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","root",password);
        var before=new JdbcTemplate(plain);
        if(before.queryForObject("select count(*) from qc_it_acceptance_clock",Long.class)!=0)throw new IllegalStateException("Existing manual QA clock: probe refused");
        String legacy=JSON.toJSONString(before.queryForList("select * from qc_it_task order by task_id"));boolean own=false;
        own=true;
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local,qc-acceptance","--spring.config.additional-location=optional:file:./.local/","--server.address=127.0.0.1","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--qc.acceptance.enabled=true","--qc.acceptance.start-date="+FIRST,"--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+DATABASE+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));own=true;
            if(!DATABASE.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            var clock=context.getBean(QcAcceptanceClock.class);
            check("AC01 explicit QA profile starts with the chosen business date",()->clock.today().equals(FIRST));
            check("AC02 all eight timing services share the same injected persistent clock",()->{
                for(Class<?> type:List.of(QcWorkflowService.class,QcSamplingService.class,QcSampleReviewService.class,QcAnnualMaterialService.class,QcYearService.class,QcPackageService.class,QcAnnualPackageService.class,QcScheduleService.class))if(!hasClock(context.getBean(type),clock))return false;return true;});
            var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status->{try {
                check("AC03 zone views preserve one instant and never mutate the computer clock",()->clock.withZone(ZoneOffset.UTC).instant().equals(clock.instant())&&clock.instant().atZone(ZoneId.of("Asia/Shanghai")).getHour()==12);
                clock.advance(FIRST,FIRST.plusDays(21));
                check("AC04 forward advancement is shared by a separately opened clock",()->new QcAcceptanceClock(db,FIRST.minusDays(1)).today().equals(FIRST.plusDays(21)));
                check("AC05 stale pages cannot advance a date changed by another operator",()->denied(()->{clock.advance(FIRST,FIRST.plusDays(22));return true;}));
                check("AC06 business time cannot move backward after material has frozen",()->denied(()->{clock.advance(FIRST.plusDays(21),FIRST);return true;}));
                check("AC07 dates outside the approved assessment cycle are refused",()->denied(()->{clock.advance(FIRST.plusDays(21),LocalDate.of(2027,1,1));return true;}));
                var config=new QcAcceptanceConfiguration();
                check("AC08 public bind addresses cannot enable QA time",()->refuses(()->config.qcAcceptanceClock(db.getDataSource(),"0.0.0.0",false,false,FIRST.toString())));
                check("AC09 enabled automatic workflow or Quartz jobs cannot share QA time",()->refuses(()->config.qcAcceptanceClock(db.getDataSource(),"127.0.0.1",true,false,FIRST.toString()))&&refuses(()->config.qcAcceptanceClock(db.getDataSource(),"127.0.0.1",false,true,FIRST.toString())));
                var controller=context.getBean(com.ca.report.it.controller.QcAcceptanceController.class);
                var remote=(jakarta.servlet.http.HttpServletRequest)Proxy.newProxyInstance(AcceptanceClockProbe.class.getClassLoader(),new Class[]{jakarta.servlet.http.HttpServletRequest.class},(p,m,a)->m.getName().equals("getRemoteAddr")?"127.0.0.1":null);
                admin=number("select user_id from sys_user where login_name='qc_local_admin'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
                user(filler);check("AC10 fillers cannot open or control acceptance time",()->denied(()->{controller.page(remote,new org.springframework.ui.ModelMap());return true;}));
                user(number("select user_id from sys_user where login_name='qc_local_reviewer'"));check("AC11 dedicated reviewers cannot control acceptance time",()->denied(()->{controller.page(remote,new org.springframework.ui.ModelMap());return true;}));
                user(admin);check("AC12 operators see the current persisted date and test checkpoints",()->{var model=new org.springframework.ui.ModelMap();return controller.page(remote,model).equals("qc/schedule/acceptance")&&model.get("today").equals(FIRST.plusDays(21).toString())&&model.containsKey("profiles");});
                var external=(jakarta.servlet.http.HttpServletRequest)Proxy.newProxyInstance(AcceptanceClockProbe.class.getClassLoader(),new Class[]{jakarta.servlet.http.HttpServletRequest.class},(p,m,a)->m.getName().equals("getRemoteAddr")?"192.0.2.10":null);
                check("AC13 even operators must use the local loopback endpoint",()->denied(()->{controller.page(external,new org.springframework.ui.ModelMap());return true;}));
            }catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});
            check("AC14 rollback restores the startup checkpoint and leaves every old task untouched",()->clock.today().equals(FIRST)&&legacy.equals(JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id"))));
        }finally {
            ThreadContext.unbindSubject();
            if(context!=null)context.close();
            if(own){before.update("delete from qc_it_acceptance_clock where clock_id=1 and business_at=?",java.sql.Timestamp.valueOf(FIRST.atTime(12,0)));if(before.queryForObject("select count(*) from qc_it_acceptance_clock",Long.class)!=0)throw new IllegalStateException("QA clock changed externally; refusing cleanup");}
            Files.writeString(root.resolve(".local/acceptance-clock-results-20261205.json"),JSONObject.of("checks",results,"qaClockCleaned",before.queryForObject("select count(*) from qc_it_acceptance_clock",Long.class)==0,"originalDatabaseWritten",false,"browserOrHttpLogin",false).toJSONString(JSONWriter.Feature.PrettyFormat));
        }
        System.out.println("SUMMARY "+results.size()+" real acceptance-profile checks passed; own clock removed");
    }
}
