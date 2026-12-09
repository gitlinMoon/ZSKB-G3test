package com.ca.report.it.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;

/** Continuous annual collection. A real session/case remains one record across upload versions. */
@Service
public class QcAnnualMaterialService {
    @Autowired private QcAnnualMaterialMapper annual;
    @Autowired private QcWorkflowMapper workflows;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcSubmissionMapper submissions;
    @Autowired private QcFormDefMapper forms;
    @Autowired private QcItemMapper items;
    @Autowired private QcAttachmentMapper attachments;
    @Autowired @org.springframework.context.annotation.Lazy private QcAttachmentService attachmentService;
    @Autowired private QcScopeService scope;
    @Autowired private QcYearService years;
    @Autowired(required=false) private Clock clock=Clock.systemUTC();

    /** Called inside the year/cohort/task registration transaction, after the final workflow was inserted. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void registerCollection(QcWorkflowTask finalWorkflow,int requiredCount,BigDecimal missingPer,
                                   String recordRuleJson,String eventDateField) {
        if(finalWorkflow==null || !"ANNUAL_COUNT".equals(finalWorkflow.getScoringMode())
                || !"FINAL".equals(finalWorkflow.getAssessmentPhase()) || finalWorkflow.getTaskId()==null)
            throw new ServiceException("年度材料集合必须绑定年度收口任务");
        QcTask task=tasks.selectTaskForUpdate(finalWorkflow.getTaskId());
        identity(task);
        QcWorkflowTask stored=workflows.selectWorkflowForUpdate(finalWorkflow.getTaskId());
        if(task==null || stored==null || !"ANNUAL_COUNT".equals(stored.getScoringMode())
                || !"FINAL".equals(stored.getAssessmentPhase()))throw new ServiceException("年度收口任务尚未注册");
        if(annual.selectCollectionForUpdate(task.getTaskId())!=null)throw new ServiceException("年度材料集合已配置，不能静默修改");
        if(requiredCount<1 || requiredCount>10000 || missingPer==null || missingPer.signum()<0
                || missingPer.stripTrailingZeros().scale()>2)throw new ServiceException("年度要求数量及每缺一例扣分配置无效");
        var missing=QcInitialScoring.evaluate(recordRuleJson,stored.getFullScoreSnapshot(),null,false);
        if(missing.deductAmount().signum()!=0)throw new ServiceException("逐记录规则的整次缺报须为0，年度缺量只在收口计算");
        QcFormDef form=forms.selectFormById(task.getFormId());
        if(form==null || !"0".equals(form.getStatus()))throw new ServiceException("年度记录表单不存在或已停用");
        String schema=QcFormUtils.filterForItem(form.getFormJson(),task.getItemNo());
        Map<String,String> fields=new HashMap<>();
        for(Object raw:JSON.parseObject(schema).getJSONArray("fields")) {
            var field=(JSONObject)raw;fields.put(field.getString("key"),field.getString("type"));
        }
        for(Object raw:JSON.parseObject(recordRuleJson).getJSONArray("checks")) {
            var c=(JSONObject)raw;String op=c.getString("op");
            if(Set.of("all_attachments_missing","any_attachments_missing").contains(op)) {
                for(Object key:c.getJSONArray("fields"))if(!Set.of("file","photo").contains(fields.get(String.valueOf(key))))
                    throw new ServiceException("逐记录附件缺漏规则必须关联有效附件字段");
                continue;
            }
            if("rate".equals(op)) {
                if(!"number".equals(fields.get(c.getString("num"))) || !"number".equals(fields.get(c.getString("den"))))
                    throw new ServiceException("逐记录比例规则须关联两个有效数量字段");
                continue;
            }
            String type=fields.get(c.getString("field"));
            boolean matches=switch(op) {
                case "bool_false" -> "boolean".equals(type);
                case "count_lt", "count_gt" -> "number".equals(type);
                case "row_count_lt" -> "table".equals(type);
                case "attachment_count_lt" -> "file".equals(type)||"photo".equals(type);
                case "natural_months_lt" -> "date".equals(type);
                default -> false;
            };
            if(!matches)throw new ServiceException("逐记录初判字段与表单不匹配");
        }
        if(eventDateField!=null && eventDateField.isBlank())eventDateField=null;
        if(eventDateField!=null && !"date".equals(fields.get(eventDateField)))
            throw new ServiceException("业务发生日期须对应表单日期字段");
        QcAnnualCollection collection=new QcAnnualCollection();
        collection.setCollectionTaskId(task.getTaskId());collection.setOrgId(task.getOrgId());collection.setItemId(task.getItemId());
        collection.setAssessmentYear(stored.getAssessmentYear());collection.setRequiredCount(requiredCount);
        collection.setMissingPerRecord(missingPer);collection.setRecordRuleJson(recordRuleJson);collection.setEventDateField(eventDateField);
        if(annual.insertCollection(collection)!=1)throw new ServiceException("年度材料集合保存失败");
    }

    public Long selectAnchorTaskId(Long taskId) {
        var w=taskId==null?null:workflows.selectWorkflow(taskId);
        if(w==null || !"ANNUAL_COUNT".equals(w.getScoringMode()))return null;
        return "FINAL".equals(w.getAssessmentPhase())?taskId:w.getCollectionTaskId();
    }

    private QcWorkflowWindow window(QcWorkflowTask w) {
        if(w==null || w.getLateEnabled()==null || w.getGraceDays()==null)throw new ServiceException("年度收口窗口配置缺失");
        try{return QcWorkflowWindow.of(day(w.getOpeningDate()),day(w.getNormalDueDate()),w.getLateEnabled(),w.getGraceDays());}
        catch(IllegalArgumentException e){throw new ServiceException(e.getMessage());}
    }
    private QcWorkflowWindow registrationWindow(QcWorkflowTask workflow) {
        return QcWorkflowWindow.of(LocalDate.of(workflow.getAssessmentYear() - 1, 11, 5),
                day(workflow.getNormalDueDate()), workflow.getLateEnabled(), workflow.getGraceDays());
    }

    public void checkFinalOpening(Long taskId) {
        var workflow = configured(taskId);
        if (window(workflow).stateAt(clock) == QcWorkflowWindow.State.NOT_OPEN)
            throw new ServiceException("年度收口尚未开放，请从日常案例登记入口填写");
    }

    private static LocalDate day(Date d){return d==null?null:Instant.ofEpochMilli(d.getTime()).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();}
    private QcWorkflowTask configured(Long anchor) {
        var w=anchor==null?null:workflows.selectWorkflow(anchor);
        if(w==null || !"ANNUAL_COUNT".equals(w.getScoringMode()) || !"FINAL".equals(w.getAssessmentPhase()))
            throw new ServiceException("请选择有效的年度材料填报任务");
        return w;
    }
    private QcTask lockAnchor(Long anchor) {
        var existing=configured(anchor); // Read metadata before the authoritative year lock.
        years.lockForMaterialWrite(existing.getAssessmentYear());
        QcTask task=tasks.selectTaskForUpdate(anchor);scope.checkTaskWriteAccess(task);identity(task);
        return task;
    }
    private void identity(QcTask task) {
        if(task==null)return;
        QcItem item=items.selectItemById(task.getItemId());
        if(item==null)throw new ServiceException("年度事项定义不存在");
        task.setItemNo(item.getNo());task.setItemCode(item.getCode());
    }
    private void writable(QcTask task,QcWorkflowTask w) {
        writable(task,w,clock.instant());
    }
    private void writable(QcTask task,QcWorkflowTask w,Instant acceptedAt) {
        if(!"ANNUAL_COUNT".equals(w.getScoringMode()) || !"FINAL".equals(w.getAssessmentPhase()))
            throw new ServiceException("阶段任务仅供快照查看，请从年度材料入口填写");
        var state=registrationWindow(w).stateAt(acceptedAt);
        if(state==QcWorkflowWindow.State.NOT_OPEN)throw new ServiceException("年度材料填报尚未开放");
        if(state==QcWorkflowWindow.State.CLOSED || workflows.selectFreezeForUpdate(task.getTaskId())!=null)
            throw new ServiceException("年度材料已到收口截止，不能新增、撤回或修改");
    }
    private void recordWritable(QcAnnualRecord record) {
        recordWritable(record,clock.instant());
    }
    private void recordWritable(QcAnnualRecord record,Instant acceptedAt) {
        if(record.getLockedSubId()!=null)throw new ServiceException("本条材料已复核定档，不能撤回、补传或替换");
        if(awaitingStageArchive(record,acceptedAt))
            throw new ServiceException("本条材料已达到阶段截止，正在归档，暂不能修改或撤回；可以继续新增其他记录");
        if(!annual.selectBlockingSnapshotsForUpdate(record.getRecordId(),record.getLatestSubId()).isEmpty())
            throw new ServiceException("本条材料已进入冻结抽验，等待复核期间不能修改");
    }
    /** Use current reads after the year/anchor locks, even if registration or another writer just committed. */
    private boolean awaitingStageArchive(QcAnnualRecord record,Instant acceptedAt) {
        for(Date end:annual.selectDueUnfrozenStageEndsForUpdate(record.getCollectionTaskId(),Date.from(acceptedAt))) {
            var event=annual.selectLatestEventBeforeForUpdate(record.getRecordId(),end);
            if(event!=null && "SUBMIT".equals(event.get("action"))
                    && Objects.equals(record.getLatestSubId(),((Number)event.get("subId")).longValue()))return true;
        }
        return false;
    }
    private static void revision(Long expected,Long actual,String label) {
        if(expected==null || expected<0 || !expected.equals(actual))throw new ServiceException(label+"已变化，请刷新后操作");
    }

    @Transactional
    public Map<String,Object> saveRecord(Long collectionTaskId,Long recordId,String valuesJson,String requestKey,
                                          Long collectionRevision,Long recordRevision) {
        if(requestKey==null || !requestKey.matches("[A-Za-z0-9_-]{16,64}"))throw new ServiceException("提交标识无效，请刷新后重试");
        if(recordId!=null && recordId<=0)throw new ServiceException("业务记录编号无效");
        QcTask task=lockAnchor(collectionTaskId);
        var workflow=workflows.selectWorkflowForUpdate(collectionTaskId);
        var collection=annual.selectCollectionForUpdate(collectionTaskId);
        if(collection==null)throw new ServiceException("年度材料规则尚未配置");
        JSONObject values;
        try{values=JSON.parseObject(valuesJson);}catch(RuntimeException e){throw new ServiceException("年度填报数据格式错误");}
        if(values==null)throw new ServiceException("请填写有效材料");
        String requestHash=hash(JSONArray.of(recordId,values).toJSONString());
        QcSubmission prior=submissions.selectByRequest(collectionTaskId,requestKey);
        if(prior!=null) {
            var r=annual.selectRecordBySubmission(prior.getSubId());
            if(r==null || !Objects.equals(prior.getSubmittedBy(),ShiroUtils.getUserId()) || !requestHash.equals(prior.getRequestHash()))
                throw new ServiceException("提交标识已用于其他业务材料，请刷新后重试");
            return saved(r,prior.getSubId(),task,true);
        }
        writable(task,workflow);revision(collectionRevision,task.getRowRevision(),"年度材料集合");
        QcAnnualRecord record=recordId==null?null:annual.selectRecordForUpdate(recordId);
        if(recordId!=null) {
            if(record==null || !collectionTaskId.equals(record.getCollectionTaskId()))throw new ServiceException("业务记录不属于当前年度事项");
            revision(recordRevision,record.getRecordRevision(),"该条记录");recordWritable(record);
        } else if(recordRevision!=null)throw new ServiceException("新增记录不应指定旧版本");
        QcFormDef form=forms.selectFormById(task.getFormId());
        if(form==null || !"0".equals(form.getStatus()))throw new ServiceException("表单不存在或已停用");
        String schema=QcFormUtils.filterForItem(form.getFormJson(),task.getItemNo());
        JSONObject formJson=JSON.parseObject(schema);QcFormValidator.validate(formJson,values,task,LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE)),null,null);
        QcInitialScoring.evaluate(collection.getRecordRuleJson(),workflow.getFullScoreSnapshot(),values,true);
        if(collection.getEventDateField()!=null) {
            LocalDate event;
            try{event=LocalDate.parse(values.getString(collection.getEventDateField()));}
            catch(RuntimeException e){throw new ServiceException("请填写有效业务发生日期");}
            LocalDate from=coverageStart(collection.getAssessmentYear()),through=coverageEnd(collection.getAssessmentYear());
            if(event.isBefore(from) || event.isAfter(through)
                    || event.isAfter(LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE))))
                throw new ServiceException("业务发生日期须在本考核周期（"+from+"至"+through+"）内，且不能晚于今天");
        }
        SortedMap<Long,String> fileIds=new TreeMap<>();
        for(Object raw:formJson.getJSONArray("fields")) {
            var field=(JSONObject)raw;if(!Set.of("file","photo").contains(field.getString("type")))continue;
            JSONArray ids=values.getJSONArray(field.getString("key"));
            if(ids!=null)for(Object id:ids) {
                long att=((Number)id).longValue();
                if(fileIds.put(att,field.getString("key"))!=null)throw new ServiceException("同一附件不能重复用于多个字段");
                attachmentService.validateForSubmission(att,task,null,field.getString("key"));
            }
        }
        QcSubmission latest=submissions.selectLatestForUpdate(collectionTaskId);
        // Validate at the authoritative acceptance instant, after validation/locking work that may cross midnight.
        // Legacy submitted_time is DATETIME(0): truncate, never round, so the event and submission
        // share the same stored second and a pre-midnight acceptance cannot round past the cutoff.
        Instant acceptedAt=clock.instant().truncatedTo(ChronoUnit.SECONDS);writable(task,workflow,acceptedAt);
        if(record!=null)recordWritable(record,acceptedAt);
        QcSubmission sub=new QcSubmission();sub.setTaskId(collectionTaskId);sub.setVersionNo(latest==null?1:Math.addExact(latest.getVersionNo(),1));
        sub.setRequestKey(requestKey);sub.setRequestHash(requestHash);sub.setFormVersion(form.getVersion());sub.setFormSnapshotJson(schema);
        sub.setRuleSnapshotJson(JSONObject.of("workflowVersion",2,"scoringMode","ANNUAL_COUNT","recordRule",JSON.parseObject(collection.getRecordRuleJson())).toJSONString());
        sub.setValuesJson(values.toJSONString());sub.setStatus("已提交");sub.setSubmitSource("pc");sub.setSubmittedBy(ShiroUtils.getUserId());sub.setSubmittedTime(Date.from(acceptedAt));
        if(annual.insertSystemSubmission(sub)!=1)throw new ServiceException("年度材料保存失败");
        for(var file:fileIds.entrySet())attachments.referenceAttachment(sub.getSubId(),file.getKey(),file.getValue());
        if(!fileIds.isEmpty())attachments.linkAttachments("submission",sub.getSubId(),new ArrayList<>(fileIds.keySet()));
        if(record==null) {
            record=new QcAnnualRecord();record.setCollectionTaskId(collectionTaskId);record.setLatestSubId(sub.getSubId());record.setWithdrawn(false);record.setRecordRevision(0L);
            if(annual.insertRecord(record)!=1)throw new ServiceException("业务记录创建失败");
        } else {
            record.setLatestSubId(sub.getSubId());record.setWithdrawn(false);record.setRecordRevision(Math.addExact(record.getRecordRevision(),1L));
            if(annual.updateRecord(record)!=1)throw new ServiceException("业务记录已定档，请刷新后重试");
        }
        event(record,"SUBMIT",acceptedAt);task.setStatus("已提交");tasks.updateTaskStatus(task);task.setRowRevision(task.getRowRevision()+1);
        return saved(record,sub.getSubId(),task,false);
    }

    @Transactional
    public void withdrawRecord(Long collectionTaskId,Long recordId,Long recordRevision) {
        QcTask task=lockAnchor(collectionTaskId);var workflow=workflows.selectWorkflowForUpdate(collectionTaskId);
        if(annual.selectCollectionForUpdate(collectionTaskId)==null)throw new ServiceException("年度材料规则尚未配置");
        writable(task,workflow);QcAnnualRecord record=recordId==null?null:annual.selectRecordForUpdate(recordId);
        if(record==null || !collectionTaskId.equals(record.getCollectionTaskId()))throw new ServiceException("业务记录不存在或不属于当前事项");
        revision(recordRevision,record.getRecordRevision(),"业务记录");
        if(Boolean.TRUE.equals(record.getWithdrawn()))throw new ServiceException("该记录已撤回");
        Instant acceptedAt=clock.instant().truncatedTo(ChronoUnit.SECONDS);writable(task,workflow,acceptedAt);recordWritable(record,acceptedAt);
        record.setWithdrawn(true);record.setRecordRevision(Math.addExact(record.getRecordRevision(),1));
        if(annual.updateRecord(record)!=1)throw new ServiceException("业务记录已定档，不能撤回");
        event(record,"WITHDRAW",acceptedAt);
        boolean any=false;
        for(Long id:annual.selectRecordIdsForUpdate(collectionTaskId)) {
            if(!Boolean.TRUE.equals(annual.selectRecordForUpdate(id).getWithdrawn())){any=true;break;}
        }
        task.setStatus(any?"已提交":"待填报");tasks.updateTaskStatus(task);
    }
    private void event(QcAnnualRecord record,String action,Instant acceptedAt) {
        Map<String,Object> event=new HashMap<>();event.put("recordId",record.getRecordId());event.put("recordRevision",record.getRecordRevision());
        event.put("subId",record.getLatestSubId());event.put("action",action);event.put("effectiveAt",Date.from(acceptedAt));event.put("actorId",ShiroUtils.getUserId());
        if(annual.insertEvent(event)!=1)throw new ServiceException("业务记录版本留痕失败");
    }

    /** Non-counting yearly type declaration. It never creates or qualifies a case record. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> saveDeclaration(Long collectionTaskId,List<String> types,String note,Long rowRevision)
    {
        QcTask task=lockAnchor(collectionTaskId);var config=workflows.selectWorkflowForUpdate(collectionTaskId);
        var collection=annual.selectCollectionForUpdate(collectionTaskId);
        if(collection==null || !"ZHLC".equals(task.getItemCode()) || !com.ca.report.it.util.QcScoreComponents.isV3(collection.getRecordRuleJson()))
            throw new ServiceException("仅新版账号生命周期年度事项支持此声明");
        checkFinalOpening(collectionTaskId);
        revision(rowRevision,task.getRowRevision(),"年度材料");
        if(types==null || types.size()>3 || new HashSet<>(types).size()!=types.size() || !Set.of("新增","变更","禁用").containsAll(types))throw new ServiceException("请选择有效且不重复的账号操作类型");
        if(note==null)note="";if(note.length()>1000)throw new ServiceException("声明说明不能超过1000字");
        Instant accepted=clock.instant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);writable(task,config,accepted);
        var history=collection.getDeclarationJson()==null?new JSONArray():JSON.parseArray(collection.getDeclarationJson());
        var declaration=JSONObject.of("types",new ArrayList<>(types),"note",note.trim(),"revision",history.size()+1,
            "actorId",ShiroUtils.getUserId(),"acceptedAt",accepted.toEpochMilli());
        history.add(declaration);collection.setDeclarationJson(history.toJSONString());
        if(annual.updateDeclaration(collection)!=1)throw new ServiceException("年度声明保存失败");
        tasks.updateTaskStatus(task);task.setRowRevision(task.getRowRevision()+1);
        return Map.of("declaration",declaration,"rowRevision",task.getRowRevision());
    }
    private static JSONObject declarationAt(QcAnnualCollection collection,long before)
    {
        JSONObject result=JSONObject.of("types",new JSONArray(),"note","","revision",0);
        if(collection.getDeclarationJson()!=null)for(Object raw:JSON.parseArray(collection.getDeclarationJson()))
        {var row=(JSONObject)raw;if(row.getLongValue("acceptedAt")<before)result=row;}
        return result;
    }
    private Map<String,Object> saved(QcAnnualRecord record,Long subId,QcTask task,boolean replay) {
        return Map.of("recordId",record.getRecordId(),"subId",subId,"recordRevision",record.getRecordRevision(),"collectionRevision",task.getRowRevision(),"replayed",replay);
    }

    /** Uploads and ordinary collection UI share the anchor's scope and final cutoff. */
    @Transactional
    public void checkCollectionWrite(Long taskId) {
        Long anchor=selectAnchorTaskId(taskId);
        if(anchor==null || !anchor.equals(taskId))throw new ServiceException("请从年度材料入口上传附件");
        QcTask task=lockAnchor(anchor);writable(task,workflows.selectWorkflowForUpdate(anchor));
    }

    public Map<String,Object> data(Long collectionTaskId) {
        var workflow=configured(collectionTaskId);QcTask task=tasks.selectTaskById(collectionTaskId);scope.checkTaskAccess(task);
        identity(task);
        var collection=annual.selectCollection(collectionTaskId);if(collection==null)throw new ServiceException("年度材料规则尚未配置");
        boolean open=Set.of(QcWorkflowWindow.State.OPEN,QcWorkflowWindow.State.GRACE).contains(registrationWindow(workflow).stateAt(clock));
        boolean frozen=workflows.selectFreeze(collectionTaskId)!=null;
        boolean canWrite=open && !frozen && !scope.isSystemAdmin();
        String reason=!open?"尚未开放或已到年度最终截止":frozen?"年度材料已冻结，仅供查看":scope.isSystemAdmin()?"系统管理员不参与材料填报，仅供查看":"";
        List<Map<String,Object>> rows=annual.selectRecords(collectionTaskId);
        for(var row:rows) {
            row.put("formJson",row.get("formSnapshotJson"));
            boolean locked=row.get("lockedSubId")!=null;
            boolean pending=annual.countPendingReviewForRecordVersion(((Number)row.get("recordId")).longValue(),((Number)row.get("subId")).longValue())>0;
            boolean archiving=annual.countDueUnfrozenStagesForRecord(((Number)row.get("recordId")).longValue(),((Number)row.get("subId")).longValue(),Date.from(clock.instant()))>0;
            row.put("canEdit",canWrite&&!locked&&!pending&&!archiving);row.put("locked",locked);row.put("pendingReview",pending);row.put("awaitingStageArchive",archiving);
            List<Map<String,Object>> files=new ArrayList<>();
            for(var a:attachments.selectAttachmentsByBiz("submission",((Number)row.get("subId")).longValue())) {
                Map<String,Object> file=new HashMap<>();file.put("attId",a.getAttId());file.put("fieldKey",a.getFieldKey());file.put("fileName",a.getFileName());
                file.put("url","/qc/task/att/"+a.getAttId());files.add(file);
            }
            row.put("attachments",files);
        }
        Map<String,Object> data=new HashMap<>();data.put("collection",collection);data.put("task",task);data.put("workflow",workflow);data.put("records",rows);
        data.put("canWrite",canWrite);data.put("writeUnavailableReason",reason);data.put("requestKey",UUID.randomUUID().toString());
        data.put("assessmentCoverageStart",coverageStart(collection.getAssessmentYear()).toString());
        data.put("assessmentCoverageEnd",coverageEnd(collection.getAssessmentYear()).toString());
        data.put("businessDate",LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE)).toString());
        boolean finalVisible = window(workflow).stateAt(clock) != QcWorkflowWindow.State.NOT_OPEN;
        data.put("finalVisible",finalVisible);
        if(finalVisible && "ZHLC".equals(task.getItemCode()))data.put("declaration",declarationAt(collection,Long.MAX_VALUE));
        QcFormDef form=forms.selectFormById(task.getFormId());
        if(form==null)throw new ServiceException("年度记录表单不存在");
        data.put("formJson",QcFormUtils.filterForItem(form.getFormJson(),task.getItemNo()));
        return data;
    }

    /** Root owns year -> anchor -> stage task -> workflow locks and calls this in that transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public QcTaskFreeze freezeAnnual(QcTask task,QcWorkflowTask workflow) {
        identity(task);
        QcTaskFreeze prior=workflows.selectFreezeForUpdate(task.getTaskId());if(prior!=null)return prior;
        if(window(workflow).stateAt(clock)!=QcWorkflowWindow.State.CLOSED)throw new ServiceException("阶段或年度窗口尚未结束");
        Long anchor="FINAL".equals(workflow.getAssessmentPhase())?task.getTaskId():workflow.getCollectionTaskId();
        var collection=annual.selectCollectionForUpdate(anchor);
        if(collection==null || !collection.getOrgId().equals(task.getOrgId()) || !collection.getItemId().equals(task.getItemId())
                || !collection.getAssessmentYear().equals(workflow.getAssessmentYear()))throw new ServiceException("阶段任务与年度材料集合不匹配");
        List<Map<String,Object>> records=currentRecordsAt(anchor,workflow.getFinalEndAt());
        var snapshotRows=new ArrayList<Map<String,Object>>();JSONArray recordRefs=new JSONArray(),entries=new JSONArray();
        BigDecimal raw=BigDecimal.ZERO;
        int missing="FINAL".equals(workflow.getAssessmentPhase())?Math.max(0,collection.getRequiredCount()-records.size()):0;
        BigDecimal missingDeduct=collection.getMissingPerRecord().multiply(BigDecimal.valueOf(missing));raw=raw.add(missingDeduct);
        if(missing>0)entries.add(JSONObject.of("op","annual_missing_record","reason","年度缺少有效业务记录","missing",missing,"per",collection.getMissingPerRecord(),"points",missingDeduct));
        for(var row:records) {
            long recordId=((Number)row.get("recordId")).longValue(),subId=((Number)row.get("subId")).longValue();
            if(row.get("lockedSubId")!=null && ((Number)row.get("lockedSubId")).longValue()!=subId)
                throw new ServiceException("已定档记录版本与阶段快照不一致，请联系运维核对");
            var recordInitial=QcInitialScoring.evaluate(collection.getRecordRuleJson(),workflow.getFullScoreSnapshot(),JSON.parseObject(String.valueOf(row.get("valuesJson"))),true);
            raw=raw.add(recordInitial.deductAmount());
            Map<String,Object> snap=new HashMap<>();snap.put("recordId",recordId);snap.put("subId",subId);snap.put("initialDeduct",recordInitial.deductAmount());snapshotRows.add(snap);
            recordRefs.add(JSONArray.of(String.valueOf(recordId),String.valueOf(subId)));
            entries.add(JSONObject.of("op","annual_record","recordId",recordId,"subId",subId,"points",recordInitial.deductAmount(),"details",JSON.parseObject(recordInitial.detailJson())));
        }
        BigDecimal deduction=raw.min(workflow.getFullScoreSnapshot()).setScale(2);
        String componentDetail=null;
        if(com.ca.report.it.util.QcScoreComponents.isV3(collection.getRecordRuleJson())) {
            var contributions=new ArrayList<com.ca.report.it.util.QcScoreComponents.Contribution>();
            contributions.add(new com.ca.report.it.util.QcScoreComponents.Contribution("ANNUAL_QUANTITY",
                com.ca.report.it.util.QcComponentFacts.missingRecords(collection.getRecordRuleJson(),workflow.getFullScoreSnapshot(),missing,collection.getMissingPerRecord())));
            for(Object value:entries) {
                var entry=(JSONObject)value;if(!"annual_record".equals(entry.getString("op")))continue;
                contributions.add(new com.ca.report.it.util.QcScoreComponents.Contribution("RECORD:"+entry.getLong("recordId")+":"+entry.getLong("subId"),entry.getJSONObject("details").toJSONString()));
            }
            var calculated=com.ca.report.it.util.QcScoreComponents.aggregate(com.ca.report.it.util.QcScoreComponents.scorePolicy(collection.getRecordRuleJson(),workflow.getFullScoreSnapshot()),contributions);
            deduction=calculated.deductAmount();componentDetail=calculated.detailJson();
        }
        String values=JSONObject.of("record_count",records.size(),"records",recordRefs).toJSONString();
        String schema=JSONObject.of("fields",JSONArray.of(
                JSONObject.of("key","record_count","type","number","label","本阶段有效业务记录数"),
                JSONObject.of("key","records","type","table","label","冻结记录及材料版本","columns",JSONArray.of("记录编号","材料版本")))).toJSONString();
        QcSubmission summary=null;
        if(!records.isEmpty()) {
            var latest=submissions.selectLatestForUpdate(task.getTaskId());
            summary=new QcSubmission();summary.setTaskId(task.getTaskId());summary.setVersionNo(latest==null?1:Math.addExact(latest.getVersionNo(),1));
            summary.setRequestKey(UUID.nameUUIDFromBytes(("annual-freeze:"+task.getTaskId()).getBytes(StandardCharsets.UTF_8)).toString());
            summary.setRequestHash(hash(values));summary.setFormVersion(1);summary.setFormSnapshotJson(schema);
            summary.setRuleSnapshotJson(collection.getRecordRuleJson());summary.setValuesJson(values);summary.setStatus("已冻结");
            // Existing schema requires an actor; 0 denotes system aggregation, never a human account.
            summary.setSubmitSource("system");summary.setSubmittedBy(0L);summary.setSubmittedTime(Date.from(clock.instant()));
            if(annual.insertSystemSubmission(summary)!=1)throw new ServiceException("年度自动汇总材料保存失败");
        }
        QcTaskFreeze freeze=new QcTaskFreeze();freeze.setTaskId(task.getTaskId());freeze.setFrozenSubId(summary==null?null:summary.getSubId());
        freeze.setFrozenAt(Date.from(clock.instant()));freeze.setFreezeReason(summary==null?"MISSING":"SUBMITTED");
        freeze.setFormSnapshotJson(summary==null?null:schema);freeze.setValuesSnapshotJson(summary==null?null:values);
        freeze.setRuleSnapshotJson(JSONObject.of("scoringMode","ANNUAL_COUNT","phase",workflow.getAssessmentPhase(),"fullScore",workflow.getFullScoreSnapshot(),"requiredCount",collection.getRequiredCount(),"missingPerRecord",collection.getMissingPerRecord(),"recordRule",JSON.parseObject(collection.getRecordRuleJson())).toJSONString());
        if("ZHLC".equals(task.getItemCode())) {
            var frozenPolicy=JSON.parseObject(freeze.getRuleSnapshotJson());frozenPolicy.put("declarationSnapshot",declarationAt(collection,workflow.getFinalEndAt().getTime()));freeze.setRuleSnapshotJson(frozenPolicy.toJSONString());
        }
        freeze.setInitialDeduct(deduction);freeze.setInitialDetailJson(JSONObject.of("version",2,"basis","annual_records","phase",workflow.getAssessmentPhase(),"recordCount",records.size(),"requiredCount",collection.getRequiredCount(),"rawDeduct",raw,"deductAmount",deduction,"entries",entries,"materialContentReviewed",false).toJSONString());freeze.setProcessedAt(Date.from(clock.instant()));
        if(componentDetail!=null)freeze.setInitialDetailJson(componentDetail);
        if(workflows.insertFreeze(freeze)!=1)throw new ServiceException("年度材料快照保存失败");
        for(var row:snapshotRows){row.put("freezeId",freeze.getFreezeId());if(annual.insertSnapshotRecord(row)!=1)throw new ServiceException("年度材料引用保存失败");}
        task.setStatus(summary==null?"已冻结缺报":"已冻结");tasks.updateTaskStatus(task);
        return freeze;
    }
    /** Locking reads avoid an old RR view after waiting for another writer to release the anchor. */
    private List<Map<String,Object>> currentRecordsAt(Long anchor,Date endAt) {
        List<Map<String,Object>> rows=new ArrayList<>();
        for(Long id:annual.selectRecordIdsForUpdate(anchor)) {
            var event=annual.selectLatestEventBeforeForUpdate(id,endAt);
            if(event==null || !"SUBMIT".equals(event.get("action")))continue;
            var record=annual.selectRecordForUpdate(id);
            Long subId=((Number)event.get("subId")).longValue();
            var sub=submissions.selectSubmissionForUpdate(subId);
            if(sub==null || !anchor.equals(sub.getTaskId()))throw new ServiceException("年度材料版本归属不一致");
            Map<String,Object> row=new HashMap<>();row.put("recordId",id);row.put("collectionTaskId",anchor);
            row.put("subId",subId);row.put("latestSubId",record.getLatestSubId());row.put("lockedSubId",record.getLockedSubId());
            row.put("lockedReviewTaskId",record.getLockedReviewTaskId());row.put("formSnapshotJson",sub.getFormSnapshotJson());row.put("valuesJson",sub.getValuesJson());
            rows.add(row);
        }
        return rows;
    }
    private static String hash(String value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static LocalDate coverageStart(int assessmentYear){return LocalDate.of(assessmentYear-1,11,5);}
    private static LocalDate coverageEnd(int assessmentYear){return LocalDate.of(assessmentYear,11,4);}
}
