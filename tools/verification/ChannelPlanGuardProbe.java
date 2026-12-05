import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.service.*;

/** Verify that unresolved business policy cannot be bypassed by activating the annual plan. */
public class ChannelPlanGuardProbe extends SubmissionVersionProbe {
    static QcChannelPlanService channels;
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(v->v.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--qc.workflow.v2.enabled=false","--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            channels=context.getBean(QcChannelPlanService.class);long ops=number("select user_id from sys_user where login_name='qc_local_admin'");
            String before=JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id"));long submissions=number("select count(*) from qc_it_submission");
            if(number("select count(*) from qc_it_workflow_task")!=0 || number("select count(*) from qc_it_channel_plan")!=0)throw new IllegalStateException("Do not use already activated user plans as fixtures");
            user(ops);var preview=channels.preview();
            check("CG01 preview accurately lists 18 additional batches per enabled institution",()->((Number)preview.get("tasksPerOrg")).intValue()==18 && ((Number)preview.get("expectedTaskCount")).longValue()==18*number("select count(*) from qc_it_org where status='0'"));
            check("CG02 unresolved RB and SJXH policy keep complete annual activation unavailable",()->Boolean.FALSE.equals(preview.get("canActivate"))&&Boolean.FALSE.equals(preview.get("activated")));
            check("CG03 direct operator activation cannot bypass unresolved policy",()->denied(()->{channels.activate();return true;}));
            for(String login:List.of("verify_a_leader","verify_a_filler","qc_local_reviewer")) {
                user(number("select user_id from sys_user where login_name=?",login));
                check("CG04 "+login+" cannot inspect operational activation scope",()->denied(()->{channels.preview();return true;}));
                check("CG05 "+login+" cannot create group-wide annual channel tasks",()->denied(()->{channels.activate();return true;}));
            }
            user(ops);channels.preview();
            check("CG06 preview and rejected activations leave existing tasks and material unchanged",()->before.equals(JSON.toJSONString(db.queryForList("select * from qc_it_task order by task_id")))&&submissions==number("select count(*) from qc_it_submission")&&number("select count(*) from qc_it_workflow_task")==0&&number("select count(*) from qc_it_channel_plan_task")==0);
            check("CG07 rejected activation cannot seal an incomplete inventory or enable dynamic sources",()->number("select count(*) from qc_it_workflow_year where manifest_sealed_at is not null or dynamic_source_enabled=1")==0);
        } finally {
            Files.writeString(root.resolve(".local/channel-plan-guard-results-20261205.json"),JSONObject.of("checks",results,"businessPolicyActivated",false,"browserAcceptance",false).toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
        System.out.println("SUMMARY "+results.size()+" channel plan guard checks passed; no plan activated");
    }
}
