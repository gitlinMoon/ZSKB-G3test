import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.apache.shiro.util.ThreadContext;
import org.springframework.ui.ModelMap;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;

/** Read-only checks for administrator org choices and presentation data. */
public class GlobalPresentationProbe extends SubmissionVersionProbe {
    @SuppressWarnings("unchecked") static List<QcOrg> options(ModelMap model){return (List<QcOrg>)model.get("orgs");}
    static boolean contains(List<QcOrg> orgs,String code){return orgs.stream().anyMatch(o->code.equals(o.getOrgCode()));}
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong DB");
            admin=number("select user_id from sys_user where login_name='qc_local_admin'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");long leader=number("select user_id from sys_user where login_name='verify_a_leader'");
            var task=context.getBean(com.ca.report.it.controller.QcTaskController.class);var assignment=context.getBean(com.ca.report.it.controller.QcAssignController.class);var submissions=context.getBean(IQcSubmissionService.class);
            user(admin);long total=number("select count(*) from qc_it_org where status='0'");var tm=new ModelMap();task.task(tm);var am=new ModelMap();assignment.assign(null,am);
            check("G01 administrator task options include every enabled institution and CA012",()->options(tm).size()==total&&contains(options(tm),"CA012"));
            check("G02 administrator assignment options unaffected by institution leader binding",()->options(am).size()==total&&contains(options(am),"CA011")&&contains(options(am),"CA012"));
            var codes=options(tm).stream().map(QcOrg::getOrgCode).toList();
            check("G03 institutions have stable code ordering",()->codes.equals(codes.stream().sorted().toList())&&codes.indexOf("CA012")==codes.indexOf("CA011")+1);
            long id=number("select t.task_id from qc_it_task t join qc_it_org o on o.org_id=t.org_id join qc_it_item i on i.item_id=t.item_id where o.org_code='CA011' and i.code='RQJS' and t.period_key='2026-12-全事项手测'");
            var data=submissions.getFillData(id);var info=(Map<?,?>)data.get("taskInfo");
            check("G04 package form carries institution name and item plus package",()->info.get("orgName").equals(text("select org_name from qc_it_org where org_code='CA011'"))&&info.get("itemName")!=null&&String.valueOf(info.get("packageName")).contains("季度巡检包"));
            long standalone=number("select t.task_id from qc_it_task t join qc_it_org o on o.org_id=t.org_id join qc_it_item i on i.item_id=t.item_id where o.org_code='CA011' and i.code='MMSQ' and t.period_key='2026-12-全事项手测'");
            check("G05 standalone title has no package suffix",()->"".equals(((Map<?,?>)submissions.getFillData(standalone).get("taskInfo")).get("packageName")));
            check("G06 configured upload limit available in all material views",()->"10MB".equals(data.get("uploadMaxSize"))&&submissions.getFillData(id,null,false).get("uploadMaxSize")!=null);
            user(leader);var lm=new ModelMap();task.task(lm);var la=new ModelMap();assignment.assign(null,la);
            var managed=context.getBean(QcScopeService.class).managedOrgs().stream().map(QcOrg::getOrgId).collect(java.util.stream.Collectors.toSet());
            check("G07 leader options are only bound institutions",()->!managed.isEmpty()&&options(lm).stream().allMatch(o->managed.contains(o.getOrgId()))&&options(la).size()==managed.size());
            user(filler);var fm=new ModelMap();task.task(fm);check("G08 filler cannot gain institution selector or config scope",()->fm.get("orgs")==null&&context.getBean(QcAssignmentService.class).selectableOrgs().isEmpty());
        }finally {Files.writeString(root.resolve(".local/global-presentation-results-20261203.json"),results.toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();}
        System.out.println("SUMMARY "+results.size()+" global presentation checks passed");
    }
}
