import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.math.BigDecimal;
import java.time.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationHandler;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.aop.framework.Advised;
import org.springframework.web.multipart.MultipartFile;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.config.RuoYiConfig;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;

/** Actual annual-material services, immutable snapshots, role checks and record reviews.
 * Every DB fixture is rolled back. Physical files are self-created and individually removed.
 * Authenticated test principals do not establish browser or HTTP-login behavior. */
public class AnnualMaterialProbe extends SubmissionVersionProbe {
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final String RECORD_RULE="{\"version\":2,\"missing_submission\":{\"points\":0,\"reason\":\"未登记不作阶段缺次数处罚\"},\"checks\":[{\"op\":\"bool_false\",\"field\":\"answer\",\"per\":0.25,\"desc\":\"自报缺少考核\"}]}";
    static final String BASE_RULE="{\"version\":2,\"missing_submission\":{\"points\":0,\"reason\":\"年度专用计数处理\"},\"checks\":[]}";
    static final List<Path> ownFiles=new ArrayList<>();
    static final List<Long> ownTasks=new ArrayList<>();
    static final List<ClockBinding> clocks=new ArrayList<>();
    static QcWorkflowService workflow;
    static QcSamplingService sampling;
    static QcAnnualMaterialService annual;
    static QcSampleReviewService review;
    static String formId;
    static long orgA,orgB,fillerA,fillerB,anchor,stage,firstRecord,firstSub,firstProof;
    static boolean rolledBack;
    record ClockBinding(Object bean,Field field,Clock previous) { }
    record Review(long reviewId,long reviewer,long revision) { }

    static java.util.Date date(LocalDate day){return java.util.Date.from(day.atStartOfDay(ZONE).toInstant());}
    static void bindClock(Object bean)throws Exception{
        Object target=bean;while(target instanceof Advised a)target=a.getTargetSource().getTarget();
        Field f=target.getClass().getDeclaredField("clock");f.setAccessible(true);clocks.add(new ClockBinding(target,f,(Clock)f.get(target)));
    }
    static void at(String instant)throws Exception{for(var c:clocks)c.field().set(c.bean(),Clock.fixed(Instant.parse(instant),ZoneOffset.UTC));}
    static void clear(){context.getBean(org.mybatis.spring.SqlSessionTemplate.class).clearCache();}
    static String scores(){return JSON.toJSONString(db.queryForList("select * from qc_it_score_detail order by score_id"));}
    static BigDecimal amount(Object raw){return raw instanceof BigDecimal d?d:new BigDecimal(String.valueOf(raw));}
    static long longValue(Map<String,Object> map,String key){return ((Number)map.get(key)).longValue();}
    static QcWorkflowTask config(long id,LocalDate due,boolean grace,String phase,Long collection){
        var c=new QcWorkflowTask();c.setTaskId(id);c.setWorkflowVersion(2);c.setAssessmentYear(2026);
        c.setOpeningDate(date(LocalDate.of(2026,1,1)));c.setNormalDueDate(date(due));c.setLateEnabled(grace);c.setGraceDays(grace?15:0);
        c.setSourceKind("FORM");c.setPolicyVersion("V2");c.setInitialRuleJson(BASE_RULE);
        c.setFullScoreSnapshot(db.queryForObject("select i.score from qc_it_item i join qc_it_task t on t.item_id=i.item_id where t.task_id=?",BigDecimal.class,id));
        c.setScoringMode("ANNUAL_COUNT");c.setAssessmentPhase(phase);c.setCollectionTaskId(collection);return c;
    }
    static long taskFor(long oid,String label,String code,LocalDate due){
        org=oid;filler=oid==orgA?fillerA:fillerB;user(filler);
        long id=task(label,20,code);ownTasks.add(id);
        db.update("update qc_it_task set form_id=?,due_date=? where task_id=?",formId,java.sql.Date.valueOf(due),id);clear();return id;
    }
    static long collection(long oid,String label,String code,LocalDate due,boolean grace){
        long id=taskFor(oid,label,code,due);
        workflow.registerAnnual(config(id,due,grace,"FINAL",id),2,new BigDecimal("1.50"),RECORD_RULE,"event_date");return id;
    }
    static long stage(long collection,String label,LocalDate due){
        long oid=number("select org_id from qc_it_task where task_id=?",collection);
        String item=text("select i.code from qc_it_item i join qc_it_task t on t.item_id=i.item_id where t.task_id=?",collection);
        long id=taskFor(oid,label,item,due);workflow.register(config(id,due,false,"STAGE",collection));return id;
    }
    static long proof(long collection)throws Exception{
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",bytes);byte[] content=bytes.toByteArray();
        MultipartFile file=new MultipartFile(){
            public String getName(){return "file";}public String getOriginalFilename(){return "annual-probe.png";}public String getContentType(){return "image/png";}
            public boolean isEmpty(){return false;}public long getSize(){return content.length;}public byte[] getBytes(){return content;}
            public InputStream getInputStream(){return new ByteArrayInputStream(content);}public void transferTo(File target)throws IOException{Files.write(target.toPath(),content);}
        };
        var a=context.getBean(QcAttachmentService.class).upload(file,"proof",collection);
        Path base=Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        if(!a.getFilePath().startsWith("/profile/"))throw new IllegalStateException("Unexpected own proof path");
        Path own=base.resolve(a.getFilePath().substring(9)).normalize();if(!own.startsWith(base))throw new IllegalStateException("Own proof escaped test profile");ownFiles.add(own);return a.getAttId();
    }
    static JSONObject values(long proof,boolean answer,String title,String date){return JSONObject.of("title",title,"event_date",date,"answer",answer,"proof",JSONArray.of(proof));}
    static Map<String,Object> save(long collection,Long record,JSONObject values,String key){
        Long recordRevision=record==null?null:number("select record_revision from qc_it_annual_record where record_id=?",record);
        return annual.saveRecord(collection,record,values.toJSONString(),key,revision(collection),recordRevision);
    }
    static Review reviewFor(long task){
        var row=db.queryForMap("select r.review_task_id,r.reviewer_id,r.row_revision from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",task);
        return new Review(((Number)row.get("review_task_id")).longValue(),((Number)row.get("reviewer_id")).longValue(),((Number)row.get("row_revision")).longValue());
    }
    static Map<String,Object> decision(long record,long sub,String amount){return new HashMap<>(Map.of("recordId",record,"subId",sub,"conclusion","扣分","totalDeduct",new BigDecimal(amount),"deductReason","按本场冻结证据裁定"));}
    static long reviewRevision(long reviewId){return number("select row_revision from qc_it_sample_review_task where review_task_id=?",reviewId);}
    static void decide(Review r,List<Map<String,Object>> lines,String correction,String request){
        user(r.reviewer());review.decideAnnual(r.reviewId(),lines,"年度累计回归",correction,reviewRevision(r.reviewId()),request);
    }
    static void unselectedVersionChecks()throws Exception{
        at("2026-08-20T04:00:00Z");
        var stageToCollection=new LinkedHashMap<Long,Long>();var recordForCollection=new HashMap<Long,Long>();
        var subForRecord=new HashMap<Long,Long>();var proofForRecord=new HashMap<Long,Long>();
        for(String item:List.of("MMSQ","QDB","MM")){
            long collection=collection(orgA,"unselected-final-"+item,item,LocalDate.of(2026,11,3),false);
            long checkTask=stage(collection,"unselected-stage-"+item,LocalDate.of(2026,8,31));stageToCollection.put(checkTask,collection);
            user(fillerA);long attachment=proof(collection);var saved=save(collection,null,values(attachment,false,"阶段未抽中材料 "+item,"2026-08-19"),key());
            long record=longValue(saved,"recordId");recordForCollection.put(collection,record);subForRecord.put(record,longValue(saved,"subId"));proofForRecord.put(record,attachment);
        }
        at("2026-09-01T04:00:00Z");for(long checkTask:stageToCollection.keySet())workflow.freeze(checkTask);
        long stageId=stageToCollection.keySet().iterator().next();var batch=sampling.sampleCohort("V2",workflow.window(stageId).getFinalEndAt());
        long notSelected=number("select task_id from qc_it_sample_member where batch_id=? and selected=0",batch.getBatchId());
        long collection=stageToCollection.get(notSelected),record=recordForCollection.get(collection),oldSub=subForRecord.get(record);
        long snapshot=number("select freeze_id from qc_it_task_freeze where task_id=?",notSelected);String oldValues=text("select values_json from qc_it_submission where sub_id=?",oldSub);
        user(fillerA);var updated=save(collection,record,values(proofForRecord.get(record),true,"阶段未抽中后更新同一记录","2026-08-19"),key());long newSub=longValue(updated,"subId");
        check("AM22U unreviewed unselected event may get a later version within annual collection window",()->newSub!=oldSub&&number("select latest_sub_id from qc_it_annual_record where record_id=?",record)==newSub&&number("select count(*) from qc_it_annual_record where collection_task_id=?",collection)==1);
        check("AM22V changing unselected record never rewrites its older stage freeze snapshot",()->number("select sub_id from qc_it_annual_snapshot_record where freeze_id=? and record_id=?",snapshot,record)==oldSub&&oldValues.equals(text("select values_json from qc_it_submission where sub_id=?",oldSub)));
        long nowRevision=number("select record_revision from qc_it_annual_record where record_id=?",record);annual.withdrawRecord(collection,record,nowRevision);
        check("AM22W unreviewed withdrawal removes only current effectiveness and retains event history",()->number("select withdrawn from qc_it_annual_record where record_id=?",record)==1&&number("select count(*) from qc_it_submission where sub_id in (?,?)",oldSub,newSub)==2&&number("select count(*) from qc_it_annual_snapshot_record where freeze_id=? and record_id=?",snapshot,record)==1);
        at("2026-11-05T04:00:00Z");
    }
    static final class SnapshotResponse implements InvocationHandler {
        final ByteArrayOutputStream body=new ByteArrayOutputStream();
        final Map<String,String> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);String contentType;
        final ServletOutputStream output=new ServletOutputStream(){
            public boolean isReady(){return true;}public void setWriteListener(WriteListener listener){}
            public void write(int value){body.write(value);}public void write(byte[] bytes,int offset,int length){body.write(bytes,offset,length);}
        };
        HttpServletResponse response(){return (HttpServletResponse)Proxy.newProxyInstance(HttpServletResponse.class.getClassLoader(),new Class<?>[]{HttpServletResponse.class},this);}
        public Object invoke(Object proxy,Method method,Object[] args){
            if("getOutputStream".equals(method.getName()))return output;
            if("setHeader".equals(method.getName())||"addHeader".equals(method.getName())){headers.put((String)args[0],String.valueOf(args[1]));return null;}
            if("setContentType".equals(method.getName())){contentType=(String)args[0];return null;}
            if("getContentType".equals(method.getName()))return contentType;
            if(method.getReturnType()==boolean.class)return false;if(method.getReturnType()==int.class)return 0;if(method.getReturnType()==long.class)return 0L;return null;
        }
    }
    @SuppressWarnings("unchecked")
    static void reassignedAnchorSnapshot(long laterProof)throws Exception{
        long previousAssignee=number("select assignee_id from qc_it_task where task_id=?",anchor);
        long previousRevision=revision(anchor),replacement=number("select user_id from sys_user where login_name='verify_a_other'");
        var controller=new com.ca.report.it.controller.QcAnnualMaterialController();
        var dependencies=Map.<String,Object>of("materials",annual,"annual",context.getBean(QcAnnualMaterialMapper.class),
                "workflows",workflow,"tasks",context.getBean(QcTaskMapper.class),"attachments",context.getBean(QcAttachmentMapper.class),
                "scope",context.getBean(QcScopeService.class));
        for(var entry:dependencies.entrySet()){Field field=controller.getClass().getDeclaredField(entry.getKey());field.setAccessible(true);field.set(controller,entry.getValue());}
        try{
            db.update("update qc_it_task set assignee_id=?,row_revision=row_revision+1 where task_id=?",replacement,anchor);clear();user(fillerA);
            check("AM15S original filler loses reassigned current collection but retains only own earlier stage snapshot",()->{
                boolean currentDenied=denied(()->{annual.data(anchor);return true;});
                var model=new org.springframework.ui.ModelMap();String template=controller.snapshot(stage,model);
                var data=(Map<String,Object>)model.get("data");var records=(List<Map<String,Object>>)data.get("records");
                return currentDenied&&"qc/annual/collection".equals(template)&&number("select assignee_id from qc_it_task where task_id=?",stage)==fillerA
                    &&!Boolean.TRUE.equals(data.get("canWrite"))&&Boolean.TRUE.equals(data.get("frozenSnapshot"))
                    &&records.size()==1&&longValue(records.get(0),"recordId")==firstRecord&&longValue(records.get(0),"subId")==firstSub;
            });
            check("AM15D snapshot download streams exact first proof privately and rejects later proof before bytes",()->{
                var allowed=new SnapshotResponse();controller.snapshotAttachment(stage,firstProof,allowed.response());
                String relative=text("select file_path from qc_it_attachment where att_id=?",firstProof);
                Path base=Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
                if(!relative.startsWith("/profile/"))throw new IllegalStateException("Unexpected own snapshot proof path");
                Path own=base.resolve(relative.substring(9)).normalize();
                if(!own.startsWith(base)||!ownFiles.contains(own))throw new IllegalStateException("Snapshot proof is not this test's own upload");
                var forbidden=new SnapshotResponse();boolean rejected=denied(()->{controller.snapshotAttachment(stage,laterProof,forbidden.response());return true;});
                String cache=allowed.headers.getOrDefault("Cache-Control","");
                return Arrays.equals(Files.readAllBytes(own),allowed.body.toByteArray())&&"application/octet-stream".equals(allowed.contentType)
                    &&cache.contains("private")&&cache.contains("no-store")&&"nosniff".equals(allowed.headers.get("X-Content-Type-Options"))
                    &&rejected&&forbidden.body.size()==0;
            });
        }finally{
            db.update("update qc_it_task set assignee_id=?,row_revision=? where task_id=?",previousAssignee,previousRevision,anchor);clear();user(fillerA);
        }
    }
    static void createForm(){
        formId="F_AM_"+UUID.randomUUID().toString().replace("-","").substring(0,9);
        var fields=JSONArray.of(JSONObject.of("key","title","label","培训主题","type","text","required",true),
            JSONObject.of("key","event_date","label","培训日期","type","date","required",true),
            JSONObject.of("key","answer","label","有考核结果","type","boolean","required",true),
            JSONObject.of("key","proof","label","证明材料","type","photo","required",true));
        db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,1,'0')",formId,"年度累计自有回归表单",JSONObject.of("fields",fields).toJSONString());
    }
    static void checks(String originalScores)throws Exception{
        createForm();at("2026-06-20T04:00:00Z");anchor=collection(orgA,"annual-final","PX",LocalDate.of(2026,10,20),true);
        stage=stage(anchor,"annual-stage",LocalDate.of(2026,6,30));user(fillerA);
        firstProof=proof(anchor);String request=key();var value=values(firstProof,false,"第一次培训","2026-06-18");
        var first=save(anchor,null,value,request);firstRecord=longValue(first,"recordId");firstSub=longValue(first,"subId");
        check("AM01 first event is a distinct annual record without immediate scoring",()->number("select count(*) from qc_it_annual_record where collection_task_id=?",anchor)==1&&number("select count(*) from qc_it_task_freeze where task_id=?",anchor)==0&&originalScores.equals(scores()));
        check("AM02 same event request retries idempotently",()->{var replay=annual.saveRecord(anchor,null,value.toJSONString(),request,0L,null);return Boolean.TRUE.equals(replay.get("replayed"))&&longValue(replay,"recordId")==firstRecord&&number("select count(*) from qc_it_annual_record where collection_task_id=?",anchor)==1;});
        check("AM03 changed payload cannot reuse event request key",()->denied(()->{annual.saveRecord(anchor,null,values(firstProof,true,"改名","2026-06-18").toJSONString(),request,revision(anchor),null);return true;}));
        user(fillerB);check("AM04 other institution cannot read or change this annual collection",()->denied(()->{annual.data(anchor);return true;})&&denied(()->{save(anchor,firstRecord,value,key());return true;}));
        user(1L);check("AM05 operator may inspect but cannot save a training record",()->annual.data(anchor)!=null&&denied(()->{save(anchor,firstRecord,value,key());return true;}));
        user(fillerA);long before=number("select count(*) from qc_it_submission where task_id=?",anchor);
        check("AM06 missing proof is rejected without half material/version",()->denied(()->{save(anchor,null,JSONObject.of("title","缺证明","event_date","2026-06-19","answer",true,"proof",JSONArray.of()),key());return true;})&&number("select count(*) from qc_it_submission where task_id=?",anchor)==before);
        at("2026-07-01T04:00:00Z");var sf=workflow.freeze(stage);
        check("AM07 stage freezes one existing event without penalizing future missing second event",()->sf.getFrozenSubId()!=null&&sf.getInitialDeduct().compareTo(new BigDecimal("0.25"))==0&&number("select count(*) from qc_it_annual_snapshot_record where freeze_id=?",sf.getFreezeId())==1);
        check("AM08 ordinary final task has not been scored by provisional stage",()->workflow.frozen(anchor)==null&&originalScores.equals(scores()));
        sampling.sampleCohort("V2",workflow.window(stage).getFinalEndAt());Review sr=reviewFor(stage);
        user(fillerA);check("AM09 pending sampled material cannot be changed under review",()->denied(()->{save(anchor,firstRecord,value,key());return true;}));
        user(sr.reviewer());check("AM10 annual review reads source event attachment in its assigned context",()->review.material(sr.reviewId())!=null&&review.resolveAttachment(sr.reviewId(),sf.getFreezeId(),firstProof).getAttId()==firstProof);
        check("AM10A assigned reviewer cannot bypass context through ordinary annual collection page",()->denied(()->{annual.data(anchor);return true;}));
        check("AM11 ordinary aggregate-only decision cannot bypass event-level annual verdict",()->denied(()->{review.decide(sr.reviewId(),"扣分",new BigDecimal("0.40"),"须按场核对",null,null,sr.revision(),key());return true;}));
        String firstSnapshot=text("select values_json from qc_it_submission where sub_id=?",firstSub);
        decide(sr,List.of(decision(firstRecord,firstSub,"0.40")),null,key());
        check("AM12 completed stage review permanently binds this record and exact material version",()->number("select locked_sub_id from qc_it_annual_record where record_id=?",firstRecord)==firstSub&&number("select locked_review_task_id from qc_it_annual_record where record_id=?",firstRecord)==sr.reviewId());
        user(fillerA);check("AM13 filler cannot revise withdraw or replace already reviewed first event",()->denied(()->{save(anchor,firstRecord,values(firstProof,true,"替换旧材料","2026-06-18"),key());return true;})&&denied(()->{annual.withdrawRecord(anchor,firstRecord,number("select record_revision from qc_it_annual_record where record_id=?",firstRecord));return true;}));
        at("2026-10-02T04:00:00Z");user(fillerA);long secondProof=proof(anchor);var second=save(anchor,null,values(secondProof,true,"第二次培训","2026-10-01"),key());long secondRecord=longValue(second,"recordId"),secondSub=longValue(second,"subId");
        check("AM14 another real training can be added after first record is archived",()->secondRecord!=firstRecord&&number("select count(*) from qc_it_annual_record where collection_task_id=? and withdrawn=0",anchor)==2&&firstSnapshot.equals(text("select values_json from qc_it_submission where sub_id=?",firstSub)));
        user(sr.reviewer());check("AM14F earlier-stage review cannot read a later-added event proof even in the same collection",()->denied(()->{review.resolveAttachment(sr.reviewId(),sf.getFreezeId(),secondProof);return true;}));user(fillerA);
        check("AM15 record view makes reviewed material noneditable while new record remains editable",()->{var data=annual.data(anchor);var rows=(List<Map<String,Object>>)data.get("records");return rows.stream().anyMatch(row->longValue(row,"recordId")==firstRecord&&!Boolean.TRUE.equals(row.get("canEdit")))&&rows.stream().anyMatch(row->longValue(row,"recordId")==secondRecord&&Boolean.TRUE.equals(row.get("canEdit")));});
        reassignedAnchorSnapshot(secondProof);
        // The user performs no final submit: freeze must build the effective yearly collection itself.
        at("2026-11-05T04:00:00Z");var ff=workflow.freeze(anchor);
        check("AM16 final freeze automatically includes both events without a repeated submit",()->ff.getFrozenSubId()!=null&&number("select count(*) from qc_it_annual_snapshot_record where freeze_id=?",ff.getFreezeId())==2&&number("select count(distinct record_id) from qc_it_annual_snapshot_record where freeze_id=?",ff.getFreezeId())==2);
        check("AM17 final material references first immutable version and new second version",()->number("select count(*) from qc_it_annual_snapshot_record where freeze_id=? and record_id=? and sub_id=?",ff.getFreezeId(),firstRecord,firstSub)==1&&number("select count(*) from qc_it_annual_snapshot_record where freeze_id=? and record_id=? and sub_id=?",ff.getFreezeId(),secondRecord,secondSub)==1);
        sampling.sampleCohort("V2",workflow.window(anchor).getFinalEndAt());Review fr=reviewFor(anchor);user(fr.reviewer());
        check("AM18 final assigned review can read inherited event proof and newly submitted proof",()->review.resolveAttachment(fr.reviewId(),ff.getFreezeId(),firstProof).getAttId()==firstProof&&review.resolveAttachment(fr.reviewId(),ff.getFreezeId(),secondProof).getAttId()==secondProof&&"image/png".equals(review.previewAttachment(fr.reviewId(),ff.getFreezeId(),secondProof).contentType()));
        check("AM19 final reviewer cannot overwrite inherited earlier review by resupplying first record",()->denied(()->{review.decideAnnual(fr.reviewId(),List.of(decision(firstRecord,firstSub,"0.00"),decision(secondRecord,secondSub,"0.20")),null,"不应重判前场",fr.revision(),key());return true;}));
        decide(fr,List.of(decision(secondRecord,secondSub,"0.20")),null,key());
        check("AM20 final verdict counts inherited0.40 and new0.20 only once",()->db.queryForObject("select effective_deduct from qc_it_sample_review_task where review_task_id=?",BigDecimal.class,fr.reviewId()).compareTo(new BigDecimal("0.60"))==0&&firstSnapshot.equals(text("select values_json from qc_it_submission where sub_id=?",firstSub)));
        long firstRevision=reviewRevision(sr.reviewId());user(sr.reviewer());
        check("AM21 reviewer cannot silently lower first record deduction without correction reason",()->denied(()->{review.decideAnnual(sr.reviewId(),List.of(decision(firstRecord,firstSub,"0.10")),null,null,firstRevision,key());return true;}));
        decide(sr,List.of(decision(firstRecord,firstSub,"0.10")),"纠正复核员原先误判，材料保持原样",key());
        check("AM22 reviewer may correct own error while archived material remains immutable",()->firstSnapshot.equals(text("select values_json from qc_it_submission where sub_id=?",firstSub))&&number("select count(*) from qc_it_sample_verdict where review_task_id=?",sr.reviewId())==2&&number("select latest_sub_id from qc_it_annual_record where record_id=?",firstRecord)==firstSub);
        check("AM22R corrected early verdict flows into final result once without rewriting final freeze",()->amount(context.getBean(QcAnnualResultResolver.class).resolve(ff,workflow.window(anchor)).get("effectiveDeduct")).compareTo(new BigDecimal("0.30"))==0&&firstSnapshot.equals(text("select values_json from qc_it_submission where sub_id=?",firstSub)));
        user(fr.reviewer());
        check("AM22Q final review queue reflects corrected inherited amount while preserving verdict snapshot",()->{var row=review.list(new HashMap<>()).stream().filter(v->longValue(v,"reviewTaskId")==fr.reviewId()).findFirst().orElseThrow();return amount(row.get("effectiveDeduct")).compareTo(new BigDecimal("0.30"))==0&&amount(row.get("verdictDeduct")).compareTo(new BigDecimal("0.60"))==0;});
        unselectedVersionChecks();
        user(fillerA);check("AM23 final cutoff blocks adding another event even when freeze has run",()->denied(()->{save(anchor,null,values(secondProof,true,"越过收口","2026-11-05"),key());return true;}));
        user(sr.reviewer());long count=number("select count(*) from qc_it_sample_verdict where review_task_id=?",sr.reviewId());
        db.update("update qc_it_workflow_year set score_frozen_at=? where assessment_year=2026",java.sql.Timestamp.from(Instant.parse("2026-11-14T16:00:00Z")));clear();
        check("AM24 annual score fence also rejects event-level reviewer corrections",()->denied(()->{decide(sr,List.of(decision(firstRecord,firstSub,"0.15")),"封分后不得改判",key());return true;})&&number("select count(*) from qc_it_sample_verdict where review_task_id=?",sr.reviewId())==count);
        check("AM25 provisional/final annual work never rewrites legacy scores",()->originalScores.equals(scores()));
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        var baseline=new LinkedHashMap<String,Long>();
        try{
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            for(String table:List.of("qc_it_workflow_task","qc_it_task_freeze","qc_it_sample_batch","qc_it_sample_review_task","qc_it_annual_collection","qc_it_annual_record"))if(number("select count(*) from "+table)!=0)throw new IllegalStateException("Existing V2 data; refuse annual fixtures: "+table);
            if(number("select count(*) from qc_it_workflow_year where assessment_year=2026")!=0)throw new IllegalStateException("Existing year control");
            orgA=number("select org_id from qc_it_org where org_code='CA011'");orgB=number("select org_id from qc_it_org where org_code='CA012'");fillerA=number("select user_id from sys_user where login_name='verify_a_filler'");fillerB=number("select user_id from sys_user where login_name='verify_b_filler'");
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);annual=context.getBean(QcAnnualMaterialService.class);review=context.getBean(QcSampleReviewService.class);
            bindClock(workflow);bindClock(sampling);bindClock(annual);bindClock(review);
            for(String table:List.of("qc_it_task","qc_it_submission","qc_it_attachment","qc_it_submission_attachment","qc_it_review","qc_it_form_def","sys_user","sys_user_role"))baseline.put(table,number("select count(*) from "+table));String before=scores();
            var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status->{try{checks(before);}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
            check("AM26 annual fixtures roll back and preserve existing table counts",()->{for(var item:baseline.entrySet())if(number("select count(*) from "+item.getKey())!=item.getValue())return false;return before.equals(scores())&&number("select count(*) from qc_it_annual_record")==0&&number("select count(*) from qc_it_workflow_year where assessment_year=2026")==0;});
            System.out.println("SUMMARY "+results.size()+" annual material checks passed; SQL rolled back");
        }finally{
            for(var c:clocks)c.field().set(c.bean(),c.previous());for(Path file:ownFiles)Files.deleteIfExists(file);
            Files.writeString(root.resolve(".local/annual-material-results-20261204.json"),JSONObject.of("results",results,"rolledBack",rolledBack,"ownTasks",ownTasks,"physicalFilesRemoved",ownFiles.stream().allMatch(f->!Files.exists(f)),"browserLoginOrLayout",false).toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
    }
}
