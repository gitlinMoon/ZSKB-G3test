package com.ca.report.it.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.*;

/** Each successful request inserts an immutable material version. */
@Service
public class QcSubmissionServiceImpl implements IQcSubmissionService
{
    @Autowired private QcTaskMapper taskMapper;
    @Autowired private QcFormDefMapper formMapper;
    @Autowired @org.springframework.context.annotation.Lazy private QcRbService rb;
    @Autowired private QcItemMapper itemMapper;
    @Autowired private QcSubmissionMapper submissionMapper;
    @Autowired private QcAttachmentMapper attachmentMapper;
    @Autowired private QcAttachmentService attachmentService;
    @Autowired private QcScopeService scopeService;
    @Autowired private QcSubmissionPolicy policy;
    @Autowired private QcWorkflowService workflowService;
    @Autowired @org.springframework.context.annotation.Lazy private QcCorrectiveService corrective;
    @Autowired @org.springframework.context.annotation.Lazy private QcScheduleService schedules;
    @org.springframework.beans.factory.annotation.Value("${spring.servlet.multipart.max-file-size:10MB}")
    private String uploadMaxSize;

    @Override
    public Map<String, Object> getFillData(Long taskId) { return getFillData(taskId, null, true); }

    @Override
    public Map<String, Object> getFillData(Long taskId, Long subId, boolean editing)
    {
        QcTask task = checkReadable(taskId);
        QcFormDef form = formMapper.selectFormById(task.getFormId());
        var workflow = workflowService.window(taskId);
        var frozen = workflow == null ? null : workflowService.frozen(taskId);
        // Any entry point must display the frozen version, even an old edit tab.
        boolean currentFreezeView = frozen != null && subId == null;
        if (frozen != null || scopeService.isSystemAdmin()) { editing = false; }
        QcSubmission latest = submissionMapper.selectSubmissionByTaskId(taskId);
        QcSubmission sub = currentFreezeView ? (frozen.getFrozenSubId() == null ? null
                : submissionMapper.selectSubmissionById(frozen.getFrozenSubId()))
                : subId == null ? latest : submissionMapper.selectSubmissionById(subId);
        if (subId != null && (sub == null || !taskId.equals(sub.getTaskId())))
        { throw new ServiceException("提交版本不存在或不属于该任务"); }
        boolean showFrozenMaterial = frozen != null && (currentFreezeView || Objects.equals(subId, frozen.getFrozenSubId()));
        String schema;
        if (showFrozenMaterial && frozen.getFormSnapshotJson() != null)
        { schema = frozen.getFormSnapshotJson(); }
        else if (!editing && sub != null && sub.getFormSnapshotJson() != null)
        { schema = sub.getFormSnapshotJson(); }
        else
        {
            if (form == null) { throw new ServiceException("当前表单不存在，请联系管理员"); }
            schema = activeSchema(form, task, workflow);
        }
        Map<String, Object> data = new HashMap<>();
        Map<String, Object> info = new HashMap<>();
        info.put("orgCode",task.getOrgCode()); info.put("orgName",task.getOrgName()); info.put("itemCode",task.getItemCode());
        var schedule = schedules.taskMetadata(List.of(taskId)).getOrDefault(taskId, Map.of());
        info.put("packageName", schedule.getOrDefault("packageName", ""));
        info.put("itemName",task.getItemName()); info.put("periodKey",task.getPeriodLabel());
        info.put("dueDate",task.getDueDate()==null?"":com.ruoyi.common.utils.DateUtils.parseDateToStr("yyyy-MM-dd",task.getDueDate()));
        info.put("status",task.getStatus());
        if (workflow != null)
        {
            info.put("dueDate", com.ruoyi.common.utils.DateUtils.parseDateToStr("yyyy-MM-dd", workflow.getNormalDueDate()));
            info.put("finalDeadline", workflowService.timeWindow(workflow).getFinalDeadlineDate().toString());
            info.put("workflowVersion", 2);
        }
        data.put("taskInfo",info); data.put("task",task);
        if (workflow != null) data.put("businessDate", workflowService.today().toString());
        if (workflow != null && "HFTL".equals(task.getItemCode())) {
            Long priorId = workflowService.previousFrozenTaskForInterval(taskId);
            if (priorId != null) {
                try {
                    scopeService.checkTaskAccess(taskMapper.selectTaskById(priorId));
                    data.put("previousTaskId", priorId);
                } catch (ServiceException denied) {
                    data.put("previousTaskUnavailable", true);
                }
            }
        }
        data.put("workflowVersion", workflow == null ? 1 : 2);
        data.put("freeze", showFrozenMaterial ? frozen : null);
        data.put("formId",task.getFormId()); data.put("formName",form==null?task.getItemName():form.getName());
        String valuesJson = sub == null ? "{}" : sub.getValuesJson();
        if (showFrozenMaterial) { valuesJson = frozen.getValuesSnapshotJson() == null ? "{}" : frozen.getValuesSnapshotJson(); }
        if (editing && "MM".equals(task.getItemCode()) && sub != null)
        {
            JSONObject values = JSON.parseObject(valuesJson);
            if (QcMmFormSupport.prepareLegacyRowsForEditing(JSON.parseObject(schema), values))
            {
                // 只改变本次编辑回显，不更新旧材料、表单快照或有效分。
                valuesJson = values.toJSONString();
                data.put("mmLegacyRows", true);
            }
        }
        data.put("formJson",schema); data.put("valuesJson",valuesJson);
        if(workflow!=null && "ZGZL".equals(workflow.getSourceKind()))
        {
            Map<String, Object> ctx = corrective.taskContext(taskId);
            data.put("correctiveContext", ctx);
            if ("CANCELLED".equals(ctx.get("status"))) info.put("status", "已撤销");
            Map<String, Object> formCtx = new LinkedHashMap<>();
            formCtx.put("source", ctx.get("source"));
            formCtx.put("problem", ctx.get("problem"));
            String ownerName = task.getAssigneeName();
            if (ownerName == null || ownerName.isBlank())
            {
                ownerName = task.getOrgName() != null ? task.getOrgName() + "（本机构负责人）" : "本机构负责人";
            }
            formCtx.put("owner", ownerName);
            formCtx.put("issuedOn", ctx.get("issuedOn"));
            formCtx.put("due", ctx.get("due"));
            data.put("formContext", formCtx);
        }
        data.put("uploadMaxSize",uploadMaxSize);
        data.put("submission",sub); data.put("forceReadOnly",!editing);
        data.put("earliestSubmissionTime",submissionMapper.selectSubmissionHistory(taskId).stream()
                .map(QcSubmission::getSubmittedTime).filter(Objects::nonNull).min(Date::compareTo).orElse(null));
        data.put("legacySnapshot",!editing && sub!=null && sub.getFormSnapshotJson()==null);
        data.put("requestKey",UUID.randomUUID().toString());
        boolean canSubmit=true,canWithdraw=true;
        String unavailable="";
        try { scopeService.checkTaskWriteAccess(task); policy.checkSubmit(task,latest); } catch(ServiceException e) { canSubmit=false; unavailable=e.getMessage(); }
        try { scopeService.checkTaskWriteAccess(task); policy.checkWithdraw(task,latest); } catch(ServiceException e) { canWithdraw=false; }
        data.put("canSubmit",editing && canSubmit); data.put("canWithdraw",canWithdraw);
        data.put("submitUnavailableReason",unavailable);
        List<Map<String,Object>> atts=new ArrayList<>();
        if(sub!=null) for(QcAttachment a:attachmentMapper.selectAttachmentsByBiz("submission",sub.getSubId()))
        {
            Map<String,Object> m=new HashMap<>();
            m.put("attId",a.getAttId());m.put("fieldKey",a.getFieldKey());m.put("fileName",a.getFileName());
            m.put("url","/qc/task/att/"+a.getAttId());atts.add(m);
        }
        data.put("attachments",atts);
        return data;
    }

    @Override
    public List<QcSubmission> history(Long taskId)
    {
        checkReadable(taskId);
        return submissionMapper.selectSubmissionHistory(taskId);
    }

    @Override
    @Transactional
    public Map<String,Object> submit(Long taskId,String valuesJson)
    { return submit(taskId,valuesJson,UUID.randomUUID().toString(),null); }

    @Override
    @Transactional
    public Map<String,Object> submit(Long taskId,String valuesJson,String requestKey,Long expectedRevision)
    {
        if(requestKey==null || !requestKey.matches("[A-Za-z0-9_-]{16,64}"))
        { throw new ServiceException("提交标识无效，请刷新页面后重试"); }
        QcTask task=taskMapper.selectTaskForUpdate(taskId);
        scopeService.checkTaskWriteAccess(task);
        String hash=hash(valuesJson);
        QcSubmission prior=submissionMapper.selectByRequest(taskId,requestKey);
        if(prior!=null)
        {
            if(!ShiroUtils.getUserId().equals(prior.getSubmittedBy()) || !hash.equals(prior.getRequestHash()))
            { throw new ServiceException("提交标识已用于其他材料，请刷新后重试"); }
            return result(prior,task.getStatus(),true);
        }
        checkRevision(task,expectedRevision);
        QcSubmission latest=submissionMapper.selectLatestForUpdate(taskId);
        policy.checkSubmit(task,latest);
        QcItem item=itemMapper.selectItemById(task.getItemId());
        if(item==null || !"0".equals(item.getStatus())) { throw new ServiceException("事项已停用或不存在"); }
        task.setItemNo(item.getNo());task.setItemCode(item.getCode());task.setAutoLevel(item.getAutoLevel());
        QcFormDef form=formMapper.selectFormById(task.getFormId());
        if(form==null) { throw new ServiceException("表单不存在，请刷新后重试"); }
        JSONObject values;
        try { values=JSON.parseObject(valuesJson); }
        catch(RuntimeException e) { throw new ServiceException("填报数据格式错误"); }
        var newConfig = workflowService.lockedWindow(taskId);
        if (newConfig == null) throw new ServiceException("找不到正式填报任务");
        String schema=activeSchema(form, task, newConfig);
        JSONObject fj=JSON.parseObject(schema);
        if("F_V3_2026_RB2".equals(task.getFormId()))values=rb.normalize(taskId,values);
        var schedule = schedules.taskMetadata(List.of(taskId)).getOrDefault(taskId, Map.of());
        java.time.LocalDate businessDate = QcWorkflowService.businessDate(workflowService.acceptedMaterialTime(task));
        QcFormValidator.validate(fj, values, task, businessDate,
                scheduleDate(schedule, "materialPeriodStart"), scheduleDate(schedule, "reportThrough"));
        if("ZGZL".equals(newConfig.getSourceKind()))
        {
            if(values.getJSONArray("rec")==null || values.getJSONArray("rec").isEmpty())throw new ServiceException("请上传整改证明材料");
            if(Boolean.TRUE.equals(values.getBoolean("completed")))
            {
                java.time.LocalDate completed;
                try{completed=java.time.LocalDate.parse(values.getString("closed_at"));}catch(RuntimeException e){throw new ServiceException("已完成整改须填写有效的实际完成日期");}
                var accepted=workflowService.acceptedMaterialTime(task).toInstant().atZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();
                if(completed.isAfter(accepted) || completed.isAfter(QcWorkflowService.businessDate(newConfig.getNormalDueDate())))
                    throw new ServiceException("整改完成日期不能晚于当前日期或整改期限");
            }
        }
        // Validate the declared values without saving any verdict before freeze.
        QcInitialScoring.evaluate(newConfig.getInitialRuleJson(), newConfig.getFullScoreSnapshot(), values, true);
        SortedMap<Long,String> attachments=new TreeMap<>();
        for(Object raw:fj.getJSONArray("fields"))
        {
            JSONObject field=(JSONObject)raw;
            if(!Set.of("file","photo").contains(field.getString("type"))) continue;
            JSONArray ids=values.getJSONArray(field.getString("key"));
            if(ids!=null) for(Object id:ids)
            {
                Long attId=((Number)id).longValue();
                if(attachments.put(attId,field.getString("key"))!=null)
                { throw new ServiceException("同一附件不能重复用于不同字段"); }
            }
        }
        for(var att:attachments.entrySet())
        { attachmentService.validateForSubmission(att.getKey(),task,null,att.getValue()); }
        policy.checkSubmit(task,latest);
        QcSubmission sub=new QcSubmission();
        sub.setTaskId(taskId);sub.setVersionNo(latest==null?1:latest.getVersionNo()+1);
        sub.setRequestKey(requestKey);sub.setRequestHash(hash);sub.setFormVersion(form.getVersion());
        sub.setFormSnapshotJson(schema);
        sub.setRuleSnapshotJson(JSONObject.of("workflowVersion", 2, "policyVersion", newConfig.getPolicyVersion(),
                "fullScore", newConfig.getFullScoreSnapshot(), "initialRule", JSON.parseObject(newConfig.getInitialRuleJson())).toJSONString());
        sub.setValuesJson(values.toJSONString());
        sub.setStatus("已提交");
        sub.setSubmitSource("pc");
        sub.setSubmittedBy(ShiroUtils.getUserId());
        sub.setSubmittedTime(workflowService.acceptedMaterialTime(task));
        if(submissionMapper.insertSubmission(sub)!=1) { throw new ServiceException("提交保存失败"); }
        for(var att:attachments.entrySet())
        { attachmentMapper.referenceAttachment(sub.getSubId(),att.getKey(),att.getValue()); }
        if(!attachments.isEmpty())
        { attachmentMapper.linkAttachments("submission",sub.getSubId(),new ArrayList<>(attachments.keySet())); }
        task.setStatus("已提交");
        taskMapper.updateTaskStatus(task);
        return result(sub,task.getStatus(),false);
    }

    @Override
    @Transactional
    public void withdraw(Long taskId,Long subId,Long expectedRevision)
    {
        QcTask task=taskMapper.selectTaskForUpdate(taskId);
        scopeService.checkTaskWriteAccess(task);checkRevision(task,expectedRevision);
        QcSubmission latest=submissionMapper.selectLatestForUpdate(taskId);
        if(latest==null || !latest.getSubId().equals(subId)) { throw new ServiceException("提交版本已变更，请刷新"); }
        policy.checkWithdraw(task,latest);
        int changed = submissionMapper.withdrawSubmissionAt(subId,ShiroUtils.getUserId(),workflowService.acceptedMaterialTime(task));
        if(changed!=1)
        { throw new ServiceException("材料已被处理，不能撤回"); }
        task.setStatus("待填报");taskMapper.updateTaskStatus(task);
    }

    public static void checkRevision(QcTask task,Long expected)
    {
        if(expected!=null && !expected.equals(task.getRowRevision()))
        { throw new ServiceException("任务已被更新，请刷新页面后重试"); }
    }

    private static java.time.LocalDate scheduleDate(Map<String, Object> schedule, String key)
    {
        return schedule.get(key) instanceof String date ? java.time.LocalDate.parse(date) : null;
    }

    private static String activeSchema(QcFormDef form, QcTask task, QcWorkflowTask workflow)
    {
        String schema = QcFormUtils.filterForItem(form.getFormJson(), task.getItemNo());
        if (workflow == null) return schema;
        String annualField = switch (task.getFormId()) {
            case "F_V3_2026_SJXG2" -> "samples";
            case "F_V3_2026_DWTG2" -> "dwtg_audit";
            case "F_V3_2026_QXQD2" -> "qxqd_pub";
            default -> null;
        };
        if (annualField == null) return schema;
        var checks = JSON.parseObject(workflow.getInitialRuleJson()).getJSONArray("checks");
        if (checks.stream().map(JSONObject.class::cast).anyMatch(rule -> annualField.equals(rule.getString("field"))))
            return schema;
        var filtered = JSON.parseObject(schema);
        filtered.getJSONArray("fields").removeIf(field -> annualField.equals(((JSONObject)field).getString("key")));
        return filtered.toJSONString();
    }

    private QcTask checkReadable(Long taskId)
    {
        QcTask task = taskMapper.selectTaskById(taskId);
        scopeService.checkTaskAccess(task);
        if (workflowService.window(taskId) == null) throw new ServiceException("找不到正式填报任务");
        return task;
    }
    private Map<String,Object> result(QcSubmission sub,String status,boolean replay)
    {
        return Map.of("subId",sub.getSubId(),"versionNo",sub.getVersionNo(),"taskStatus",status,"replayed",replay);
    }
    private String hash(String json)
    {
        if(json==null || json.isBlank()) { throw new ServiceException("请填写有效的表单数据"); }
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
