import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.math.BigDecimal;
import java.time.*;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.aop.framework.Advised;
import org.springframework.web.multipart.MultipartFile;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.config.RuoYiConfig;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.QcSamplingMapper;
import com.ca.report.it.service.*;

/** Real Spring/MySQL V2 cohort, assigned-review and attachment checks.
 * Every SQL fixture runs inside one explicitly rolled-back transaction. Own uploads
 * are removed afterwards. Never runs a scanner against somebody else's V2 tasks.
 * Uses authenticated Shiro test principals; not a browser/login-filter-chain test. */
public class WorkflowReviewProbe extends SubmissionVersionProbe {
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final LocalDate OPEN=LocalDate.of(2026,12,1),DUE=LocalDate.of(2026,12,10);
    static final String RULE="{\"version\":2,\"missing_submission\":{\"points\":0.75,\"reason\":\"本批无有效材料\"},\"checks\":[{\"op\":\"bool_false\",\"field\":\"answer\",\"per\":0.25,\"desc\":\"自报选否\"}]}";
    static final List<Path> ownFiles=new ArrayList<>();
    static final List<Long> ownTasks=new ArrayList<>(),ownUsers=new ArrayList<>();
    static final Map<Long,Long> proofs=new HashMap<>(),previousProofs=new HashMap<>();
    static final Map<Long,QcTaskFreeze> frozenByTask=new HashMap<>(),historyByOrg=new HashMap<>();
    static final Map<Long,Long> fillersByOrg=new HashMap<>();
    static final List<ClockBinding> clocks=new ArrayList<>();
    static String formId;
    static QcWorkflowService workflow;
    static QcSamplingService sampling;
    static QcSamplingMapper sampleMapper;
    static QcSampleReviewService assignedReview;
    static QcScopeService scope;
    static long orgA,orgB,reviewerA,reviewerB,mixed,disabledReviewer,leader;
    static final Map<Long,QcTaskFreeze> unrelatedItems=new HashMap<>();
    static final Map<Long,Long> futureTasks=new HashMap<>();
    static boolean transactionRolledBack;
    record ClockBinding(Object bean,Field field,Clock oldValue) { }
    record Target(long reviewId,long taskId,long freezeId,long reviewerId,long revision) { }
    static final class ResponseCapture implements InvocationHandler {
        final ByteArrayOutputStream body=new ByteArrayOutputStream();
        final Map<String,String> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        String contentType;
        final ServletOutputStream output=new ServletOutputStream(){
            public boolean isReady(){return true;}public void setWriteListener(WriteListener listener){}
            public void write(int value){body.write(value);}public void write(byte[] values,int offset,int count){body.write(values,offset,count);}
        };
        HttpServletResponse response(){return (HttpServletResponse)Proxy.newProxyInstance(HttpServletResponse.class.getClassLoader(),new Class<?>[]{HttpServletResponse.class},this);}
        public Object invoke(Object proxy,Method method,Object[] args){
            if(method.getName().equals("getOutputStream"))return output;
            if(method.getName().equals("setHeader")||method.getName().equals("addHeader")){headers.put((String)args[0],String.valueOf(args[1]));return null;}
            if(method.getName().equals("setContentType")){contentType=(String)args[0];return null;}
            if(method.getName().equals("getContentType"))return contentType;
            if(method.getReturnType()==boolean.class)return false;
            if(method.getReturnType()==int.class)return 0;
            if(method.getReturnType()==long.class)return 0L;
            return null;
        }
    }

    static java.util.Date date(LocalDate day){return java.util.Date.from(day.atStartOfDay(ZONE).toInstant());}
    static void bindClock(Object bean)throws Exception {
        Object target=bean;while(target instanceof Advised advised)target=advised.getTargetSource().getTarget();
        Field field=target.getClass().getDeclaredField("clock");field.setAccessible(true);
        clocks.add(new ClockBinding(target,field,(Clock)field.get(target)));
    }
    static void at(String instant)throws Exception {
        Clock value=Clock.fixed(Instant.parse(instant),ZoneOffset.UTC);
        for(var c:clocks)c.field().set(c.bean(),value);
    }
    static void clearMapperCache(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
    static void clearAuthorization(){context.getBean(com.ruoyi.framework.shiro.realm.UserRealm.class).clearAllCachedAuthorizationInfo();}
    static long userFixture(String suffix,long dept,String status,String... roles) {
        String login="v2r_"+UUID.randomUUID().toString().replace("-","").substring(0,12)+suffix;
        db.update("insert into sys_user(dept_id,login_name,user_name,status,del_flag,create_by) values(?,?,?,?,'0','v2-review-probe')",dept,login,login,status);
        long id=number("select user_id from sys_user where login_name=?",login);ownUsers.add(id);
        for(String role:roles)db.update("insert into sys_user_role(user_id,role_id) select ?,role_id from sys_role where role_key=? and status='0' and del_flag='0'",id,role);
        return id;
    }
    static void createFixtures() {
        long deptA=number("select dept_id from qc_it_org where org_id=?",orgA),deptB=number("select dept_id from qc_it_org where org_id=?",orgB);
        reviewerA=userFixture("a",deptA,"0","qc_admin");reviewerB=userFixture("b",deptA,"0","qc_admin");
        mixed=userFixture("m",deptA,"0","qc_admin","qc_leader","qc_filler");
        disabledReviewer=userFixture("d",deptA,"1","qc_admin");
        fillersByOrg.put(orgA,userFixture("f",deptA,"0","qc_filler"));
        fillersByOrg.put(orgB,userFixture("g",deptB,"0","qc_filler"));
        formId="F_V2R_"+UUID.randomUUID().toString().replace("-","").substring(0,10);
        String schema=JSONObject.of("fields",JSONArray.of(
            JSONObject.of("key","answer","label","是否符合","type","boolean","required",true),
            JSONObject.of("key","proof","label","证明截图","type","photo","required",true))).toJSONString();
        db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"V2抽样复核自有回归表单",schema);
    }
    static QcWorkflowTask config(long taskId,LocalDate due) {
        var c=new QcWorkflowTask();c.setTaskId(taskId);c.setWorkflowVersion(2);c.setAssessmentYear(2026);
        c.setOpeningDate(date(OPEN));c.setNormalDueDate(date(due));c.setLateEnabled(false);c.setGraceDays(0);
        c.setSourceKind("FORM");c.setPolicyVersion("V2");c.setInitialRuleJson(RULE);
        c.setFullScoreSnapshot(db.queryForObject("select i.score from qc_it_item i join qc_it_task t on t.item_id=i.item_id where t.task_id=?",BigDecimal.class,taskId));return c;
    }
    static long newTask(long orgId,String label,LocalDate due,String item) {
        org=orgId;filler=fillersByOrg.get(orgId);user(filler);
        long id=task(label,20,item);ownTasks.add(id);
        db.update("update qc_it_task set form_id=?,due_date=? where task_id=?",formId,java.sql.Date.valueOf(due),id);
        workflow.register(config(id,due));return id;
    }
    static long screenshot(long taskId)throws Exception {
        var output=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",output);byte[] payload=output.toByteArray();
        MultipartFile file=new MultipartFile(){
            public String getName(){return "file";}public String getOriginalFilename(){return "v2-review-probe.png";}
            public String getContentType(){return "image/png";}public boolean isEmpty(){return false;}public long getSize(){return payload.length;}
            public byte[] getBytes(){return payload;}public InputStream getInputStream(){return new ByteArrayInputStream(payload);}
            public void transferTo(File dest)throws IOException{Files.write(dest.toPath(),payload);}
        };
        var att=context.getBean(QcAttachmentService.class).upload(file,"proof",taskId);
        Path base=Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        if(!att.getFilePath().startsWith("/profile/"))throw new IllegalStateException("Unexpected probe upload prefix");
        Path own=base.resolve(att.getFilePath().substring("/profile/".length())).normalize();
        if(!own.startsWith(base))throw new IllegalStateException("Upload escaped probe profile");ownFiles.add(own);return att.getAttId();
    }
    static long material(long taskId,boolean keepPrevious)throws Exception {
        user(fillersByOrg.get(number("select org_id from qc_it_task where task_id=?",taskId)));
        if(keepPrevious){long first=screenshot(taskId);previousProofs.put(taskId,first);submissions.submit(taskId,JSONObject.of("answer",true,"proof",JSONArray.of(first)).toJSONString(),key(),revision(taskId));}
        long att=screenshot(taskId);proofs.put(taskId,att);
        return ((Number)submissions.submit(taskId,JSONObject.of("answer",false,"proof",JSONArray.of(att)).toJSONString(),key(),revision(taskId)).get("subId")).longValue();
    }
    static QcTaskFreeze freeze(long taskId){var f=workflow.freeze(taskId);frozenByTask.put(taskId,f);return f;}
    static String oldScores(){return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));}
    static String freezeState(long taskId){return JSON.toJSONString(db.queryForList("select * from qc_it_task_freeze where task_id=?",taskId));}
    static String poolState(long batchId){return JSON.toJSONString(db.queryForList("select task_id,freeze_id,eligible,selected from qc_it_sample_member where batch_id=? order by task_id",batchId));}
    static Target target(Map<String,Object> row){return new Target(((Number)row.get("reviewTaskId")).longValue(),((Number)row.get("taskId")).longValue(),((Number)row.get("freezeId")).longValue(),((Number)row.get("reviewerId")).longValue(),((Number)row.get("rowRevision")).longValue());}
    static long verdictRevision(long id){return number("select row_revision from qc_it_sample_review_task where review_task_id=?",id);}
    static BigDecimal effective(long id){return db.queryForObject("select effective_deduct from qc_it_sample_review_task where review_task_id=?",BigDecimal.class,id);}
    static void decide(Target t,String conclusion,String amount,String correctionReason,long revision,String request){assignedReview.decide(t.reviewId(),conclusion,amount==null?null:new BigDecimal(amount),"回归核验事实","回归备注",correctionReason,revision,request);}
    static void assertEmptyV2Area(){
        for(String table:List.of("qc_it_workflow_task","qc_it_task_freeze","qc_it_sample_batch","qc_it_sample_member","qc_it_sample_review_task"))
            if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing V2 business data: refusing global sampling/assignment probe: "+table);
    }
    static void runChecks(String originalScores)throws Exception {
        createFixtures();at("2026-12-05T04:00:00Z");
        user(1L);
        check("WR01 superadmin remains operations only and cannot enter assigned review",()->scope.isSystemAdmin()&&!scope.isReviewer()&&denied(()->{assignedReview.pageData();return true;}));
        check("WR02 superadmin can maintain institutions",()->{context.getBean(QcConfigService.class).org(orgA);return true;});
        user(leader);check("WR03 institution leader cannot enter review queue",()->denied(()->{assignedReview.list(new HashMap<>());return true;}));
        user(fillersByOrg.get(orgA));check("WR04 filler cannot enter review queue",()->denied(()->{assignedReview.pageData();return true;}));
        user(reviewerA);
        check("WR05 qc_admin is reviewer rather than groupwide operations admin",()->scope.isReviewer()&&!scope.isSystemAdmin()&&!scope.isGroupAdmin()&&!scope.canReadOrg(orgA)&&scope.managedOrgs().isEmpty());
        check("WR06 reviewer cannot maintain institutions or assign fillers",()->denied(()->{context.getBean(QcConfigService.class).org(orgA);return true;})&&denied(()->{context.getBean(QcAssignmentService.class).pageData(orgA);return true;}));
        check("WR07 reviewer cannot read ordinary task/score/message/ledger lists",()->
            denied(()->{context.getBean(IQcTaskService.class).selectTaskList(new QcTask());return true;})
            &&denied(()->{context.getBean(QcScoreBoardService.class).summary(2026,orgA);return true;})
            &&denied(()->{context.getBean(QcTaskMessageService.class).selectMessages(false,false);return true;})
            &&denied(()->{context.getBean(QcZgzlService.class).selectZgzlList(new QcZgzl());return true;}));
        user(disabledReviewer);check("WR07D disabled account cannot use cached role to open review queue",()->denied(()->{assignedReview.pageData();return true;}));
        user(mixed);check("WR08 mixed reviewer/filler/leader roles cannot restore business privileges",()->scope.isReviewer()&&!scope.canReadOrg(orgA)&&scope.managedOrgs().isEmpty()&&denied(()->{context.getBean(QcAssignmentService.class).pageData(orgA);return true;}));

        for(long oid:List.of(orgA,orgB)){long old=newTask(oid,"earlier-"+oid,DUE.minusDays(1),"MMSQ");material(old,false);}
        var wrongItemTasks=new HashSet<Long>();
        for(long oid:List.of(orgA,orgB)){long wrong=newTask(oid,"wrong-item-history-"+oid,DUE.minusDays(1),"QDB");material(wrong,false);wrongItemTasks.add(wrong);}
        for(long oid:List.of(orgA,orgB)){long future=newTask(oid,"future-history-"+oid,DUE.plusDays(1),"MMSQ");material(future,false);futureTasks.put(oid,future);}
        var candidates=new ArrayList<Long>();
        for(int i=0;i<12;i++){long t=newTask(i%2==0?orgA:orgB,"candidate-"+i,DUE,"MMSQ");material(t,true);candidates.add(t);}
        long ordinary=newTask(orgA,"mixed-own-assignment",DUE.plusDays(2),"MMSQ");
        db.update("update qc_it_task set assignee_id=? where task_id=?",mixed,ordinary);clearMapperCache();
        user(mixed);check("WR08A mixed reviewer cannot fill a task assigned to that same account",()->denied(()->{submissions.getFillData(ordinary);return true;}));
        user(1L);long sampleCandidate=candidates.get(0);
        check("WR08B operations admin can inspect but cannot submit/upload institutional materials",()->{
            var data=submissions.getFillData(sampleCandidate);
            return !Boolean.TRUE.equals(data.get("canSubmit"))
                &&denied(()->{screenshot(sampleCandidate);return true;})
                &&denied(()->{submissions.submit(sampleCandidate,JSONObject.of("answer",false,"proof",JSONArray.of(proofs.get(sampleCandidate))).toJSONString(),key(),revision(sampleCandidate));return true;});
        });
        long missing=newTask(orgA,"missing",DUE,"MMSQ");
        long withdrawn=newTask(orgB,"withdrawn",DUE,"MMSQ");long withdrawnSub=material(withdrawn,false);submissions.withdraw(withdrawn,withdrawnSub,revision(withdrawn));
        at("2026-12-11T04:00:00Z");
        for(long t:ownTasks){
            if(futureTasks.containsValue(t)||t==ordinary||t==missing)continue;
            var f=freeze(t);
            if(wrongItemTasks.contains(t))unrelatedItems.put(number("select org_id from qc_it_task where task_id=?",t),f);
            if(!candidates.contains(t)&&t!=withdrawn&&!wrongItemTasks.contains(t))historyByOrg.put(number("select org_id from qc_it_task where task_id=?",t),f);
        }
        var end=workflow.window(candidates.get(0)).getFinalEndAt();
        check("WR09 cohort cannot seal while any registered task lacks initial freeze",()->denied(()->{sampling.sampleCohort("V2",end);return true;})
                &&number("select count(*) from qc_it_sample_member m join qc_it_sample_batch b on b.batch_id=m.batch_id where b.policy_version='V2' and b.final_end_at=? and m.freeze_id is null and m.eligible is null and m.selected is null",end)==14
                &&number("select count(*) from qc_it_sample_review_task")==0);
        check("WR10 future cohort cannot sample before its final cutoff",()->denied(()->{sampling.sampleCohort("V2",workflow.window(futureTasks.get(orgA)).getFinalEndAt());return true;}));
        freeze(missing);
        var activeStatuses=db.queryForList("select distinct u.user_id,u.status from sys_user u join sys_user_role ur on ur.user_id=u.user_id join sys_role r on r.role_id=ur.role_id where r.role_key='qc_admin' and u.user_id<>1 and u.del_flag='0' and u.status='0'");
        for(var row:activeStatuses)db.update("update sys_user set status='1' where user_id=?",row.get("user_id"));
        var batch=sampling.sampleCohort("V2",end);long batchId=batch.getBatchId();
        check("WR11 global cohort records 14 tasks and samples ceil(12*60%)=8 material tasks",()->batch.getRegisteredSize()==14&&batch.getPopulationSize()==12&&batch.getSampleSize()==8&&"SEALED".equals(batch.getStatus())&&sampleMapper.selectMembers(batchId).size()==14);
        check("WR12 both institutions share one sealed global pool; missing/withdrawn never selected",()->number("select count(distinct org_id) from qc_it_sample_member where batch_id=?",batchId)==2&&number("select count(*) from qc_it_sample_member where batch_id=? and eligible=0 and selected=0",batchId)==2&&number("select count(*) from qc_it_sample_member where batch_id=? and selected=1",batchId)==8);
        check("WR13 no eligible reviewers creates pending-assignment tasks without losing sample",()->number("select count(*) from qc_it_sample_review_task where batch_id=? and status='PENDING_ASSIGNMENT' and reviewer_id is null",batchId)==8);
        String roster=poolState(batchId);Long seed=batch.getSeed();String hash=batch.getPopulationHash();
        var same=sampling.sampleCohort("V2",end);
        check("WR14 rerunning sealed cohort preserves batch, seed, pool hash and all selected members",()->Objects.equals(batch.getBatchId(),same.getBatchId())&&Objects.equals(seed,same.getSeed())&&Objects.equals(hash,same.getPopulationHash())&&roster.equals(poolState(batchId))&&number("select count(*) from qc_it_sample_review_task where batch_id=?",batchId)==8);
        for(var row:activeStatuses)db.update("update sys_user set status=? where user_id=?",row.get("status"),row.get("user_id"));clearAuthorization();clearMapperCache();
        int assigned=sampling.assignPending();
        check("WR15 system assigns all eight outstanding tasks to enabled dedicated reviewers",()->assigned==8&&number("select count(*) from qc_it_sample_review_task where batch_id=? and status='PENDING' and reviewer_id is not null",batchId)==8&&number("select count(*) from qc_it_sample_review_task where batch_id=? and reviewer_id in (1,?)",batchId,disabledReviewer)==0);
        check("WR16 assignment retry does not move already assigned work",()->{String before=JSON.toJSONString(db.queryForList("select review_task_id,reviewer_id from qc_it_sample_review_task where batch_id=? order by review_task_id",batchId));return sampling.assignPending()==0&&before.equals(JSON.toJSONString(db.queryForList("select review_task_id,reviewer_id from qc_it_sample_review_task where batch_id=? order by review_task_id",batchId)));});
        long lateTask;org=orgA;filler=fillersByOrg.get(orgA);user(filler);lateTask=task("after-seal-registration",20,"MMSQ");ownTasks.add(lateTask);db.update("update qc_it_task set form_id=?,due_date=? where task_id=?",formId,java.sql.Date.valueOf(DUE),lateTask);
        check("WR17 sealed cutoff rejects late registration instead of changing population",()->denied(()->{workflow.register(config(lateTask,DUE));return true;})&&workflow.window(lateTask)==null&&roster.equals(poolState(batchId)));

        user(mixed);
        check("WR17M mixed-role reviewer can access own assigned new-review tasks",()->{
            var mine=assignedReview.list(new HashMap<>());
            return !mine.isEmpty()&&mine.stream().allMatch(r->((Number)r.get("reviewerId")).longValue()==mixed)
                &&assignedReview.material(((Number)mine.get(0).get("reviewTaskId")).longValue()).get("reviewTask")!=null;
        });
        var allRows=sampleMapper.selectReviewList(new HashMap<>(Map.of("reviewerId",reviewerA)));
        if(allRows.isEmpty())allRows=sampleMapper.selectReviewList(new HashMap<>(Map.of("reviewerId",reviewerB)));
        if(allRows.isEmpty())throw new IllegalStateException("Probe reviewers received no assignment");
        var raw=allRows.get(0);long reviewer=((Number)raw.get("reviewerId")).longValue();Target target=target(raw);
        long peer=reviewer==reviewerA?reviewerB:reviewerA;long targetOrg=number("select org_id from qc_it_task where task_id=?",target.taskId());
        user(reviewer);
        check("WR18 reviewer list ignores forged reviewerId and only returns self assigned tasks",()->{var rows=assignedReview.list(new HashMap<>(Map.of("reviewerId",peer)));return !rows.isEmpty()&&rows.stream().allMatch(r->((Number)r.get("reviewerId")).longValue()==reviewer);});
        String freezeBefore=freezeState(target.taskId());var targetFreeze=frozenByTask.get(target.taskId());
        var view=assignedReview.material(target.reviewId());
        // Instantiate the actual controller with the real service, bypassing only AOP audit logging;
        // these exercise handler behavior, not a running HTTP server or Shiro login filters.
        var routes=new com.ca.report.it.controller.QcReviewController();
        Field routeService=routes.getClass().getDeclaredField("reviews");routeService.setAccessible(true);routeService.set(routes,assignedReview);
        check("WR19R assigned material route returns its own frozen review model",()->{
            var model=new org.springframework.ui.ModelMap();String template=routes.material(target.reviewId(),model);
            return "qc/review/material".equals(template)&&((QcTaskFreeze)((Map<?,?>)model.get("data")).get("freeze")).getFreezeId().equals(target.freezeId());
        });
        check("WR19 material uses immutable freeze and exposes initial deduction independently",()->((QcTaskFreeze)view.get("freeze")).getFreezeId().equals(target.freezeId())&&JSON.parseObject(String.valueOf(view.get("valuesJson"))).equals(JSON.parseObject(targetFreeze.getValuesSnapshotJson()))&&Boolean.TRUE.equals(view.get("canDecide"))&&targetFreeze.getInitialDeduct().compareTo(new BigDecimal("0.25"))==0);
        String activeSchema=text("select form_json from qc_it_form_def where form_id=?",formId);db.update("update qc_it_form_def set form_json=? where form_id=?","{\"fields\":[]}",formId);clearMapperCache();
        check("WR20 editing live form does not change frozen reviewer schema",()->JSON.parseObject(String.valueOf(assignedReview.material(target.reviewId()).get("formJson"))).equals(JSON.parseObject(targetFreeze.getFormSnapshotJson())));
        db.update("update qc_it_form_def set form_json=? where form_id=?",activeSchema,formId);clearMapperCache();
        long proof=proofs.get(target.taskId()),obsoleteProof=previousProofs.get(target.taskId()),futureTask=futureTasks.get(targetOrg);
        check("WR21 assigned review context downloads and previews exact frozen attachment",()->assignedReview.resolveAttachment(target.reviewId(),target.freezeId(),proof).getAttId().equals(proof)&&"image/png".equals(assignedReview.previewAttachment(target.reviewId(),target.freezeId(),proof).contentType()));
        check("WR21R attachment route streams exact frozen bytes with private caching headers",()->{
            var download=new ResponseCapture();routes.download(target.reviewId(),target.freezeId(),proof,download.response());
            var preview=new ResponseCapture();routes.preview(target.reviewId(),target.freezeId(),proof,preview.response());
            byte[] expected=Files.readAllBytes(Path.of(assignedReview.resolveAttachment(target.reviewId(),target.freezeId(),proof).getFilePath()));
            return Arrays.equals(expected,download.body.toByteArray())&&Arrays.equals(expected,preview.body.toByteArray())
                &&"application/octet-stream".equals(download.contentType)&&"image/png".equals(preview.contentType)
                &&download.headers.getOrDefault("Cache-Control","").contains("no-store")
                &&"nosniff".equals(preview.headers.get("X-Content-Type-Options"))
                &&preview.headers.getOrDefault("Content-Disposition","").startsWith("inline;");
        });
        check("WR22 older unfrozen version attachment and unrelated task attachment are denied",()->denied(()->{assignedReview.resolveAttachment(target.reviewId(),target.freezeId(),obsoleteProof);return true;})&&denied(()->{assignedReview.resolveAttachment(target.reviewId(),target.freezeId(),proofs.get(futureTask));return true;}));
        check("WR23 reviewer cannot bypass context through ordinary material or attachment endpoints",()->denied(()->{submissions.getFillData(target.taskId());return true;})&&denied(()->{context.getBean(QcAttachmentService.class).resolveForDownload(proof);return true;}));
        var prior=historyByOrg.get(targetOrg);var history=assignedReview.history(target.reviewId(),prior.getFreezeId());
        check("WR24 same-institution/item earlier frozen material is available read-only",()->((QcTaskFreeze)history.get("freeze")).getFreezeId().equals(prior.getFreezeId())&&!Boolean.TRUE.equals(history.get("canDecide"))&&assignedReview.resolveAttachment(target.reviewId(),prior.getFreezeId(),proofs.get(prior.getTaskId())).getAttId().equals(proofs.get(prior.getTaskId())));
        var wrongOrg=historyByOrg.get(targetOrg==orgA?orgB:orgA);
        check("WR25 unrelated institution/item cannot be requested as associated history",()->denied(()->{assignedReview.history(target.reviewId(),wrongOrg.getFreezeId());return true;})&&denied(()->{assignedReview.history(target.reviewId(),unrelatedItems.get(targetOrg).getFreezeId());return true;}));
        at("2026-12-12T04:00:00Z");var futureMaterial=freeze(futureTask);
        check("WR26 later cutoff cannot be read as earlier supporting history",()->denied(()->{assignedReview.history(target.reviewId(),futureMaterial.getFreezeId());return true;}));
        user(peer);
        check("WR27 another reviewer cannot inspect peer material, history, or attachments",()->denied(()->{assignedReview.material(target.reviewId());return true;})&&denied(()->{assignedReview.history(target.reviewId(),prior.getFreezeId());return true;})&&denied(()->{assignedReview.resolveAttachment(target.reviewId(),target.freezeId(),proof);return true;}));
        check("WR27R peer attachment route denies before writing bytes",()->{
            var deniedResponse=new ResponseCapture();return denied(()->{routes.download(target.reviewId(),target.freezeId(),proof,deniedResponse.response());return true;})&&deniedResponse.body.size()==0;
        });
        check("WR28 another reviewer cannot adjudicate peer task",()->denied(()->{decide(target,"扣分","0.40",null,target.revision(),key());return true;}));
        user(1L);check("WR29 superadmin has no review-task bypass despite Shiro wildcard",()->denied(()->{assignedReview.material(target.reviewId());return true;})&&denied(()->{decide(target,"扣分","0.40",null,target.revision(),key());return true;}));
        user(reviewer);
        db.update("update sys_user set status='1' where user_id=?",reviewer);clearMapperCache();
        check("WR29D disabling reviewer invalidates existing authenticated context",()->denied(()->{assignedReview.material(target.reviewId());return true;}));
        db.update("update sys_user set status='0' where user_id=?",reviewer);clearMapperCache();
        check("WR30 invalid negative, >full-score, or three-decimal total deductions are rejected",()->denied(()->{decide(target,"扣分","-0.10",null,target.revision(),key());return true;})&&denied(()->{decide(target,"扣分","3.01",null,target.revision(),key());return true;})&&denied(()->{decide(target,"扣分","0.401",null,target.revision(),key());return true;}));
        check("WR31 lowering initial automatic deduction requires explicit correction reason",()->denied(()->{decide(target,"扣分","0.10",null,target.revision(),key());return true;}));
        String request=key();decide(target,"扣分","0.40",null,target.revision(),request);
        check("WR32 manual total0.40 replaces rather than adds to initial0.25",()->effective(target.reviewId()).compareTo(new BigDecimal("0.40"))==0&&"COMPLETED".equals(text("select status from qc_it_sample_review_task where review_task_id=?",target.reviewId()))&&freezeBefore.equals(freezeState(target.taskId()))&&originalScores.equals(oldScores()));
        long revised=verdictRevision(target.reviewId());
        check("WR33 exact request retry is idempotent even with original row revision",()->{decide(target,"扣分","0.40",null,target.revision(),request);return verdictRevision(target.reviewId())==revised;});
        check("WR34 same request key with changed decision cannot overwrite history",()->denied(()->{decide(target,"扣分","0.50",null,target.revision(),request);return true;})&&effective(target.reviewId()).compareTo(new BigDecimal("0.40"))==0);
        check("WR35 stale revision and correction without reason are rejected",()->denied(()->{decide(target,"扣分","0.50","纠正证据理解",target.revision(),key());return true;})&&denied(()->{decide(target,"扣分","0.50",null,revised,key());return true;}));
        decide(target,"扣分","0.10","复核证据证明原先自报选否有误",revised,key());
        check("WR36 audited correction replaces effective total and keeps immutable source",()->effective(target.reviewId()).compareTo(new BigDecimal("0.10"))==0&&verdictRevision(target.reviewId())==revised+1&&freezeBefore.equals(freezeState(target.taskId()))&&originalScores.equals(oldScores()));
        decide(target,"通过",null,"重新核对后恢复初判结论",verdictRevision(target.reviewId()),key());
        check("WR37 pass preserves initial missing/No deduction instead of clearing it",()->effective(target.reviewId()).compareTo(new BigDecimal("0.25"))==0);
        long beforeFrozenRevision=verdictRevision(target.reviewId());
        db.update("update qc_it_workflow_year set score_frozen_at=? where assessment_year=2026",java.sql.Timestamp.from(Instant.parse("2026-12-31T16:00:00Z")));clearMapperCache();
        check("WR38 annual score fence blocks later decision and correction without changing effective result",()->denied(()->{decide(target,"扣分","0.50","年度后更正尝试",beforeFrozenRevision,key());return true;})&&verdictRevision(target.reviewId())==beforeFrozenRevision&&effective(target.reviewId()).compareTo(new BigDecimal("0.25"))==0);
        check("WR39 all active QC roles are denied legacy unassigned review path",()->{for(long actor:List.of(1L,reviewer,leader,fillersByOrg.get(orgA))){user(actor);if(!denied(()->{context.getBean(IQcReviewService.class).selectReviewList(new HashMap<>());return true;}))return false;}return true;});
        check("WR40 legacy annual scores are untouched by sampling and every review action",()->originalScores.equals(oldScores()));
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");assertEmptyV2Area();
            if(number("select count(*) from qc_it_workflow_year where assessment_year=2026")!=0)throw new IllegalStateException("Existing year-control state; refusing mutate existing annual score fence");
            orgA=number("select org_id from qc_it_org where org_code='CA011'");orgB=number("select org_id from qc_it_org where org_code='CA012'");leader=number("select user_id from sys_user where login_name='verify_a_leader'");
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);sampleMapper=context.getBean(QcSamplingMapper.class);assignedReview=context.getBean(QcSampleReviewService.class);scope=context.getBean(QcScopeService.class);submissions=context.getBean(IQcSubmissionService.class);
            bindClock(workflow);bindClock(sampling);bindClock(assignedReview);String originalScores=oldScores();
            var countsBefore=new LinkedHashMap<String,Long>();for(String table:List.of("qc_it_task","qc_it_submission","qc_it_attachment","qc_it_submission_attachment","qc_it_review","sys_user","sys_user_role"))countsBefore.put(table,number("select count(*) from "+table));
            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try{runChecks(originalScores);}catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();}});transactionRolledBack=true;
            check("WR41 fixture rollback leaves V2 tables and year control empty",()->{assertEmptyV2Area();return number("select count(*) from qc_it_workflow_year where assessment_year=2026")==0;});
            check("WR42 rollback preserves business/user row counts and all legacy scores",()->{for(var e:countsBefore.entrySet())if(number("select count(*) from "+e.getKey())!=e.getValue())return false;return originalScores.equals(oldScores());});
            System.out.println("SUMMARY "+results.size()+" assigned workflow checks passed; SQL rolled back");
        } finally {
            for(var c:clocks)c.field().set(c.bean(),c.oldValue());
            for(Path file:ownFiles)Files.deleteIfExists(file);
            Files.writeString(root.resolve(".local/workflow-review-results-20261204.json"),JSONObject.of("results",results,"transactionRolledBack",transactionRolledBack,"ownTasks",ownTasks,"ownUsers",ownUsers,"ownFilesRemoved",ownFiles.stream().allMatch(p->!Files.exists(p)),"browserOrLoginFilterChain",false).toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
    }
}
