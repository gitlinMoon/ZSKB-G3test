import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.shiro.util.ThreadContext;
import org.apache.shiro.SecurityUtils;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.core.domain.entity.SysMenu;
import com.ruoyi.framework.shiro.realm.UserRealm;
import com.ruoyi.system.mapper.SysMenuMapper;
import com.ruoyi.system.service.ISysMenuService;
import com.ruoyi.system.service.ISysRoleService;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;

/** Real realm + MyBatis role isolation. All fixtures and role changes roll back.
 * Authenticated subjects exercise real authorization; this is not a browser/login-filter test. */
public class RoleBoundaryProbe extends SubmissionVersionProbe {
    static void clear() {
        context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();
        context.getBean(UserRealm.class).clearAllCachedAuthorizationInfo();
    }
    static void actor(long id) { clear(); user(id); }
    static String baseline() {
        var state=new LinkedHashMap<String,Object>();
        state.put("roles",db.queryForList("select role_id,role_name,role_key,status,del_flag,remark from sys_role order by role_id"));
        state.put("members",db.queryForList("select user_id,role_id from sys_user_role order by user_id,role_id"));
        state.put("grants",db.queryForList("select role_id,menu_id from sys_role_menu order by role_id,menu_id"));
        state.put("orgs",db.queryForList("select org_id,leader_id from qc_it_org order by org_id"));
        state.put("tasks",number("select count(*) from qc_it_task"));
        state.put("submissions",number("select count(*) from qc_it_submission"));
        state.put("attachments",number("select count(*) from qc_it_attachment"));
        return JSON.toJSONString(state);
    }
    static boolean allowedMenu(SysMenu menu) {
        return "/qc/review".equals(menu.getUrl()) || ("M".equals(menu.getMenuType()) && menu.getParentId()==0)
            || ("F".equals(menu.getMenuType()) && menu.getPerms()!=null && menu.getPerms().startsWith("qc:review:"));
    }
    static boolean menuOnlyReview(long userId) {
        var menus=context.getBean(SysMenuMapper.class).selectMenuAllByUserId(userId);
        return menus.stream().anyMatch(m->"/qc/review".equals(m.getUrl())) && menus.stream().allMatch(RoleBoundaryProbe::allowedMenu);
    }
    static long fixture(long institution,String name,long assignee) {
        long old=org;org=institution;long id=task(name,20,"MMSQ");org=old;
        db.update("update qc_it_task set assignee_id=? where task_id=?",assignee,id);clear();return id;
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");other=number("select user_id from sys_user where login_name='verify_a_other'");admin=number("select u.user_id from sys_user u join sys_user_role ur on ur.user_id=u.user_id join sys_role r on r.role_id=ur.role_id where r.role_key='qc_admin' and u.user_id!=1 and u.status='0' and u.del_flag='0' and r.status='0' and r.del_flag='0' order by (u.login_name='qc_local_reviewer') desc,u.user_id limit 1");
            long leader=number("select user_id from sys_user where login_name='verify_a_leader'");
            long reviewerRole=number("select role_id from sys_role where role_key='qc_admin' and status='0' and del_flag='0'");
            long opsRole=number("select role_id from sys_role where role_key='qc_ops' and status='0' and del_flag='0'");
            long ops=number("select u.user_id from sys_user u join sys_user_role ur on ur.user_id=u.user_id join sys_role r on r.role_id=ur.role_id where r.role_key='qc_ops' and u.user_id!=1 and u.status='0' and u.del_flag='0' order by (u.login_name='qc_local_admin') desc,u.user_id limit 1");
            long second=number("select org_id from qc_it_org where org_code='CA012'");
            long outside=number("select org_id from qc_it_org where org_id not in (?,?) and status='0' order by org_id limit 1",org,second);
            var scope=context.getBean(QcScopeService.class);var config=context.getBean(QcConfigService.class);var tasks=context.getBean(IQcTaskService.class);var assignment=context.getBean(QcAssignmentService.class);var messages=context.getBean(QcTaskMessageService.class);var board=context.getBean(QcScoreBoardService.class);var ledger=context.getBean(QcZgzlService.class);
            submissions=context.getBean(IQcSubmissionService.class);
            String before=baseline();
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try {
                db.update("update qc_it_org set leader_id=null where leader_id=?",leader);
                db.update("update qc_it_org set leader_id=? where org_id in (?,?)",leader,org,second);clear();
                long main=fixture(org,"role-main",filler),sameOther=fixture(org,"role-other-person",other),boundSecond=fixture(second,"role-second",filler),unbound=fixture(outside,"role-outside",filler);
                actor(admin);
                check("RB01 qc_admin is dedicated reviewer, not global administrator",()->scope.isReviewer()&&!scope.isSystemAdmin()&&!scope.isGroupAdmin()&&scope.managedOrgs().isEmpty()&&!scope.canReadOrg(org)&&!scope.canManageOrg(org));
                check("RB02 reviewer role guard allows review entry",()->{scope.checkReviewRole();return true;});
                check("RB03 actual realm grants only review permissions",()->SecurityUtils.getSubject().isPermitted("qc:review:view")&&!SecurityUtils.getSubject().isPermitted("qc:task:view")&&!SecurityUtils.getSubject().isPermitted("system:user:list"));
                check("RB04 menu queries expose review and parent only",()->menuOnlyReview(admin)&&context.getBean(ISysMenuService.class).selectMenusByUser(com.ruoyi.common.utils.ShiroUtils.getSysUser()).stream().allMatch(m->allowedMenu(m)&&m.getChildren().stream().allMatch(RoleBoundaryProbe::allowedMenu)));
                check("RB05 reviewer denied task list/direct material/history",()->denied(()->{tasks.selectTaskList(new QcTask());return true;})&&denied(()->{submissions.getFillData(main);return true;})&&denied(()->{submissions.history(main);return true;}));
                check("RB06 reviewer denied institution configuration and assignments",()->denied(()->{config.org(org);return true;})&&denied(()->{assignment.selectableOrgs();return true;})&&denied(()->{assignment.save(org,List.of());return true;}));
                check("RB07 reviewer denied score summary/detail/export",()->denied(()->{board.summary(2026,null);return true;})&&denied(()->{board.detail(2026,org);return true;})&&denied(()->{board.export(2026,org,null);return true;}));
                check("RB08 reviewer denied ordinary messages and ledger",()->denied(()->{messages.selectMessages(false,false);return true;})&&denied(()->{ledger.selectZgzlList(new QcZgzl());return true;})&&denied(()->{ledger.add(Map.of("orgId",org,"problem","must deny"));return true;}));
                check("RB09 direct nonreview page entry denied before metadata",()->denied(()->{context.getBean(com.ca.report.it.controller.QcTaskController.class).task(new org.springframework.ui.ModelMap());return true;})&&denied(()->{context.getBean(com.ca.report.it.controller.QcScoreController.class).score(2026,new org.springframework.ui.ModelMap());return true;})&&denied(()->{context.getBean(com.ca.report.it.controller.QcTaskMessageController.class).index(new org.springframework.ui.ModelMap());return true;}));

                actor(1);
                check("RB10 maintenance admin retains system permissions but is not reviewer",()->scope.isSystemAdmin()&&scope.isGroupAdmin()&&!scope.isReviewer()&&SecurityUtils.getSubject().isPermitted("system:user:list")&&denied(()->{scope.checkReviewRole();return true;}));
                check("RB11 maintenance admin may inspect configuration and material",()->config.org(org)!=null&&tasks.selectTaskById(main)!=null&&Boolean.TRUE.equals(submissions.getFillData(main).get("forceReadOnly"))&&!Boolean.TRUE.equals(submissions.getFillData(main).get("canSubmit"))&&!Boolean.TRUE.equals(submissions.getFillData(main).get("canWithdraw")));
                check("RB12 maintenance task list has no submit or withdraw actions",()->tasks.selectTaskList(new QcTask()).stream().allMatch(t->!Boolean.TRUE.equals(t.isCanSubmit())&&!Boolean.TRUE.equals(t.isCanWithdraw())));
                check("RB13 maintenance admin cannot submit/withdraw/assign",()->denied(()->{submissions.submit(main,"{}",key(),revision(main));return true;})&&denied(()->{submissions.withdraw(main,1L,revision(main));return true;})&&denied(()->{assignment.save(org,List.of());return true;}));
                check("RB14 maintenance navigation excludes review and assignment",()->context.getBean(ISysMenuService.class).selectMenusByUser(com.ruoyi.common.utils.ShiroUtils.getSysUser()).stream().flatMap(m->m.getChildren().stream()).noneMatch(m->Set.of("/qc/review","/qc/assign").contains(m.getUrl())));

                actor(leader);
                check("RB15 leader retains both explicit institutions and no other scope",()->scope.managedOrgs().size()==2&&tasks.selectTaskById(main)!=null&&tasks.selectTaskById(boundSecond)!=null&&denied(()->{tasks.selectTaskById(unbound);return true;}));
                check("RB16 leader can assign bound institutions and fill on behalf",()->assignment.selectableOrgs().size()==2&&assignment.pageData(second)!=null&&Boolean.TRUE.equals(submissions.getFillData(main).get("canSubmit"))&&denied(()->{assignment.pageData(outside);return true;}));
                check("RB17 leader cannot maintain global configuration or review",()->denied(()->{config.org(org);return true;})&&denied(()->{scope.checkReviewRole();return true;}));

                actor(filler);
                check("RB18 filler may read/write only own assigned institution task",()->tasks.selectTaskById(main)!=null&&Boolean.TRUE.equals(submissions.getFillData(main).get("canSubmit"))&&denied(()->{tasks.selectTaskById(sameOther);return true;})&&denied(()->{tasks.selectTaskById(boundSecond);return true;}));
                check("RB19 filler cannot assign/configure/review",()->denied(()->{assignment.pageData(org);return true;})&&denied(()->{config.org(org);return true;})&&denied(()->{scope.checkReviewRole();return true;}));

                db.update("insert ignore into sys_user_role(user_id,role_id) values(?,?)",leader,reviewerRole);actor(leader);
                check("RB20 mixed-role reviewer has only effective reviewer role",()->scope.isReviewer()&&SecurityUtils.getSubject().hasRole("qc_admin")&&!SecurityUtils.getSubject().hasRole("qc_leader")&&number("select count(*) from sys_user_role ur join sys_role r on r.role_id=ur.role_id where ur.user_id=? and r.role_key='qc_leader'",leader)==1);
                check("RB21 mixed-role reviewer cannot inherit institutional authority",()->scope.managedOrgs().isEmpty()&&!scope.canReadOrg(org)&&!scope.canManageOrg(org)&&denied(()->{assignment.pageData(org);return true;})&&denied(()->{submissions.getFillData(main);return true;}));
                check("RB22 mixed-role menu and permissions remain review-only",()->menuOnlyReview(leader)&&!SecurityUtils.getSubject().isPermitted("qc:assign:view")&&!SecurityUtils.getSubject().isPermitted("qc:task:submit"));
                var query=new SysMenu();query.getParams().put("userId",leader);
                check("RB23 alternate menu-list API cannot expose mixed-role tools",()->context.getBean(SysMenuMapper.class).selectMenuListByUserId(query).stream().allMatch(RoleBoundaryProbe::allowedMenu));
                actor(1);
                check("RB24 mixed-role reviewer excluded from leader and filler candidates",()->config.leaderCandidates().stream().noneMatch(m->((Number)m.get("userId")).longValue()==leader)&&context.getBean(QcAssignmentMapper.class).selectUsersByDept(number("select dept_id from sys_user where user_id=?",leader)).stream().noneMatch(m->((Number)m.get("user_id")).longValue()==leader));
                db.update("insert ignore into sys_user_role(user_id,role_id) values(1,?)",reviewerRole);actor(1);
                check("RB25 even reviewer membership cannot let maintenance admin adjudicate",()->scope.isSystemAdmin()&&!scope.isReviewer()&&denied(()->{scope.checkReviewRole();return true;}));

                actor(ops);
                check("RB26 explicit nonroot operations role can maintain but has no wildcard",()->scope.isSystemAdmin()&&!scope.isReviewer()&&SecurityUtils.getSubject().hasRole("qc_ops")&&SecurityUtils.getSubject().isPermitted("system:user:list")&&!SecurityUtils.getSubject().isPermitted("unmapped:module:remove")&&!SecurityUtils.getSubject().isPermitted("qc:review:view")&&!SecurityUtils.getSubject().isPermitted("qc:assign:save"));
                check("RB27 nonroot operations configuration and material are read-only for business",()->config.org(org)!=null&&Boolean.TRUE.equals(submissions.getFillData(main).get("forceReadOnly"))&&!Boolean.TRUE.equals(submissions.getFillData(main).get("canSubmit"))&&tasks.selectTaskList(new QcTask()).stream().allMatch(t->!t.isCanSubmit()&&!t.isCanWithdraw()));
                check("RB28 nonroot operations cannot fill assign review or maintain ledger",()->denied(()->{submissions.submit(main,"{}",key(),revision(main));return true;})&&denied(()->{assignment.save(org,List.of());return true;})&&denied(()->{scope.checkReviewRole();return true;})&&denied(()->{ledger.add(Map.of("orgId",org,"problem","ops must not edit"));return true;}));
                check("RB29 nonroot operations menus exclude QC business actions",()->context.getBean(SysMenuMapper.class).selectMenuAllByUserId(ops).stream().noneMatch(m->Set.of("/qc/review","/qc/assign").contains(m.getUrl())||Set.of("qc:task:fill","qc:task:submit","qc:zgzl:add","qc:zgzl:edit","qc:zgzl:close").contains(m.getPerms())));
                db.update("insert ignore into sys_user_role(user_id,role_id) values(?,?)",ops,reviewerRole);
                context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();
                check("RB30 fresh review membership blocks cached operations identity",()->scope.isReviewer()&&!scope.isSystemAdmin()&&denied(()->{config.org(org);return true;}));
                actor(ops);
                check("RB31 mixed ops/reviewer resolves only to reviewer",()->scope.isReviewer()&&!scope.isSystemAdmin()&&SecurityUtils.getSubject().hasRole("qc_admin")&&!SecurityUtils.getSubject().hasRole("qc_ops")&&!SecurityUtils.getSubject().isPermitted("system:user:list")&&menuOnlyReview(ops));
                db.update("delete from sys_user_role where user_id=? and role_id=?",ops,reviewerRole);
                db.update("update sys_role set status='1' where role_id=?",opsRole);actor(ops);
                check("RB32 disabled operations role cannot maintain configuration",()->!scope.isSystemAdmin()&&!SecurityUtils.getSubject().hasRole("qc_ops")&&denied(()->{config.org(org);return true;}));
                db.update("update sys_role set status='0' where role_id=?",opsRole);clear();

                db.update("update sys_role set status='1' where role_id=?",reviewerRole);actor(leader);
                check("RB33 disabled review role grants no effective review authority",()->!scope.isReviewer()&&!SecurityUtils.getSubject().hasRole("qc_admin")&&SecurityUtils.getSubject().hasRole("qc_leader")&&context.getBean(ISysRoleService.class).selectRoleKeys(leader).equals(Set.of("qc_leader")));
                db.update("update sys_role set status='0',del_flag='2' where role_id=?",reviewerRole);actor(leader);
                check("RB34 deleted review role grants no effective review authority",()->!scope.isReviewer()&&!SecurityUtils.getSubject().hasRole("qc_admin")&&SecurityUtils.getSubject().hasRole("qc_leader"));
            }catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();}});
            clear();check("RB35 all fixture rows, bindings and role mutations rolled back",()->before.equals(baseline()));
        }finally {
            Files.writeString(root.resolve(".local/role-boundary-results-20261204.json"),results.toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
        System.out.println("SUMMARY "+results.size()+" role boundary checks passed");
    }
}
