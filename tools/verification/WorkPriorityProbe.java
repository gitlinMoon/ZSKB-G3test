import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;

/** Actual MySQL/Controller order and paging; all fixtures roll back. */
public class WorkPriorityProbe extends SubmissionVersionProbe {
    record Expected(long id,long org,int priority,String due,String submitted) {}
    static final String[] STATES={"待填报","待重报","待复核","已提交","已计分","已逾期"};
    static List<Expected> expected=new ArrayList<>();
    static String label="2030-sort-"+System.currentTimeMillis();
    static long itemId;
    static long add(long org,int rank,String due,String time)throws Exception {
        String key=label+"-"+expected.size();
        db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,form_id,?,'排序验证',?,?,? from qc_it_item where item_id=?",org,key,due,rank<6?STATES[rank]:"未知状态",filler,itemId);
        long id=number("select task_id from qc_it_task where period_key=?",key);
        db.update("insert into qc_it_submission(task_id,form_version,values_json,status,submitted_by,submitted_time,submit_source,version_no) values(?,1,'{}','已打回',?,'2029-01-01','web',1)",id,filler);
        long source=number("select sub_id from qc_it_submission where task_id=?",id);
        db.update("insert into qc_it_review(sub_id,reviewer_id,conclusion,deduct_amount,return_for_correction,return_reason,correction_requirement) values(?,?,'通过',0,1,'排序夹具','排序夹具')",source,admin);
        long review=number("select review_id from qc_it_review where sub_id=?",source);
        db.update("insert into qc_it_task_message(task_id,sub_id,review_id,recipient_at_issue,created_by,create_time) values(?,?,?,?,?,?)",id,source,review,filler,admin,"2029-12-31");
        db.update("insert into qc_it_submission(task_id,form_version,values_json,status,submitted_by,submitted_time,submit_source,version_no) values(?,1,'{}','待复核',?,?, 'web',2)",id,filler,time);
        expected.add(new Expected(id,org,rank,due,time));return id;
    }
    static void request(int page,int size){
        var params=Map.of("pageNum",String.valueOf(page),"pageSize",String.valueOf(size));
        var request=(jakarta.servlet.http.HttpServletRequest)java.lang.reflect.Proxy.newProxyInstance(WorkPriorityProbe.class.getClassLoader(),new Class[]{jakarta.servlet.http.HttpServletRequest.class},(proxy,method,args)->"getParameter".equals(method.getName())?params.get((String)args[0]):null);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
    static List<Long> taskIds(List<QcTask> rows){return rows.stream().map(QcTask::getTaskId).toList();}
    static List<Long> messageIds(List<Map<String,Object>> rows){return rows.stream().map(m->((Number)m.get("taskId")).longValue()).filter(id->expected.stream().anyMatch(x->x.id()==id)).toList();}
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));
            if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            itemId=number("select item_id from qc_it_item where code='QDB'");user(admin);
            long low=number("select min(org_id) from qc_it_org where status='0'"),high=number("select max(org_id) from qc_it_org where status='0'");
            long tasksBefore=number("select count(*) from qc_it_task"),subsBefore=number("select count(*) from qc_it_submission"),messagesBefore=number("select count(*) from qc_it_task_message");
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{
                try {
                    // Insert in reverse priority and contradictory time order to expose the old SQL.
                    for(long org:List.of(high,low))for(int rank=5;rank>=0;rank--){
                        add(org,rank,"2030-01-10","2030-01-09 18:00:00");
                        add(org,rank,"2030-01-02","2030-01-01 08:00:00");
                        add(org,rank,"2030-01-02","2030-01-01 20:00:00");
                    }
                    add(low,1,"2030-01-02",null);
                    add(low,1,"2030-01-02","2030-01-01 20:00:00");
                    add(low,6,"2020-01-01","2030-01-01 20:00:00");
                    var comparator=Comparator.comparingLong(Expected::org).thenComparingInt(Expected::priority).thenComparing(Expected::due).thenComparing(Expected::submitted,Comparator.nullsLast(Comparator.reverseOrder())).thenComparingLong(Expected::id);
                    var sorted=expected.stream().sorted(comparator).toList();var wanted=sorted.stream().map(Expected::id).toList();
                    QcTask query=new QcTask();query.setPeriodKey(label);
                    var actual=context.getBean(QcTaskMapper.class).selectTaskList(query);
                    check("S01 task order covers org status deadline submit time and stable ties",()->taskIds(actual).equals(wanted));
                    check("S02 organization ID takes precedence over a more urgent status elsewhere",()->actual.get(0).getOrgId()==low&&actual.get(actual.size()-1).getOrgId()==high);
                    var states=actual.stream().filter(t->t.getOrgId()==low).map(QcTask::getStatus).distinct().toList();
                    check("S03 all six status priorities and unknown fallback",()->states.equals(List.of("待填报","待重报","待复核","已提交","已计分","已逾期","未知状态")));
                    var reminderQuery=new HashMap<String,Object>();reminderQuery.put("userId",admin);
                    var reminders=context.getBean(QcTaskMessageMapper.class).selectMessages(reminderQuery);
                    check("S04 reminder uses current task priority and latest submission time",()->messageIds(reminders).equals(wanted));
                    var reviews=context.getBean(IQcReviewService.class).selectReviewList(Map.of("q","all"));
                    check("S05 review queue uses the same work priority",()->messageIds(reviews).equals(wanted));
                    check("S05b pending review follows task status filter",()->messageIds(context.getBean(IQcReviewService.class).selectReviewList(Map.of("q","pending"))).equals(sorted.stream().filter(e->e.priority()==2).map(Expected::id).toList()));
                    List<Long> pagedTasks=new ArrayList<>();
                    for(int page=1;page<=8;page++){
                        request(page,5);QcTask filter=new QcTask();filter.setPeriodKey(label);
                        var result=context.getBean(com.ca.report.it.controller.QcTaskController.class).list(filter);
                        if(result.getTotal()!=expected.size())throw new AssertionError("Task count");
                        for(Object row:result.getRows())pagedTasks.add(((QcTask)row).getTaskId());
                    }
                    check("S06 task Controller paging preserves full order without duplicates",()->pagedTasks.equals(wanted)&&new HashSet<>(pagedTasks).size()==wanted.size());
                    var allMessages=context.getBean(QcTaskMessageService.class).selectMessages(false,false);
                    List<Long> pagedMessages=new ArrayList<>();
                    for(int page=1;page<=(allMessages.size()+4)/5;page++){
                        request(page,5);var result=context.getBean(com.ca.report.it.controller.QcTaskMessageController.class).list(false);
                        if(result.getTotal()!=allMessages.size())throw new AssertionError("Message count");
                        for(Object raw:result.getRows())pagedMessages.add(((Number)((Map<?,?>)raw).get("messageId")).longValue());
                    }
                    check("S07 message Controller paging preserves full order without duplicates",()->pagedMessages.equals(allMessages.stream().map(m->((Number)m.get("messageId")).longValue()).toList())&&new HashSet<>(pagedMessages).size()==allMessages.size());
                    var early=sorted.stream().filter(e->e.org()==low&&e.priority()==1&&e.due().equals("2030-01-02")).toList();
                    check("S08 null submission times follow submitted records within equal priority",()->early.get(early.size()-1).submitted()==null);
                }catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();RequestContextHolder.resetRequestAttributes();com.github.pagehelper.PageHelper.clearPage();}
            });
            check("S09 all fixture tasks submissions reviews and notices roll back",()->tasksBefore==number("select count(*) from qc_it_task")&&subsBefore==number("select count(*) from qc_it_submission")&&messagesBefore==number("select count(*) from qc_it_task_message")&&number("select count(*) from qc_it_task where period_key like concat(?,'%')",label)==0);
        }finally{
            Files.writeString(root.resolve(".local/work-priority-results-20261202.json"),results.toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
        System.out.println("SUMMARY "+results.size()+" work-priority checks passed");
    }
}
