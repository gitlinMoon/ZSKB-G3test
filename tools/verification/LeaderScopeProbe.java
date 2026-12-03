import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.apache.shiro.util.ThreadContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.service.*;
import com.ca.report.it.domain.*;

/** Multi-institution leader authorization, changes are rolled back. */
public class LeaderScopeProbe extends SubmissionVersionProbe {
    static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
    static long add(long institution) {
        long previous=org;org=institution;long id=task("multi-"+institution,20,"RQJS");org=previous;
        db.update("insert into qc_it_submission(task_id,form_version,values_json,status,submitted_by,submit_source,version_no) values(?,1,'{}','已打回',?,'web',1)",id,filler);
        long sub=number("select sub_id from qc_it_submission where task_id=?",id);
        db.update("insert into qc_it_review(sub_id,reviewer_id,conclusion,deduct_amount,return_for_correction,return_reason,correction_requirement) values(?,?,'通过',0,1,'多机构验证','补全材料')",sub,admin);
        long review=number("select review_id from qc_it_review where sub_id=?",sub);
        db.update("insert into qc_it_task_message(task_id,sub_id,review_id,recipient_at_issue,created_by) values(?,?,?,?,?)",id,sub,review,filler,admin);
        db.update("insert into qc_it_attachment(task_id,org_id,uploaded_by,biz_type,biz_id,field_key,file_name,file_path,file_size) values(?,?,?,'submission',?,'file','scope.txt','/profile/scope.txt',1)",id,institution,filler,sub);
        db.update("update qc_it_task set status='待重报' where task_id=?",id);
        return id;
    }
    static long attachment(long task){return number("select att_id from qc_it_attachment where task_id=?",task);}
    static void req(int page,int size) {
        var params=Map.of("pageNum",String.valueOf(page),"pageSize",String.valueOf(size));
        var request=(jakarta.servlet.http.HttpServletRequest)java.lang.reflect.Proxy.newProxyInstance(LeaderScopeProbe.class.getClassLoader(),new Class[]{jakarta.servlet.http.HttpServletRequest.class},(p,m,a)->m.getName().equals("getParameter")?params.get(String.valueOf(a[0])):null);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong DB");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            long leader=number("select user_id from sys_user where login_name='verify_a_leader'");
            long b=number("select org_id from qc_it_org where org_id<>? and status='0' order by org_id limit 1",org),c=number("select org_id from qc_it_org where org_id not in (?,?) and status='0' order by org_id limit 1",org,b);
            var scope=context.getBean(QcScopeService.class);var tasks=context.getBean(IQcTaskService.class);var assign=context.getBean(QcAssignmentService.class);var config=context.getBean(QcConfigService.class);var notices=context.getBean(QcTaskMessageService.class);var board=context.getBean(QcScoreBoardService.class);var ledger=context.getBean(QcZgzlService.class);var attachments=context.getBean(QcAttachmentService.class);
            long count=number("select count(*) from qc_it_task"),subs=number("select count(*) from qc_it_submission"),userDept=number("select dept_id from sys_user where user_id=?",leader);
            String bindings=text("select group_concat(concat(org_id,':',coalesce(leader_id,0)) order by org_id) from qc_it_org");
            user(admin);new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try{
                db.update("update qc_it_org set leader_id=null where leader_id=?",leader);clear();
                var first=config.org(org);first.setLeaderId(leader);config.saveOrg(first);
                var second=config.org(b);second.setLeaderId(leader);config.saveOrg(second);
                check("M00 list and edit payload contain saved leader identity",()->leader==config.org(b).getLeaderId()&&config.org(b).getLeaderName()!=null&&context.getBean(com.ca.report.it.mapper.QcOrgMapper.class).selectOrgList(new QcOrg()).stream().anyMatch(o->o.getOrgId()==b&&o.getLeaderId()==leader&&o.getLeaderName()!=null));
                long ta=add(org),tb=add(b),tc=add(c);
                db.update("insert into qc_it_zgzl(org_id,source,problem,status) values(?,'年终检查','多机构验证','整改中'),(?,'年终检查','多机构验证','整改中'),(?,'年终检查','多机构验证','整改中')",org,b,c);
                clear();user(leader);
                check("M01 two explicit institutions independent of department",()->scope.managedOrgs().size()==2&&scope.canManageOrg(org)&&scope.canManageOrg(b)&&!scope.canManageOrg(c)&&userDept==number("select dept_id from sys_user where user_id=?",leader));
                var listed=tasks.selectTaskList(new QcTask());
                check("M02 list includes both institutions and excludes others",()->listed.stream().anyMatch(t->t.getTaskId()==ta)&&listed.stream().anyMatch(t->t.getTaskId()==tb)&&listed.stream().noneMatch(t->t.getOrgId()==c)&&listed.stream().allMatch(t->Set.of(org,b).contains(t.getOrgId())));
                var forged=new QcTask();forged.setOrgId(c);forged.getParams().put("managedOrgIds",List.of(c));
                check("M03 forged filters cannot broaden scope",()->tasks.selectTaskList(forged).isEmpty());
                check("M04 direct details permitted only for assigned institutions",()->tasks.selectTaskById(tb)!=null&&denied(()->{tasks.selectTaskById(tc);return true;}));
                check("M05 assignment options and page scope match binding",()->assign.selectableOrgs().size()==2&&assign.pageData(b).get("org")!=null&&denied(()->{assign.pageData(c);return true;}));
                var model=new org.springframework.ui.ModelMap();context.getBean(com.ca.report.it.controller.QcAssignController.class).assign(null,model);
                check("M05b assignment page automatically selects first bound institution",()->((List<?>)model.get("orgs")).size()==2&&model.get("orgId")!=null&&model.get("data")!=null);
                check("M06 assignment save denied outside scope",()->denied(()->{assign.save(c,List.of());return true;}));
                check("M07 fillers remain from target institution",()->((List<Map<String,Object>>)assign.pageData(b).get("users")).stream().allMatch(u->number("select dept_id from sys_user where user_id=?",u.get("user_id"))==second.getDeptId()));
                check("M08 attachments follow explicit institution permission",()->attachments.resolveForDownload(attachment(tb))!=null&&denied(()->{attachments.resolveForDownload(attachment(tc));return true;}));
                check("M09 reminders include both and exclude unauthorized institution",()->notices.selectMessages(false,false).stream().anyMatch(m->((Number)m.get("taskId")).longValue()==tb)&&notices.selectMessages(false,false,c).isEmpty());
                check("M10 score summary detail and filter scoped",()->board.summary(2026,null).size()==2&&board.summary(2026,b).size()==1&&board.summary(2026,c).isEmpty()&&denied(()->{board.detail(2026,c);return true;}));
                check("M11 ledger read and owner options scoped",()->ledger.selectZgzlList(new QcZgzl()).stream().allMatch(z->Set.of(org,b).contains(z.getOrgId()))&&ledger.manageableOrgs().size()==2&&denied(()->{ledger.owners(c);return true;}));
                check("M12 ledger add requires authorized chosen institution",()->ledger.add(Map.of("orgId",b,"source","年终检查","problem","多机构新增"))!=null&&denied(()->{ledger.add(Map.of("orgId",c,"source","年终检查","problem","越权"));return true;}));
                req(1,1);var p1=tasks.selectTaskPage(new QcTask());long firstTask=p1.getFirst().getTaskId();req(2,1);var p2=tasks.selectTaskPage(new QcTask());
                check("M13 permission lookup does not consume task pagination",()->p1.size()==1&&p2.size()==1&&p2.getFirst().getTaskId()!=firstTask);
                com.github.pagehelper.PageHelper.clearPage();RequestContextHolder.resetRequestAttributes();
                user(admin);first.setLeaderId(null);config.saveOrg(first);user(leader);
                check("M14 removal revokes own department management immediately",()->!scope.canManageOrg(org)&&tasks.selectTaskList(new QcTask()).stream().noneMatch(t->t.getOrgId().equals(org))&&denied(()->{tasks.selectTaskById(ta);return true;})&&scope.canManageOrg(b));
                var one=new org.springframework.ui.ModelMap();context.getBean(com.ca.report.it.controller.QcAssignController.class).assign(null,one);
                check("M14b single institution has one option and loads automatically",()->((List<?>)one.get("orgs")).size()==1&&((Long)one.get("orgId"))==b&&one.get("data")!=null);
                check("M15 revoked institution attachment assignment score blocked",()->denied(()->{attachments.resolveForDownload(attachment(ta));return true;})&&denied(()->{assign.pageData(org);return true;})&&denied(()->{board.detail(2026,org);return true;}));
                user(admin);check("M15b cleared leader identity returns null for unassigned display",()->config.org(org).getLeaderId()==null&&config.org(org).getLeaderName()==null);
                user(admin);second.setLeaderId(null);config.saveOrg(second);user(leader);
                check("M16 no bindings yields no management access",()->tasks.selectTaskList(new QcTask()).isEmpty()&&scope.managedOrgs().isEmpty()&&board.summary(2026,null).isEmpty()&&notices.selectMessages(false,false).isEmpty());
                user(filler);
                check("M17 filler scope unchanged by leader bindings",()->tasks.selectTaskById(ta)!=null&&denied(()->{tasks.selectTaskById(tb);return true;})&&scope.managedOrgs().isEmpty());
            }catch(Exception e){throw new RuntimeException(e);}finally{com.github.pagehelper.PageHelper.clearPage();tx.setRollbackOnly();}});
            check("M18 all fixture data and bindings rolled back",()->count==number("select count(*) from qc_it_task")&&subs==number("select count(*) from qc_it_submission")&&bindings.equals(text("select group_concat(concat(org_id,':',coalesce(leader_id,0)) order by org_id) from qc_it_org")));
        }finally{Files.writeString(root.resolve(".local/leader-scope-results-20261203.json"),results.toJSONString(JSONWriter.Feature.PrettyFormat));ThreadContext.unbindSubject();if(context!=null)context.close();}
        System.out.println("SUMMARY "+results.size()+" leader scope checks passed");
    }
}
