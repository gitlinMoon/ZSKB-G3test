import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.math.BigDecimal;
import java.io.*;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.apache.shiro.subject.*;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.service.ISysUserService;
import com.ruoyi.system.service.ISysConfigService;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;
import org.springframework.web.multipart.MultipartFile;

/** Real Spring/MySQL checks. Only the explicitly retained verification DB is allowed. */
public class SubmissionVersionProbe {
    static ConfigurableApplicationContext context;
    static JdbcTemplate db;
    static IQcSubmissionService submissions;
    static IQcReviewService reviews;
    static IQcScoringService scoring;
    static final JSONArray results = new JSONArray();
    static long org, filler, other, admin;
    static String prefix="2026-v"+System.currentTimeMillis()+"-";
    interface Check { boolean run() throws Exception; }
    static void check(String id,Check action) throws Exception {
        boolean pass=action.run();results.add(Map.of("check",id,"passed",pass));
        System.out.println((pass?"PASS ":"FAIL ")+id);
        if(!pass)throw new AssertionError(id);
    }
    static boolean denied(Check action) throws Exception {
        try { action.run();return false; }catch(ServiceException|org.apache.shiro.authz.AuthorizationException e){return true;}
    }
    static long number(String sql,Object... args){return db.queryForObject(sql,Long.class,args);}
    static String text(String sql,Object... args){return db.queryForObject(sql,String.class,args);}
    static void user(long id){
        ThreadContext.unbindSubject();
        var u=context.getBean(ISysUserService.class).selectUserById(id);
        var manager=context.getBean(org.apache.shiro.mgt.SecurityManager.class);
        ThreadContext.bind(new Subject.Builder(manager).principals(new SimplePrincipalCollection(u,"UserRealm")).authenticated(true).buildSubject());
    }
    static long revision(long task){return number("select row_revision from qc_it_task where task_id=?",task);}
    static long task(String label,int days){
        return task(label,days,"QDB");
    }
    static long task(String label,int days,String code){
        String period=prefix+Integer.toUnsignedString(label.hashCode(),36);
        db.update("insert into qc_it_task(org_id,item_id,form_id,period_key,batch,due_date,status,assignee_id) select ?,item_id,form_id,?,'verification',date_add(curdate(),interval ? day),'待填报',? from qc_it_item where code=?",org,period,days,filler,code);
        return number("select task_id from qc_it_task where period_key=?",period);
    }
    static long upload(long task) throws Exception {
        return upload(task,"report");
    }
    static long upload(long task,String fieldKey) throws Exception {
        MultipartFile file=new MultipartFile(){
            final byte[] data="version regression fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            public String getName(){return "file";} public String getOriginalFilename(){return "version-probe.txt";}
            public String getContentType(){return "text/plain";} public boolean isEmpty(){return false;}
            public long getSize(){return data.length;} public byte[] getBytes(){return data;}
            public InputStream getInputStream(){return new ByteArrayInputStream(data);}
            public void transferTo(File dest)throws IOException{Files.write(dest.toPath(),data);}
        };
        return context.getBean(QcAttachmentService.class).upload(file,fieldKey,task).getAttId();
    }
    static String material(long attachment,int closed){return JSONObject.of("total",10,"closed",closed,"report",JSONArray.of(attachment)).toJSONString();}
    static String key(){return UUID.randomUUID().toString();}
    static long submit(long task,long att,int closed){return ((Number)submissions.submit(task,material(att,closed),key(),revision(task)).get("subId")).longValue();}
    static JSONArray deductions(long task){return JSON.parseArray(text("select deduct_json from qc_it_score_detail where org_id=? and item_id=(select item_id from qc_it_task where task_id=?) and year=2026",org,task));}
    static BigDecimal points(long task,String type){
        String period=text("select period_key from qc_it_task where task_id=?",task);BigDecimal sum=BigDecimal.ZERO;
        for(Object raw:deductions(task)){
            JSONObject d=(JSONObject)raw;
            if(period.equals(d.getString("period"))&&(type==null||type.equals(d.getString("type"))))sum=sum.add(d.getBigDecimal("points"));
        }return sum;
    }
    static List<String> race(long actorA,Check a,long actorB,Check b)throws Exception{
        var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
        try{
            List<Future<String>> futures=new ArrayList<>();
            for(var call:List.of(Map.entry(actorA,a),Map.entry(actorB,b)))futures.add(pool.submit(()->{
                user(call.getKey());try{gate.await();call.getValue().run();return "OK";}
                catch(ServiceException e){return "DENIED";}finally{ThreadContext.unbindSubject();}
            }));
            gate.countDown();return List.of(futures.get(0).get(30,TimeUnit.SECONDS),futures.get(1).get(30,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}
    }
    static com.ruoyi.common.core.page.TableDataInfo page(int number){
        var params=Map.of("pageNum",String.valueOf(number),"pageSize","2");
        var request=(jakarta.servlet.http.HttpServletRequest)java.lang.reflect.Proxy.newProxyInstance(
                SubmissionVersionProbe.class.getClassLoader(),new Class[]{jakarta.servlet.http.HttpServletRequest.class},
                (proxy,method,args)->"getParameter".equals(method.getName())?params.get((String)args[0]):null);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try{return context.getBean(com.ca.report.it.controller.QcTaskController.class).list(new QcTask());}
        finally{RequestContextHolder.resetRequestAttributes();com.github.pagehelper.PageHelper.clearPage();}
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        String originalForm=null;int originalVersion=0;Long insertedConfig=null;
        try{
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));
            if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            if(number("select count(*) from information_schema.columns where table_schema=database() and table_name='qc_it_submission' and column_name='version_no'")!=1)throw new IllegalStateException("Apply candidate migration to test DB first");
            org=number("select org_id from qc_it_org where org_code='CA011'");
            filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            other=number("select user_id from sys_user where login_name='verify_a_other'");
            admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            submissions=context.getBean(IQcSubmissionService.class);reviews=context.getBean(IQcReviewService.class);scoring=context.getBean(IQcScoringService.class);
            user(filler);
            if(args.length==1&&"--legacy-only".equals(args[0])){
                long legacyAuto=number("select min(s.sub_id) from qc_it_submission s join qc_it_task t on t.task_id=s.task_id where s.form_snapshot_json is null and s.status='自动计分' and t.assignee_id=? and t.due_date>=curdate()",filler);
                long legacyTaskId=number("select task_id from qc_it_submission where sub_id=?",legacyAuto);
                check("39 migrated automatic material remains resubmittable before deadline",()->Boolean.TRUE.equals(submissions.getFillData(legacyTaskId).get("canSubmit")));
                user(admin);check("40 migrated automatic material cannot be reviewed as pending",()->denied(()->{reviews.confirm(legacyAuto,"通过",null,null,null);return true;}));
                System.out.println("SUMMARY "+results.size()+" legacy checks passed");
                return;
            }
            long main=task("main",20),att=upload(main);String firstKey=key(),firstValues=material(att,8);
            var first=submissions.submit(main,firstValues,firstKey,0L);long s1=((Number)first.get("subId")).longValue();
            check("01 B submission enters review with v1 and snapshots",()->"待复核".equals(first.get("taskStatus"))&&number("select version_no from qc_it_submission where sub_id=?",s1)==1&&text("select form_snapshot_json from qc_it_submission where sub_id=?",s1)!=null);
            check("02 identical retry returns existing version despite old revision",()->Boolean.TRUE.equals(submissions.submit(main,firstValues,firstKey,0L).get("replayed"))&&number("select count(*) from qc_it_submission where task_id=?",main)==1);
            check("03 request-key payload conflict rejected",()->denied(()->{submissions.submit(main,material(att,7),firstKey,0L);return true;}));
            check("04 pending material cannot be overwritten",()->denied(()->{submit(main,att,7);return true;})&&text("select values_json from qc_it_submission where sub_id=?",s1).contains("8"));
            check("05 stale task revision cannot withdraw",()->denied(()->{submissions.withdraw(main,s1,0L);return true;}));
            submissions.withdraw(main,s1,revision(main));
            check("06 withdrawal retains material and actor",()->"已撤回".equals(text("select status from qc_it_submission where sub_id=?",s1))&&number("select withdrawn_by from qc_it_submission where sub_id=?",s1)==filler);
            user(admin);check("07 withdrawn version cannot be reviewed",()->denied(()->{reviews.confirm(s1,"通过",null,null,null);return true;}));
            user(filler);long s2=submit(main,att,7);
            check("08 resubmission inserts v2 without moving old attachment",()->s1!=s2&&number("select version_no from qc_it_submission where sub_id=?",s2)==2&&number("select biz_id from qc_it_attachment where att_id=?",att)==s1&&number("select count(*) from qc_it_submission_attachment where att_id=?",att)==2);
            check("09 one task does not duplicate list or year counts",()->context.getBean(IQcTaskService.class).selectTaskList(new QcTask()).stream().filter(t->t.getTaskId()==main).count()==1&&context.getBean(QcSubmissionMapper.class).countYearBatches(org,number("select item_id from qc_it_task where task_id=?",main),text("select period_key from qc_it_task where task_id=?",main)).stream().mapToLong(m->((Number)m.get("cnt")).longValue()).sum()==1);
            user(other);check("10 another filler cannot read history or attachment",()->denied(()->{submissions.history(main);return true;})&&denied(()->{context.getBean(QcAttachmentService.class).resolveForDownload(att);return true;}));
            user(admin);reviews.confirm(s2,"扣分",new BigDecimal("0.5"),"version fixture",null);
            user(filler);long s3=submit(main,att,6);
            check("11 pending replacement preserves old effective deduction",()->points(main,"review").compareTo(new BigDecimal("0.5"))==0);
            check("12 old verdict version no longer in current review queue",()->reviewsDeniedForFiller());
            user(admin);check("13 superseded version cannot be reviewed again",()->denied(()->{reviews.confirm(s2,"通过",null,null,null);return true;}));
            reviews.confirm(s3,"通过",null,null,null);
            check("14 new pass replaces old deduction and preserves old verdict",()->points(main,null).signum()==0&&number("select count(*) from qc_it_review where sub_id in (?,?)",s2,s3)==2);
            user(filler);check("15 all material versions remain distinct",()->submissions.history(main).size()==3&&text("select values_json from qc_it_submission where sub_id=?",s1).equals(firstValues));
            originalForm=text("select form_json from qc_it_form_def where form_id='F_QDB'");originalVersion=(int)number("select version from qc_it_form_def where form_id='F_QDB'");
            var changed=JSON.parseObject(originalForm);changed.getJSONArray("fields").add(JSONObject.of("key","new_optional_note","type","text","label","new config","required",false));
            db.update("update qc_it_form_def set form_json=?,version=version+1 where form_id='F_QDB'",changed.toJSONString());
            check("16 historical snapshot survives current form edits",()->!submissions.getFillData(main,s1,false).get("formJson").toString().contains("new_optional_note")&&submissions.getFillData(main,null,true).get("formJson").toString().contains("new_optional_note"));
            long elsewhere=task("elsewhere",20),otherAtt=upload(elsewhere);
            check("17 unlinked attachment from another task is rejected",()->denied(()->{submit(main,otherAtt,5);return true;})&&number("select count(*) from qc_it_submission where task_id=?",main)==3);
            check("18 unrelated version ID cannot be opened",()->denied(()->{submissions.getFillData(elsewhere,s1,false);return true;}));
            long retryTask=task("same-key-race",20),retryAtt=upload(retryTask);String retryKey=key(),retryValues=material(retryAtt,8);
            check("19 simultaneous identical requests create one version",()->{
                var outcomes=race(filler,()->{submissions.submit(retryTask,retryValues,retryKey,0L);return true;},filler,()->{submissions.submit(retryTask,retryValues,retryKey,0L);return true;});
                return outcomes.equals(List.of("OK","OK"))&&number("select count(*) from qc_it_submission where task_id=?",retryTask)==1;
            });
            long staleTask=task("different-key-race",20),staleAtt=upload(staleTask);
            check("20 simultaneous different requests reject the stale page",()->{
                var outcomes=race(filler,()->{submissions.submit(staleTask,material(staleAtt,8),key(),0L);return true;},filler,()->{submissions.submit(staleTask,material(staleAtt,7),key(),0L);return true;});
                return Collections.frequency(outcomes,"OK")==1&&Collections.frequency(outcomes,"DENIED")==1&&number("select count(*) from qc_it_submission where task_id=?",staleTask)==1;
            });
            long raceTask=task("withdraw-review-race",20),raceSub=submit(raceTask,upload(raceTask),8),raceRev=revision(raceTask);
            check("21 concurrent withdrawal and review have only one winner",()->{
                var outcomes=race(filler,()->{submissions.withdraw(raceTask,raceSub,raceRev);return true;},admin,()->{reviews.confirm(raceSub,"通过",null,null,null);return true;});
                return Collections.frequency(outcomes,"OK")==1&&Collections.frequency(outcomes,"DENIED")==1;
            });
            long scoreA=task("score-race-a",20),scoreB=task("score-race-b",20);
            long subA=submit(scoreA,upload(scoreA),8),subB=submit(scoreB,upload(scoreB),8);
            check("22 different-period concurrent verdicts preserve both deductions",()->{
                var outcomes=race(admin,()->{reviews.confirm(subA,"扣分",new BigDecimal("0.5"),"race A",null);return true;},admin,()->{reviews.confirm(subB,"扣分",new BigDecimal("0.5"),"race B",null);return true;});
                return outcomes.equals(List.of("OK","OK"))&&points(scoreA,"review").compareTo(new BigDecimal("0.5"))==0&&points(scoreB,"review").compareTo(new BigDecimal("0.5"))==0;
            });
            long late=task("late",-1),lateItem=number("select item_id from qc_it_task where task_id=?",late);
            scoring.appendDeduct(org,lateItem,2026,text("select period_key from qc_it_task where task_id=?",late),"verification","missing fixture",new BigDecimal("0.6"),"auto","period");
            long lateSub=submit(late,upload(late),8);
            check("23 late first submission retains missing deduction pending review",()->points(late,"period").compareTo(new BigDecimal("0.6"))==0);
            check("24 deadline blocks withdrawal",()->denied(()->{submissions.withdraw(late,lateSub,revision(late));return true;}));
            user(admin);reviews.confirm(lateSub,"扣分",new BigDecimal("0.5"),"late verdict",null);
            check("25 completed late verdict replaces missing deduction",()->points(late,"period").signum()==0&&points(late,"review").compareTo(new BigDecimal("0.5"))==0);
            user(filler);check("26 deadline blocks resubmission even after review",()->denied(()->{submit(late,lateSub,8);return true;}));
            long leader=number("select user_id from sys_user where login_name='verify_a_leader'");
            user(leader);long proxy=submit(main,att,5);
            check("30 leader proxy saves actual actor and history names",()->number("select submitted_by from qc_it_submission where sub_id=?",proxy)==leader&&submissions.history(main).get(0).getSubmittedByName()!=null);
            user(filler);check("31 assigned filler still reads leader material",()->context.getBean(QcAttachmentService.class).resolveForDownload(att)!=null);
            long foreignTask=number("select min(task_id) from qc_it_task where org_id<>?",org);
            check("32 cross-org history remains denied",()->denied(()->{submissions.history(foreignTask);return true;}));
            long automatic=task("automatic",20,"RQJS"),roleList=upload(automatic,"rqjs_list");
            String roleValues=JSONObject.of("rqjs_roles",2,"rqjs_clean",0,"rqjs_major",true,"rqjs_list",JSONArray.of(roleList)).toJSONString();
            long autoSub=((Number)submissions.submit(automatic,roleValues,key(),0L).get("subId")).longValue();
            check("33 automatic version is finalized and records training deduction",()->"自动计分".equals(text("select status from qc_it_submission where sub_id=?",autoSub))&&points(automatic,"submit").compareTo(new BigDecimal("0.4"))==0);
            user(admin);check("34 finalized automatic version cannot be manually adjudicated",()->denied(()->{reviews.confirm(autoSub,"通过",null,null,null);return true;}));
            user(filler);long training=upload(automatic,"rqjs_train");var roleWithTraining=JSON.parseObject(roleValues);roleWithTraining.put("rqjs_train",JSONArray.of(training));
            submissions.submit(automatic,roleWithTraining.toJSONString(),key(),revision(automatic));
            check("35 automatic resubmission replaces deduction and preserves v1 material",()->points(automatic,null).signum()==0&&number("select count(*) from qc_it_submission where task_id=?",automatic)==2&&context.getBean(QcAttachmentService.class).resolveForDownload(roleList)!=null);
            check("36 historical verdict reason remains available",()->submissions.getFillData(main,s2,false).get("reviews").toString().contains("version fixture"));
            long annual=task("annual",20),annualAtt=upload(annual);
            if(number("select count(*) from sys_config where config_key='qc.annual.submitDeadline.2026'")==0){
                db.update("insert into sys_config(config_name,config_key,config_value,config_type,create_by,create_time) values('version test annual deadline','qc.annual.submitDeadline.2026',date_sub(curdate(),interval 1 day),'N','version-probe',now())");
                insertedConfig=number("select config_id from sys_config where config_key='qc.annual.submitDeadline.2026'");
                context.getBean(ISysConfigService.class).resetConfigCache();
                check("27 configured annual deadline blocks first submission",()->denied(()->{submit(annual,annualAtt,8);return true;}));
                user(admin);long pending=number("select sub_id from qc_it_submission where task_id=?",retryTask);
                check("28 annual deadline does not block previously submitted review",()->{reviews.confirm(pending,"通过",null,null,null);return true;});
            }
            user(admin);
            long legacySub=number("select min(sub_id) from qc_it_submission where form_snapshot_json is null");
            long legacyTask=number("select task_id from qc_it_submission where sub_id=?",legacySub);
            check("29 legacy records explicitly lack historical snapshots",()->Boolean.TRUE.equals(submissions.getFillData(legacyTask,legacySub,false).get("legacySnapshot")));
            user(filler);var firstPage=page(1);var secondPage=page(2);
            check("37 scoped controller page size and count stay correct",()->firstPage.getRows().size()==2&&firstPage.getTotal()==number("select count(*) from qc_it_task where org_id=? and assignee_id=?",org,filler));
            check("38 next page contains different tasks",()->secondPage.getRows().size()==2&&firstPage.getRows().stream().map(x->((QcTask)x).getTaskId()).noneMatch(id->secondPage.getRows().stream().anyMatch(x->((QcTask)x).getTaskId().equals(id))));
        }finally{
            if(db!=null&&originalForm!=null)db.update("update qc_it_form_def set form_json=?,version=? where form_id='F_QDB'",originalForm,originalVersion);
            if(db!=null&&insertedConfig!=null){db.update("delete from sys_config where config_id=?",insertedConfig);context.getBean(ISysConfigService.class).resetConfigCache();}
            String output=args.length==1&&"--legacy-only".equals(args[0])?"submission-legacy-results-20261202.json":"submission-version-results-20261202.json";
            Files.writeString(root.resolve(".local/"+output),results.toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
        System.out.println("SUMMARY "+results.size()+" passed");
    }
    static boolean reviewsDeniedForFiller()throws Exception{return denied(()->{reviews.selectReviewList(Map.of("q","done"));return true;});}
}
