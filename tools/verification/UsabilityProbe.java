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
import com.ca.report.it.service.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.util.QcPeriodLabels;

/** Uses rollback for every mutation; never leaves more regression fixtures in acceptance lists. */
public class UsabilityProbe extends SubmissionVersionProbe {
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));
            if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            long leader=number("select user_id from sys_user where login_name='verify_a_leader'");
            long orgId=number("select org_id from qc_it_org where org_code='CA011'");
            long itemId=number("select item_id from qc_it_item where code='MMSQ'");
            var config=context.getBean(QcConfigService.class);var board=context.getBean(QcScoreBoardService.class);
            long taskCount=number("select count(*) from qc_it_task"),reviewCount=number("select count(*) from qc_it_review");
            for(long actor:List.of(filler,leader)){
                user(actor);
                check("U01 deny global recomputation for actor "+actor,()->denied(()->{board.refreshLedger(2026);return true;}));
                check("U02 deny config detail and edit for actor "+actor,()->denied(()->{config.org(orgId);return true;})&&denied(()->{config.item(itemId);return true;})&&denied(()->{config.changeOrgStatus(orgId,"1");return true;}));
            }
            user(admin);
            check("U03 QC administrator is not system superuser",()->context.getBean(QcScopeService.class).isGroupAdmin()&&!com.ruoyi.common.utils.ShiroUtils.getSysUser().isAdmin()&&!com.ruoyi.common.utils.ShiroUtils.getSubject().isPermitted("*:*:*")&&!com.ruoyi.common.utils.ShiroUtils.getSubject().isPermitted("system:user:edit"));
            check("U04 server detail returns complete org and item",()->config.org(orgId).getDeptId()!=null&&config.org(orgId).getOrgName()!=null&&"MMSQ".equals(config.item(itemId).getCode())&&config.item(itemId).getRuleJson()!=null);
            var orgBefore=JSON.toJSONString(config.org(orgId));var itemBefore=JSON.toJSONString(config.item(itemId));
            String originalForm=config.item(itemId).getFormId();
            String scoresBefore=text("select group_concat(concat(score_id,':',final_score,':',coalesce(deduct_json,'')) order by score_id separator '|') from qc_it_score_detail");
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(status->{
                try {
                    config.changeOrgStatus(orgId,"1");
                    check("U05 disable persists requested status",()->"1".equals(config.org(orgId).getStatus()));
                    config.changeOrgStatus(orgId,"0");
                    check("U06 enable persists requested status",()->"0".equals(config.org(orgId).getStatus()));
                    check("U07 invalid status and missing org rejected",()->denied(()->{config.changeOrgStatus(orgId,"unknown");return true;})&&denied(()->{config.changeOrgStatus(-1L,"0");return true;}));
                    QcOrg edited=config.org(orgId);edited.setOrgName("编辑回显验证机构");edited.setLeaderId(null);config.saveOrg(edited);
                    check("U08 full org edit saves name and clears optional leader",()->"编辑回显验证机构".equals(config.org(orgId).getOrgName())&&config.org(orgId).getLeaderId()==null);
                    edited.setDeptId(number("select dept_id from qc_it_org where org_id<>? limit 1",orgId));
                    check("U09 duplicate department mapping refused",()->denied(()->{config.saveOrg(edited);return true;}));
                    QcItem editedItem=config.item(itemId);editedItem.setName("事项编辑验证");editedItem.setScore(new BigDecimal("3.25"));config.saveItem(editedItem);
                    check("U10 item edit saves identity and two decimal score",()->"事项编辑验证".equals(config.item(itemId).getName())&&new BigDecimal("3.25").compareTo(config.item(itemId).getScore())==0);
                    editedItem.setScore(new BigDecimal("3.251"));
                    check("U11 excessive decimal precision refused",()->denied(()->{config.saveItem(editedItem);return true;}));
                    editedItem.setScore(new BigDecimal("3.25"));editedItem.setFormId("missing_form");
                    check("U12 nonexistent form refused without clearing original",()->denied(()->{config.saveItem(editedItem);return true;})&&originalForm.equals(config.item(itemId).getFormId()));
                    int count=board.refreshLedger(2026);
                    check("U13 authorized global ledger refresh succeeds",()->count==number("select count(*) from qc_it_org where status='0'"));
                }catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}
            });
            check("U14 mutations rolled back leaving acceptance data intact",()->orgBefore.equals(JSON.toJSONString(config.org(orgId)))&&itemBefore.equals(JSON.toJSONString(config.item(itemId)))&&scoresBefore.equals(text("select group_concat(concat(score_id,':',final_score,':',coalesce(deduct_json,'')) order by score_id separator '|') from qc_it_score_detail")));
            check("U15 rule view has field labels and stored rule",()->config.rule(itemId).get("fieldLabels").toString().contains("chk_len")&&config.rule(itemId).get("item") instanceof QcItem);
            check("U16 readable period labels retain material meaning",()->"2026年第1季度".equals(QcPeriodLabels.label("2026-Q1"))&&"2026年12月".equals(QcPeriodLabels.label("2026-12"))&&"2026年度".equals(QcPeriodLabels.label("2026"))&&"2026年12月（演示工单）".equals(QcPeriodLabels.label("2026-12-演示工单")));
            check("U17 test keys and malicious test reasons removed",()->number("select count(*) from qc_it_task where period_key like '2026-v%' ")==0&&number("select count(*) from qc_it_review where return_reason like '%<script>%' ")==0);
            check("U18 preserved demo histories remain accessible",()->number("select count(*) from qc_it_submission where task_id=459")==4&&number("select count(*) from qc_it_task where task_id in (458,459)")==2);
            check("U19 probe creates no tasks or reviews",()->taskCount==number("select count(*) from qc_it_task")&&reviewCount==number("select count(*) from qc_it_review"));
        } finally {
            Files.writeString(root.resolve(".local/usability-results-20261202.json"),results.toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
        System.out.println("SUMMARY "+results.size()+" usability checks passed");
    }
}
