package com.ca.report.it.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcWorkflowWindow;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;

/** BF receives a real original email. Server receipt time, not sender Date or scan time, selects the window. */
@Service
public class QcBfService {
    private static final int BLOB_CHUNK_BYTES=256*1024;
    private static final java.time.format.DateTimeFormatter DISPLAY_TIME=java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    public static final Pattern TITLE=Pattern.compile("^【顾连IT合规】-([A-Za-z0-9_]{1,64})-BF-(\\d{4}(?:0[1-9]|1[0-2]))-月度$");
    @Autowired private QcBfMapper mail;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcItemMapper items;
    @Autowired private QcOrgMapper orgs;
    @Autowired private QcWorkflowMapper windows;
    @Autowired private QcSubmissionMapper submissions;
    @Autowired private QcFormDefMapper forms;
    @Autowired private QcSamplingMapper sampling;
    @Autowired private QcScopeService scope;
    @Autowired private QcYearService years;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired(required=false) private Clock clock=Clock.systemUTC();
    @Value("${qc.mail.credentials-file:.local/mail-credentials.properties}") private String credentialsFile;
    private record Config(String host,int port,String username,String password,String folder,String key){}

    /** Trusted source registration only; no endpoint allows arbitrary binding. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void registerTask(Long taskId,String businessMonth) {
        if(businessMonth==null || !businessMonth.matches("\\d{4}(?:0[1-9]|1[0-2])"))throw invalid("仅支持1至12月备份业务期");
        int year=Integer.parseInt(businessMonth.substring(0,4));years.lockForRegistration(year);
        var task=tasks.selectTaskForUpdate(taskId);var window=windows.selectWorkflowForUpdate(taskId);
        if(task==null || window==null || !"MAIL".equals(window.getSourceKind()) || !"BATCH".equals(window.getScoringMode())
            || !Objects.equals(year,window.getAssessmentYear()) || !"BF".equals(items.selectItemById(task.getItemId()).getCode())
            || !"F_V3_2026_BF".equals(task.getFormId()))throw invalid("仅可绑定正式BF邮件任务");
        var org=orgs.selectOrgById(task.getOrgId());if(org==null || !"0".equals(org.getStatus()))throw invalid("机构不存在或已停用");
        String key=config().key();var existing=mail.selectBinding(taskId);
        if(existing!=null){if(!businessMonth.equals(existing.get("businessMonth")) || !org.getOrgCode().equals(existing.get("orgCode")) || !key.equals(existing.get("mailboxKey")))throw invalid("已存在不同月份、机构或邮箱绑定，不能静默修改");return;}
        var row=new HashMap<String,Object>();row.put("taskId",taskId);row.put("businessMonth",businessMonth);row.put("orgCode",org.getOrgCode());row.put("mailboxKey",key);
        if(mail.insertBinding(row)!=1)throw invalid("任务邮箱登记失败");mail.ensureMailbox(key);
        if(mail.resetCoverage(key)!=1)throw invalid("邮箱正在读取，请待本轮读取结束后登记新任务");
    }
    public String mailboxKey(){return config().key();}
    public boolean isMailTask(Long taskId){return taskId!=null && mail.selectBinding(taskId)!=null;}

    /** Internal transport adapter. It is deliberately absent from every HTTP upload/controller route. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> ingest(String mailboxKey,long uidValidity,long uid,Instant receivedAt,byte[] eml) {
        if(uidValidity<=0 || uid<=0 || receivedAt==null || eml==null || eml.length==0 || eml.length>QcBfMailCodec.MAX_RAW_BYTES)throw invalid("邮件来源参数或体积无效");
        String subject;try{subject=QcBfMailCodec.subject(eml);}catch(IllegalArgumentException e){return Map.of("state","IGNORED_HEADER");}
        var match=TITLE.matcher(subject);if(!match.matches())return Map.of("state","IGNORED_SUBJECT");
        var binding=mail.selectBindingByPeriod(match.group(1),match.group(2));if(binding==null)return Map.of("state","UNMAPPED");
        if(!Objects.equals(binding.get("mailboxKey"),mailboxKey))throw invalid("来源邮箱与任务登记不一致");
        Long taskId=n(binding.get("taskId"));var hint=windows.selectWorkflow(taskId);if(hint==null)throw invalid("邮件任务窗口不存在");
        // Once the task is immutable, later original mail may be retained without reopening year scores.
        if(windows.selectFreeze(taskId)==null)years.lockForMaterialWrite(hint.getAssessmentYear());
        var task=tasks.selectTaskForUpdate(taskId);var window=windows.selectWorkflowForUpdate(taskId);
        if(task==null || window==null || !"MAIL".equals(window.getSourceKind()))throw invalid("邮件任务配置已变化");
        String hash=QcBfMailCodec.hash(eml);var sameUid=mail.selectByUid(mailboxKey,uidValidity,uid);
        if(sameUid!=null){
            if(!hash.equals(sameUid.get("rawSha256")) || !instant(sameUid.get("receivedAt")).equals(receivedAt.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)))throw invalid("同一邮箱UID出现不同原件或收信时间，暂停处理以保护历史");
            if(!"FUTURE_RECEIPT".equals(sameUid.get("processingState")) || receivedAt.isAfter(clock.instant()))return Map.of("mailId",sameUid.get("mailId"),"state",sameUid.get("processingState"),"replayed",true);
            // The QA/business clock has caught up. Re-evaluate this same immutable original, not a new receipt.
        }
        QcBfMailCodec.Mail decoded=null;String parseError=null;try{decoded=QcBfMailCodec.parse(eml);}catch(IllegalArgumentException e){parseError=e.getMessage();}
        String messageId=decoded==null?"":decoded.messageId();String midHash=messageId.isBlank()?null:QcBfMailCodec.hash(messageId.getBytes(StandardCharsets.UTF_8));
        String state="RECEIVED",reason="";var duplicate=mail.selectDuplicate(taskId,hash,midHash);
        if(sameUid!=null && duplicate!=null && Objects.equals(sameUid.get("mailId"),duplicate.get("mailId")))duplicate=null;
        Instant receivedSecond=receivedAt.truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var time=QcWorkflowWindow.of(QcWorkflowService.businessDate(window.getOpeningDate()),QcWorkflowService.businessDate(window.getNormalDueDate()),window.getLateEnabled(),window.getGraceDays());
        if(duplicate!=null && hash.equals(duplicate.get("rawSha256"))){state="DUPLICATE";reason="同一原件重复收取，未增加提交版本";}
        else if(time.stateAt(receivedSecond)==QcWorkflowWindow.State.NOT_OPEN || time.stateAt(receivedSecond)==QcWorkflowWindow.State.CLOSED){state="OUTSIDE_WINDOW";reason="邮件实际到达时间不在任务窗口内";}
        else if(receivedAt.isAfter(clock.instant())){state="FUTURE_RECEIPT";reason="服务器收信时间晚于当前业务时间，暂不生效";}
        else if(windows.selectFreezeForUpdate(taskId)!=null){state="AFTER_FREEZE";reason="材料已冻结，补扫原件仅留存，不改冻结结果";}
        else {var current=mail.selectEffective(taskId);if(current!=null && (receivedSecond.isBefore(instant(current.get("receivedAt")))
            || receivedSecond.equals(instant(current.get("receivedAt"))) && (uidValidity!=n(current.get("uidValidity")) || uid<=n(current.get("mailUid"))))){state="OLDER_RECEIPT";reason="已有更晚收信材料，本原件仅保留历史";}}
        var row=new HashMap<String,Object>();row.put("taskId",taskId);row.put("mailboxKey",mailboxKey);row.put("uidValidity",uidValidity);row.put("mailUid",uid);
        row.put("subject",subject);row.put("receivedAt",Date.from(receivedSecond));row.put("rawSha256",hash);row.put("messageIdHash",midHash);row.put("rawEml",eml.length>BLOB_CHUNK_BYTES?new byte[0]:eml);
        row.put("plainText",decoded==null?"无法安全解析MIME，请下载原邮件核验。":decoded.plainText());row.put("processingState",state);row.put("stateReason",reason);row.put("createdAt",Date.from(clock.instant()));
        Long mailId;
        if(sameUid==null){
            if(mail.insertMessage(row)!=1)throw invalid("原邮件留存失败");mailId=n(row.get("mailId"));
            if(eml.length>BLOB_CHUNK_BYTES)storeChunks(mailId,"RAW",eml,hash);
            if(decoded!=null){int no=0;for(var part:decoded.attachments()){var file=new HashMap<String,Object>();file.put("mailId",mailId);file.put("partNo",++no);file.put("fileName",part.fileName());file.put("mimeType",part.mimeType());file.put("byteSize",part.bytes().length);file.put("sha256",part.sha256());file.put("bodyBytes",part.bytes().length>BLOB_CHUNK_BYTES?new byte[0]:part.bytes());if(mail.insertPart(file)!=1)throw invalid("MIME附件留存失败");if(part.bytes().length>BLOB_CHUNK_BYTES)storeChunks(mailId,"PART:"+n(file.get("partId")),part.bytes(),part.sha256());}}
        }else mailId=n(sameUid.get("mailId"));
        if(!state.equals("RECEIVED")){if(sameUid!=null)mail.updateMessageState(mailId,state,null,reason);return Map.of("mailId",mailId,"state",state,"replayed",false);}
        var latest=submissions.selectLatestForUpdate(taskId);if(latest!=null && !Set.of("已提交","已撤回").contains(latest.getStatus()))throw invalid("任务材料状态异常，原邮件与新版本事务回滚");
        var form=forms.selectFormById(task.getFormId());if(form==null)throw invalid("邮件专用表单定义不存在");
        JSONObject values=JSONObject.of("mailId",mailId,"subject",subject,"receivedAt",receivedSecond.atZone(QcWorkflowWindow.BUSINESS_ZONE).toOffsetDateTime().toString(),"rawSha256",hash);
        var sub=new QcSubmission();sub.setTaskId(taskId);sub.setVersionNo(latest==null?1:latest.getVersionNo()+1);sub.setRequestKey(UUID.nameUUIDFromBytes((mailboxKey+":"+uidValidity+":"+uid).getBytes(StandardCharsets.UTF_8)).toString());sub.setRequestHash(QcBfMailCodec.hash(values.toJSONString().getBytes(StandardCharsets.UTF_8)));
        sub.setFormVersion(form.getVersion());sub.setFormSnapshotJson(form.getFormJson());sub.setRuleSnapshotJson(JSONObject.of("workflowVersion",2,"policyVersion",window.getPolicyVersion(),"fullScore",window.getFullScoreSnapshot(),"initialRule",JSON.parseObject(window.getInitialRuleJson())).toJSONString());
        sub.setValuesJson(values.toJSONString());sub.setStatus("已提交");sub.setSubmitSource("email");sub.setSubmittedBy(0L);sub.setSubmittedTime(Date.from(receivedSecond));
        if(submissions.insertSubmission(sub)!=1)throw invalid("邮件对应提交保存失败");task.setStatus("已提交");if(tasks.updateTaskStatus(task)!=1)throw invalid("邮件任务状态保存失败");
        if(mail.updateMessageState(mailId,"APPLIED",sub.getSubId(),parseError==null?"原邮件已关联本月任务；内容由正常抽样核验":"原邮件已收报；MIME未安全拆分，请下载完整原件复核，不因此自动扣分")!=1)throw invalid("原邮件提交引用失败");
        return Map.of("mailId",mailId,"subId",sub.getSubId(),"state","APPLIED","replayed",false);
    }

    /** Network operations hold no task/year lock; each imported receipt commits before cursor progression. */
    public Map<String,Object> scanInbox(int limit) {
        if(limit<1||limit>5000)throw invalid("单次读取数量须为1至5000");Config config=config();String token=UUID.randomUUID().toString();Date leaseNow=new Date();mail.ensureMailbox(config.key());
        if(mail.acquireLease(config.key(),token,new Date(leaseNow.getTime()+15*60*1000),leaseNow)!=1)throw invalid("邮箱正在读取，请稍后刷新");
        Instant through=clock.instant();int seen=0,matched=0,applied=0,retained=0,outsideWindow=0,futureReceipt=0,quarantined=0,totalCandidates=0;
        String error=null;boolean complete=false;long cursorUid=0L;boolean cursorBlockedByFuture=false;
        try(var client=new QcBfImapClient(config.host(),config.port(),config.username(),config.password(),config.folder())) {
            if(mail.initializeUid(config.key(),token,client.uidValidity())!=1)throw invalid("邮箱读取锁已失效");
            cursorUid=n(mail.selectMailbox(config.key()).get("scannedUid"));
            LocalDate earliest=mail.selectBindings().stream().filter(b->config.key().equals(b.get("mailboxKey")))
                .map(b->windows.selectWorkflow(n(b.get("taskId")))).filter(Objects::nonNull).map(w->QcWorkflowService.businessDate(w.getOpeningDate())).filter(Objects::nonNull).min(LocalDate::compareTo).orElseThrow(()->invalid("尚无启用的BF任务，不读取私人邮箱"));
            List<Long> ids=client.searchAfter(cursorUid,earliest);
            totalCandidates=ids.size();
            List<Long> batchTarget=ids.subList(0,Math.min(limit,ids.size()));
            var transaction=new TransactionTemplate(transactions);transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            final int chunkSize=200;
            for(int start=0;start<batchTarget.size();start+=chunkSize) {
                List<Long> chunk=batchTarget.subList(start,Math.min(start+chunkSize,batchTarget.size()));
                Map<Long,QcBfImapClient.Metadata> metaMap;
                try { metaMap=client.metadataBatch(chunk); }
                catch(IOException e) {
                    metaMap=new LinkedHashMap<>();
                    for(long uid:chunk)metaMap.put(uid,client.metadata(uid));
                }
                long chunkLastSafeUid=cursorUid;
                for(long uid:chunk) {
                    var metadata=metaMap.get(uid);
                    if(metadata==null){try{metadata=client.metadata(uid);}catch(IOException ignored){seen++;continue;}}
                    String title;try{title=QcBfMailCodec.subject(metadata.headers());}catch(IllegalArgumentException e){title="";}
                    var titleMatch=TITLE.matcher(title);var binding=titleMatch.matches()?mail.selectBindingByPeriod(titleMatch.group(1),titleMatch.group(2)):null;
                    if(binding!=null && config.key().equals(binding.get("mailboxKey"))) {
                        matched++;
                        final String matchedTitle=title;
                        final QcBfImapClient.Metadata m=metadata;
                        Map<String,Object> result;
                        if(m.size()>QcBfMailCodec.MAX_RAW_BYTES){result=transaction.execute(tx->quarantineOversize(config.key(),client.uidValidity(),uid,m.receivedAt(),matchedTitle,m.size()));quarantined++;}
                        else {byte[] eml=client.raw(uid);result=transaction.execute(tx->ingest(config.key(),client.uidValidity(),uid,m.receivedAt(),eml));}
                        String st=String.valueOf(result.get("state"));
                        if("APPLIED".equals(st))applied++;
                        else if("OUTSIDE_WINDOW".equals(st)){outsideWindow++;retained++;}
                        else if("FUTURE_RECEIPT".equals(st)){futureReceipt++;retained++;cursorBlockedByFuture=true;error="RECEIPT_REQUIRES_ATTENTION";}
                        else retained++;
                    }
                    seen++;
                    if(!cursorBlockedByFuture)chunkLastSafeUid=uid;
                }
                if(!cursorBlockedByFuture && chunkLastSafeUid>cursorUid) {
                    if(mail.advanceCursor(config.key(),token,chunkLastSafeUid)!=1)throw invalid("邮箱读取锁已失效");
                    cursorUid=chunkLastSafeUid;
                }
            }
            complete=seen==ids.size() && !cursorBlockedByFuture;
        }catch(Exception e){error=e instanceof ServiceException?"RECEIPT_REQUIRES_ATTENTION":"MAIL_READ_FAILED";}
        if(mail.finishScan(config.key(),token,complete&&error==null?Date.from(through):null,error)!=1)throw invalid("邮箱读取状态冲突，请重新核对");
        var out=new LinkedHashMap<String,Object>();
        out.put("scanned",seen);out.put("remaining",Math.max(0,totalCandidates-seen));out.put("matched",matched);
        out.put("applied",applied);out.put("retained",retained);out.put("outsideWindow",outsideWindow);
        out.put("futureReceipt",futureReceipt);out.put("quarantined",quarantined);out.put("cursorUid",cursorUid);
        out.put("complete",complete);out.put("success",error==null);out.put("error",error==null?"":error);out.put("mailboxMutated",false);
        return out;
    }
    /** Trusted IMAP metadata adapter: no body was fetched, so this is never called a submitted original. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> quarantineOversize(String mailboxKey,long uidValidity,long uid,Instant receivedAt,String subject,long size) {
        if(uidValidity<=0||uid<=0||receivedAt==null||size<=QcBfMailCodec.MAX_RAW_BYTES)throw invalid("隔离邮件来源参数无效");
        var match=TITLE.matcher(Objects.toString(subject,""));if(!match.matches())return Map.of("state","IGNORED_SUBJECT");
        var binding=mail.selectBindingByPeriod(match.group(1),match.group(2));
        if(binding==null)return Map.of("state","UNMAPPED");if(!mailboxKey.equals(binding.get("mailboxKey")))throw invalid("隔离邮件来源与任务不符");
        Long taskId=n(binding.get("taskId"));var hint=windows.selectWorkflow(taskId);if(hint==null)throw invalid("邮件任务窗口不存在");
        if(windows.selectFreeze(taskId)==null)years.lockForMaterialWrite(hint.getAssessmentYear());
        var task=tasks.selectTaskForUpdate(taskId);var window=windows.selectWorkflowForUpdate(taskId);if(task==null || window==null || !"MAIL".equals(window.getSourceKind()))throw invalid("隔离邮件任务配置无效");
        var previous=mail.selectQuarantineUid(mailboxKey,uidValidity,uid);Instant received=receivedAt.truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        if(previous!=null){if(n(previous.get("declaredSize"))!=size || !instant(previous.get("receivedAt")).equals(received) || !subject.equals(previous.get("subject")))throw invalid("同一隔离UID的元数据变化，暂停以便核对");return Map.of("quarantineId",previous.get("quarantineId"),"state",previous.get("processingState"),"rawAvailable",false,"replayed",true);}
        String state="OVERSIZE",reason="原邮件超过20MB，仅保存服务器主题、收信时间和大小；未读取正文、未保存原件，不能预览或据此计作已交。请在最终截止前拆分后重新发送。";
        var time=QcWorkflowWindow.of(QcWorkflowService.businessDate(window.getOpeningDate()),QcWorkflowService.businessDate(window.getNormalDueDate()),window.getLateEnabled(),window.getGraceDays());
        if(time.stateAt(received)==QcWorkflowWindow.State.NOT_OPEN || time.stateAt(received)==QcWorkflowWindow.State.CLOSED){state="OUTSIDE_WINDOW";reason="超过20MB且实际收信时间不在本任务窗口内；仅留服务器元数据，不影响本期冻结。";}
        else if(windows.selectFreezeForUpdate(taskId)!=null){state="AFTER_FREEZE";reason="超过20MB且本任务已冻结；仅留服务器元数据，不改既有材料和得分。";}
        var row=new HashMap<String,Object>();row.put("taskId",taskId);row.put("mailboxKey",mailboxKey);row.put("uidValidity",uidValidity);row.put("mailUid",uid);row.put("subject",subject);row.put("receivedAt",Date.from(received));row.put("declaredSize",size);row.put("processingState",state);row.put("stateReason",reason);row.put("createdAt",Date.from(clock.instant()));
        if(mail.insertQuarantine(row)!=1)throw invalid("超限邮件隔离记录保存失败");return Map.of("quarantineId",row.get("quarantineId"),"state",state,"rawAvailable",false,"replayed",false);
    }
    /** A successful complete scan after cutoff is a prerequisite for missing-email grading. */
    public void beforeFreeze(Long taskId) {
        var binding=mail.selectBinding(taskId);if(binding==null)throw invalid("BF任务未登记邮箱通道");
        var mailbox=mail.selectMailbox(String.valueOf(binding.get("mailboxKey")));var window=windows.selectWorkflow(taskId);
        if(window==null || mailbox==null || mailbox.get("lastError")!=null || mailbox.get("successThrough")==null
            || instant(mailbox.get("successThrough")).isBefore(window.getFinalEndAt().toInstant()))throw invalid("本月邮件尚未完成截止后的成功读取，暂停冻结，不能把邮箱故障当缺报扣分");
        if(!mail.selectUnresolvedQuarantines(taskId).isEmpty())throw invalid("本月存在超过20MB且未由后续有效及时邮件替代的原件，仅本任务暂停冻结；请拆分后在最终截止前重发，或联系运维核对，不能把技术隔离直接算缺报");
    }
    public Map<String,Object> pageData(Long taskId) {
        var task=tasks.selectTaskById(taskId);scope.checkTaskAccess(task);var binding=mail.selectBinding(taskId);if(binding==null)throw invalid("该任务不是邮件填报任务");
        var window=windows.selectWorkflow(taskId);var frozen=windows.selectFreeze(taskId);
        var mailbox=mail.selectMailbox(String.valueOf(binding.get("mailboxKey")));
        String recipientEmail="";
        try{recipientEmail=config().username();}catch(RuntimeException ignored){}
        var effective=Optional.ofNullable(mail.selectEffective(taskId)).map(this::view).orElse(Map.of());
        var messages=mail.selectMessages(taskId).stream().map(this::view).toList();
        var quarantines=mail.selectQuarantines(taskId).stream().map(q->{
            var copy=new HashMap<>(q);
            var zoned=instant(q.get("receivedAt")).atZone(QcWorkflowWindow.BUSINESS_ZONE);
            copy.put("receivedAt",zoned.toOffsetDateTime().toString());
            copy.put("receivedAtDisplay",zoned.format(DISPLAY_TIME));
            copy.put("rawAvailable",false);
            return copy;
        }).toList();
        LocalDate openDate=window==null?null:QcWorkflowService.businessDate(window.getOpeningDate());
        LocalDate normalDue=window==null?null:QcWorkflowService.businessDate(window.getNormalDueDate());
        QcWorkflowWindow time=window==null?null:QcWorkflowWindow.of(openDate,normalDue,window.getLateEnabled(),window.getGraceDays());
        LocalDate finalDue=time==null?normalDue:time.getFinalDeadlineDate();
        QcWorkflowWindow.State windowState=time==null?null:time.stateAt(clock.instant());
        boolean isFrozen=frozen!=null;
        boolean hasFrozenSub=isFrozen && frozen.getFrozenSubId()!=null;
        boolean overdueUnfrozen=!isFrozen && windowState==QcWorkflowWindow.State.CLOSED;
        String bannerTone,bannerTitle,bannerDesc;
        if(hasFrozenSub){
            bannerTone="ok";bannerTitle="已冻结 · 已收报";
            bannerDesc="本周期备份邮件已按最终截止时点冻结锁档，后续抽样复核将直接核验锁档原件。";
        }else if(isFrozen){
            bannerTone="danger";bannerTitle="已冻结 · 缺报";
            bannerDesc="本周期最终截止前未收到窗口内有效邮件，已按规则冻结为缺报。";
        }else if(!effective.isEmpty()){
            bannerTone="ok";bannerTitle="已收报 · 当前生效";
            bannerDesc="系统已成功接收并关联最新有效备份邮件；窗口截止前如有重发，将以窗口内最新有效邮件覆盖生效并保留全部历史。";
        }else if(overdueUnfrozen){
            bannerTone="danger";bannerTitle="已逾期（待冻结）";
            bannerDesc="已超过最终截止日且未收到窗口内有效邮件，待系统完成邮箱完整性同步与冻结处理。";
        }else if(windowState==QcWorkflowWindow.State.NOT_OPEN){
            bannerTone="muted";bannerTitle="未开放";
            bannerDesc="本周期尚未到达开放日，请于开放日之后发送邮件；提前发送的邮件将标记为窗外留存。";
        }else{
            bannerTone="warn";bannerTitle="待收报";
            bannerDesc="请按下方收报邮箱与标准主题发送真实备份月报邮件，系统定时只读同步收件箱后将自动展示收报结果。";
        }
        String lastSyncTime=mailbox==null||mailbox.get("successThrough")==null?"":instant(mailbox.get("successThrough")).atZone(QcWorkflowWindow.BUSINESS_ZONE).format(DISPLAY_TIME);
        String syncError=mailbox==null?"尚未读取":Objects.toString(mailbox.get("lastError"),"");
        boolean syncHealthy=mailbox!=null && mailbox.get("successThrough")!=null && syncError.isBlank();
        var out=new LinkedHashMap<String,Object>();
        out.put("task",task);
        out.put("businessMonth",binding.get("businessMonth"));
        out.put("recipientEmail",recipientEmail);
        out.put("subjectTemplate","【顾连IT合规】-"+binding.get("orgCode")+"-BF-"+binding.get("businessMonth")+"-月度");
        out.put("openDate",openDate==null?"":openDate.toString());
        out.put("normalDue",normalDue==null?"":normalDue.toString());
        out.put("finalDue",finalDue==null?"":finalDue.toString());
        out.put("frozen",isFrozen);
        out.put("overdueUnfrozen",overdueUnfrozen);
        out.put("bannerTone",bannerTone);
        out.put("bannerTitle",bannerTitle);
        out.put("bannerDesc",bannerDesc);
        out.put("lastSyncTime",lastSyncTime);
        out.put("syncError",syncError);
        out.put("syncHealthy",syncHealthy);
        out.put("messages",messages);
        out.put("quarantines",quarantines);
        out.put("effective",effective);
        return out;
    }
    /** Called after the normal review service has established the owned/current-or-historical freeze. */
    public Map<String,Object> reviewMaterial(Long reviewTaskId,Long freezeId) {
        var frozen=reviewFreeze(reviewTaskId,freezeId);if(frozen.getFrozenSubId()==null)return Map.of();
        var sub=submissions.selectSubmissionById(frozen.getFrozenSubId());if(sub==null || !"email".equals(sub.getSubmitSource()))throw invalid("复核材料不是邮箱原件");
        Long id=JSON.parseObject(sub.getValuesJson()).getLong("mailId");var result=view(requiredMessage(id));result.put("reviewTaskId",reviewTaskId);result.put("freezeId",freezeId);result.put("mailId",id);return result;
    }
    public Map<String,Object> resolveRaw(Long mailId,Long reviewTaskId,Long freezeId) {
        authorizeMail(mailId,reviewTaskId,freezeId);var result=mail.selectRaw(mailId);if(result==null)throw invalid("原邮件不存在");return checkedBytes(result,"BF-原邮件-"+mailId+".eml");
    }
    public Map<String,Object> resolvePart(Long partId,Long reviewTaskId,Long freezeId) {
        var part=mail.selectPart(partId);if(part==null)throw invalid("邮件附件不存在");authorizeMail(n(part.get("mailId")),reviewTaskId,freezeId);return checkedBytes(part,String.valueOf(part.get("fileName")));
    }
    private Map<String,Object> checkedBytes(Map<String,Object> source,String name){
        var result=new HashMap<>(source);if(!(result.get("bodyBytes") instanceof byte[] stored))throw invalid("邮件原件数据不存在");
        byte[] bytes=stored;
        if(stored.length==0 && !QcBfMailCodec.hash(stored).equals(result.get("sha256")))bytes=readChunks(n(result.get("mailId")),result.get("partId")==null?"RAW":"PART:"+n(result.get("partId")),String.valueOf(result.get("sha256")));
        if(bytes.length>QcBfMailCodec.MAX_RAW_BYTES || !QcBfMailCodec.hash(bytes).equals(result.get("sha256")))throw invalid("邮件原件校验失败，不能提供不完整证据");
        result.put("bodyBytes",bytes);result.put("fileName",QcBfMailCodec.safeName(name));return result;
    }
    /** A whole-object manifest plus individually hashed <=256KiB rows avoids 4MiB packet limits. */
    private void storeChunks(Long mailId,String contentKey,byte[] bytes,String hash) {
        if(bytes.length==0 || bytes.length>QcBfMailCodec.MAX_RAW_BYTES)throw invalid("邮件分块体积无效");
        int count=(bytes.length+BLOB_CHUNK_BYTES-1)/BLOB_CHUNK_BYTES;
        for(int index=0;index<=count;index++) {
            byte[] body=index==0?new byte[0]:Arrays.copyOfRange(bytes,(index-1)*BLOB_CHUNK_BYTES,Math.min(index*BLOB_CHUNK_BYTES,bytes.length));
            var chunk=new HashMap<String,Object>();chunk.put("mailId",mailId);chunk.put("contentKey",contentKey);chunk.put("chunkNo",index);chunk.put("byteCount",bytes.length);chunk.put("chunkCount",count);chunk.put("wholeSha256",hash);chunk.put("chunkSha256",QcBfMailCodec.hash(body));chunk.put("bodyBytes",body);
            if(mail.insertBlobChunk(chunk)!=1)throw invalid("邮件分块留存失败，整封收报已回滚");
        }
    }
    /** Fetch one bounded row at a time; validate the complete evidence before the HTTP body is written. */
    private byte[] readChunks(Long mailId,String contentKey,String expectedHash) {
        var header=mail.selectBlobChunk(mailId,contentKey,0);if(header==null)throw invalid("邮件分块清单缺失");
        long size=n(header.get("byteCount")),count=n(header.get("chunkCount"));
        if(size<=0 || size>QcBfMailCodec.MAX_RAW_BYTES || count!=(size+BLOB_CHUNK_BYTES-1)/BLOB_CHUNK_BYTES
            || !expectedHash.equals(header.get("wholeSha256")) || !(header.get("bodyBytes") instanceof byte[] manifest) || manifest.length!=0
            || !QcBfMailCodec.hash(manifest).equals(header.get("chunkSha256")) || mail.countBlobChunks(mailId,contentKey)!=count+1)throw invalid("邮件分块清单校验失败");
        var output=new ByteArrayOutputStream((int)size);
        for(int index=1;index<=count;index++) {
            var row=mail.selectBlobChunk(mailId,contentKey,index);
            int expectedSize=(int)Math.min(BLOB_CHUNK_BYTES,size-(long)(index-1)*BLOB_CHUNK_BYTES);
            if(row==null || n(row.get("chunkNo"))!=index || n(row.get("byteCount"))!=size || n(row.get("chunkCount"))!=count
                || !expectedHash.equals(row.get("wholeSha256")) || !(row.get("bodyBytes") instanceof byte[] body) || body.length!=expectedSize
                || !QcBfMailCodec.hash(body).equals(row.get("chunkSha256")))throw invalid("邮件分块内容缺失或损坏，不能提供不完整证据");
            output.writeBytes((byte[])row.get("bodyBytes"));
        }
        byte[] bytes=output.toByteArray();if(bytes.length!=size || !QcBfMailCodec.hash(bytes).equals(expectedHash))throw invalid("邮件完整原件摘要不一致");return bytes;
    }
    private void authorizeMail(Long mailId,Long reviewTaskId,Long freezeId) {
        var message=requiredMessage(mailId);
        if(scope.isReviewer()){
            if(reviewTaskId==null || freezeId==null)throw invalid("请从本人复核任务查看邮件");var frozen=reviewFreeze(reviewTaskId,freezeId);
            var sub=frozen.getFrozenSubId()==null?null:submissions.selectSubmissionById(frozen.getFrozenSubId());
            if(sub==null || !Objects.equals(JSON.parseObject(sub.getValuesJson()).getLong("mailId"),mailId))throw invalid("邮件不属于此复核快照");
        }else scope.checkTaskAccess(tasks.selectTaskById(n(message.get("taskId"))));
    }
    private QcTaskFreeze reviewFreeze(Long reviewTaskId,Long freezeId) {
        scope.checkReviewRole();var review=sampling.selectReviewTask(reviewTaskId);if(verdicts.selectActiveReviewer(ShiroUtils.getUserId())==null || review==null || !Objects.equals(review.getReviewerId(),ShiroUtils.getUserId()) || "PENDING_ASSIGNMENT".equals(review.getStatus()))throw invalid("无权查看此复核邮件");
        var owned=windows.selectFreeze(tasksFromFreeze(review.getFreezeId()));var target=windows.selectFreeze(tasksFromFreeze(freezeId));
        if(owned==null || target==null || target.getFrozenSubId()==null)throw invalid("冻结邮件不存在");
        var ownTask=tasks.selectTaskById(owned.getTaskId());var task=tasks.selectTaskById(target.getTaskId());var ow=windows.selectWorkflow(owned.getTaskId());var tw=windows.selectWorkflow(target.getTaskId());
        if(!Objects.equals(ownTask.getOrgId(),task.getOrgId()) || !Objects.equals(ownTask.getItemId(),task.getItemId()) || !Objects.equals(target.getFreezeId(),owned.getFreezeId()) && !tw.getFinalEndAt().before(ow.getFinalEndAt()))throw invalid("只能查看本人任务及同机构同事项前批邮件");return target;
    }
    @Autowired private QcSampleVerdictMapper verdicts;
    private Long tasksFromFreeze(Long freezeId){var frozen=freezeId==null?null:verdicts.selectFreezeById(freezeId);if(frozen==null)throw invalid("冻结邮件不存在");return frozen.getTaskId();}
    private Map<String,Object> requiredMessage(Long id){var row=id==null?null:mail.selectMessage(id);if(row==null)throw invalid("邮件不存在");return row;}
    private Map<String,Object> view(Map<String,Object> row){var result=new LinkedHashMap<String,Object>();for(String key:List.of("mailId","taskId","subject","processingState","stateReason","subId","plainText","rawSha256"))result.put(key,row.get(key));
        result.put("stateLabel",switch(String.valueOf(row.get("processingState"))){case "APPLIED"->"已收报";case "DUPLICATE"->"重复原件";case "MIME_ERROR","IDENTITY_CONFLICT"->"原件需核对";case "FUTURE_RECEIPT"->"待到实际收信日期";case "OUTSIDE_WINDOW"->"不在填报窗口";case "AFTER_FREEZE"->"冻结后留存";case "OLDER_RECEIPT"->"较早历史邮件";default->"已留存";});
        var zoned=instant(row.get("receivedAt")).atZone(QcWorkflowWindow.BUSINESS_ZONE);
        result.put("receivedAt",zoned.toOffsetDateTime().toString());
        result.put("receivedAtDisplay",zoned.format(DISPLAY_TIME));
        result.put("parts",mail.selectParts(n(row.get("mailId"))));return result;}
    public Map<String,Object> status(){if(!scope.isSystemAdmin())throw invalid("仅运维可查看邮箱读取状态");Config c=config();var state=mail.selectMailbox(c.key());return Map.of("configured",true,"mailboxMutated",false,"maxRawBytes",QcBfMailCodec.MAX_RAW_BYTES,"lastError",state==null?"尚未读取":Objects.toString(state.get("lastError"),""),"successThrough",state==null||state.get("successThrough")==null?"":instant(state.get("successThrough")).atZone(QcWorkflowWindow.BUSINESS_ZONE).toOffsetDateTime().toString());}
    public void checkOps(){if(!scope.isSystemAdmin())throw invalid("仅系统运维可触发邮箱读取");}
    private Config config() {
        var props=new Properties();try(var reader=new java.io.PushbackReader(Files.newBufferedReader(Path.of(credentialsFile),StandardCharsets.UTF_8),1)){int first=reader.read();if(first>=0 && first!=0xfeff)reader.unread(first);props.load(reader);}catch(IOException e){throw invalid("邮箱读取授权未配置");}
        String host=props.getProperty("qc.mail.host","imap.qq.com").trim(),folder=props.getProperty("qc.mail.folder","INBOX").trim(),username=props.getProperty("qc.mail.username","").trim(),password=props.getProperty("qc.mail.auth-code","").trim();int port;
        try{port=Integer.parseInt(props.getProperty("qc.mail.port","993"));}catch(NumberFormatException e){throw invalid("邮箱端口配置无效");}
        if(username.isBlank()||password.isBlank()||!host.matches("[A-Za-z0-9.-]{1,200}")||port<1||port>65535||folder.isBlank())throw invalid("邮箱连接配置不完整");
        String key=QcBfMailCodec.hash(JSONArray.of(host.toLowerCase(Locale.ROOT),port,username.toLowerCase(Locale.ROOT),folder).toJSONString().getBytes(StandardCharsets.UTF_8));return new Config(host,port,username,password,folder,key);
    }
    private static Long n(Object value){if(value instanceof Number number)return number.longValue();throw invalid("邮件记录编号无效");}
    private static Instant instant(Object value){if(value instanceof Date date)return date.toInstant();if(value instanceof LocalDateTime date)return date.atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant();if(value instanceof Instant instant)return instant;throw invalid("邮件时间字段无效");}
    private static ServiceException invalid(String text){return new ServiceException("BF邮件："+text);}
}
