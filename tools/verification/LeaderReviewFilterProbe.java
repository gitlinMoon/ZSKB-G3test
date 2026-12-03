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
import com.ca.report.it.service.*;

/** Real candidate and status queries, all mutations rolled back. */
public class LeaderReviewFilterProbe extends SubmissionVersionProbe {
    static long material(String subStatus,String taskStatus) {
        long id=task("leader-filter-"+subStatus,10,"RQJS");
        db.update("insert into qc_it_submission(task_id,form_version,values_json,status,submitted_by,submit_source,version_no) values(?,1,'{}',?,?,'web',1)",id,subStatus,filler);
        db.update("update qc_it_task set status=? where task_id=?",taskStatus,id);
        return number("select sub_id from qc_it_submission where task_id=?",id);
    }
    static boolean includes(List<Map<String,Object>> rows,long id) { return rows.stream().anyMatch(r->((Number)r.get("subId")).longValue()==id); }
    static void clearMapperCache() { context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache(); }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong DB");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            long leader=number("select user_id from sys_user where login_name='verify_a_leader'");
            long foreign=number("select user_id from sys_user where login_name='verify_b_leader'");
            var config=context.getBean(QcConfigService.class);reviews=context.getBean(IQcReviewService.class);
            long tasks=number("select count(*) from qc_it_task"),subs=number("select count(*) from qc_it_submission");
            user(filler);check("L01 candidates require QC admin",()->denied(()->{config.leaderCandidates();return true;}));user(admin);
            String original=JSON.toJSONString(config.org(org));
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try {
                var candidates=config.leaderCandidates();
                check("L02 candidate output has no credential fields and excludes filler",()->candidates.stream().noneMatch(u->((Number)u.get("userId")).longValue()==filler)&&candidates.stream().allMatch(u->u.keySet().equals(Set.of("userId","deptId","userName","loginName"))));
                var edited=config.org(org);edited.setLeaderId(leader);config.saveOrg(edited);
                check("L03 valid same-department leader saves",()->config.org(org).getLeaderId()==leader);
                edited.setLeaderId(foreign);config.saveOrg(edited);
                check("L03b cross-department leader visible and selectable without changing user department",()->config.org(org).getLeaderId()==foreign&&config.leaderCandidates().stream().anyMatch(u->((Number)u.get("userId")).longValue()==foreign)&&number("select dept_id from sys_user where user_id=?",foreign)!=edited.getDeptId());
                edited.setLeaderId(leader);config.saveOrg(edited);
                for(long invalid:List.of(-1L,filler)) {
                    edited.setLeaderId(invalid);
                    check("L04 rejects missing or filler leader "+invalid,()->denied(()->{config.saveOrg(edited);return true;})&&config.org(org).getLeaderId()==leader);
                }
                edited.setLeaderId(leader);db.update("update sys_user set status='1' where user_id=?",leader);
                clearMapperCache();
                check("L05 stopped user rejected and removed from candidates",()->denied(()->{config.saveOrg(edited);return true;})&&config.leaderCandidates().stream().noneMatch(u->((Number)u.get("userId")).longValue()==leader));
                db.update("update sys_user set status='0',del_flag='2' where user_id=?",leader);
                clearMapperCache();
                check("L06 deleted user rejected",()->denied(()->{config.saveOrg(edited);return true;}));
                db.update("update sys_user set del_flag='0' where user_id=?",leader);
                db.update("update sys_user set dept_id=null where user_id=?",leader);clearMapperCache();
                config.saveOrg(edited);
                check("L06b leader without department may be selected",()->config.org(org).getLeaderId()==leader);
                db.update("update sys_role set status='1' where role_key='qc_leader'");
                clearMapperCache();
                check("L07 disabled leader role rejected",()->denied(()->{config.saveOrg(edited);return true;}));
                db.update("update sys_role set status='0' where role_key='qc_leader'");
                clearMapperCache();
                edited.setLeaderId(null);config.saveOrg(edited);check("L08 optional leader can be cleared",()->config.org(org).getLeaderId()==null);
                long auto=material("自动计分","已计分"),manual=material("复核通过","已计分"),pending=material("待复核","待复核"),returned=material("已打回","待重报"),submitted=material("已提交","已提交");
                var scored=reviews.selectReviewList(Map.of("q","scored"));
                check("L09 scored includes automatic and manual but excludes return",()->includes(scored,auto)&&includes(scored,manual)&&!includes(scored,returned)&&scored.stream().allMatch(r->"已计分".equals(r.get("taskStatus"))));
                check("L10 pending resubmit submitted match task statuses",()->includes(reviews.selectReviewList(Map.of("q","pending")),pending)&&includes(reviews.selectReviewList(Map.of("q","resubmit")),returned)&&includes(reviews.selectReviewList(Map.of("q","submitted")),submitted));
                check("L11 all includes every current material",()->List.of(auto,manual,pending,returned,submitted).stream().allMatch(id->includes(reviews.selectReviewList(Map.of("q","all")),id)));
                check("L12 status and level filters combine",()->includes(reviews.selectReviewList(Map.of("q","scored","autoLevel","A")),auto)&&!includes(reviews.selectReviewList(Map.of("q","scored","autoLevel","B")),auto));
                check("L13 C level filter rejected",()->denied(()->{reviews.selectReviewList(Map.of("autoLevel","C"));return true;}));
            }catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();}});
            check("L14 changes rolled back",()->original.equals(JSON.toJSONString(config.org(org)))&&tasks==number("select count(*) from qc_it_task")&&subs==number("select count(*) from qc_it_submission"));
        }finally{Files.writeString(root.resolve(".local/leader-review-filter-results-20261203.json"),results.toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();}
        System.out.println("SUMMARY "+results.size()+" leader/status checks passed");
    }
}
