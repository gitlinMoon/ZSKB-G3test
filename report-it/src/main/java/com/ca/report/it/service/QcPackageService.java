package com.ca.report.it.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcPeriodLabels;
import com.ca.report.it.util.QcScoreComponents;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;

/** Ordinary package writes remain independent child submissions inside one all-or-nothing transaction. */
@Service
public class QcPackageService {
    @Autowired private QcPackageMapper packages;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcItemMapper items;
    @Autowired private QcWorkflowService workflows;
    @Autowired private QcYearService years;
    @Autowired private QcRuleCatalogService catalog;
    @Autowired private IQcSubmissionService submissions;
    @Autowired private QcScopeService scope;
    @Autowired @org.springframework.context.annotation.Lazy private QcChannelPlanService channels;
    @Autowired(required=false) private Clock clock=Clock.systemUTC();

    /** Trusted scheduling API only. No controller exposes membership registration. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Long registerBatch(String code,String name,Long orgId,Integer year,String periodKey,List<Long> taskIds) {
        if(!Set.of("P1","P3","P4","P5").contains(Objects.toString(code,"")))throw invalid("该包不能使用普通批次合并入口");
        if(name==null || name.isBlank() || name.length()>100 || orgId==null || orgId<=0 || year==null || year<2000 || year>9999
            || periodKey==null || periodKey.length()>64 || !periodKey.startsWith(year+"-"))throw invalid("包机构、年度、期间或名称无效");
        List<Long> ids=validIds(taskIds);years.lockForRegistration(year);
        QcWorkflowTask first=null;Set<String> actualCodes=new HashSet<>();JSONArray identity=new JSONArray();
        for(Long id:ids) {
            var task=tasks.selectTaskForUpdate(id);var window=workflows.lockedWindow(id);
            if(task==null || window==null || !orgId.equals(task.getOrgId()) || !year.equals(window.getAssessmentYear())
                || !"FORM".equals(window.getSourceKind()) || !"BATCH".equals(window.getScoringMode()) || !"BATCH".equals(window.getAssessmentPhase())
                || !QcScoreComponents.isV3(window.getInitialRuleJson()))throw invalid("包成员必须是同机构同年度的正式普通批次任务");
            var item=items.selectItemById(task.getItemId());if(item==null)throw invalid("包成员事项不存在");
            var definition=catalog.item(item.getCode());
            if(!code.equals(definition.getJSONObject("schedule").getString("packageCode"))
                || !task.getFormId().equals(definition.getString("formId")) || !"FORM".equals(definition.getString("channel"))
                || "PAUSED".equals(definition.getString("scoringStatus")) || !formalRule(definition,window.getInitialRuleJson()))
                throw invalid("包成员不属于该包的有效正式规则和表单");
            if(first!=null && (!Objects.equals(first.getOpeningDate(),window.getOpeningDate())
                || !Objects.equals(first.getNormalDueDate(),window.getNormalDueDate()) || !Objects.equals(first.getFinalEndAt(),window.getFinalEndAt())))
                throw invalid("同包检查批次必须有相同开放、正常截止及最终截止");
            if(first==null)first=window;actualCodes.add(item.getCode());
            identity.add(JSONArray.of(id,task.getItemId(),task.getPeriodKey(),JSON.parseObject(window.getInitialRuleJson())));
        }
        Set<String> requiredCodes=new HashSet<>();
        for(var item:catalog.items())if("FORM".equals(item.getString("channel")) && "BATCH".equals(item.getString("mode"))
            && !"PAUSED".equals(item.getString("scoringStatus")) && code.equals(item.getJSONObject("schedule").getString("packageCode")))requiredCodes.add(item.getString("code"));
        if(!actualCodes.equals(requiredCodes))throw invalid("包批次必须覆盖该包全部普通事项；同事项独立审计子批次可以另列，不能漏项");
        String configHash=hash(JSONArray.of(code,name.trim(),orgId,year,periodKey,first.getOpeningDate().getTime(),
            first.getNormalDueDate().getTime(),first.getFinalEndAt().getTime(),identity).toJSONString());
        var existing=packages.selectBatchByKey(orgId,year,code,periodKey);
        if(existing!=null) {
            if(!configHash.equals(existing.get("configHash")) || !ids.equals(packages.selectMemberTaskIds(number(existing.get("batchId"),false))))
                throw invalid("包检查批次已存在不同成员或窗口，不能静默覆盖");
            return number(existing.get("batchId"),false);
        }
        for(Long id:ids)if(packages.selectBatchByTask(id)!=null)throw invalid("任务已属于另一包检查批次");
        var row=new HashMap<String,Object>();row.put("packageCode",code);row.put("packageName",name.trim());row.put("orgId",orgId);
        row.put("assessmentYear",year);row.put("periodKey",periodKey);row.put("openingDate",first.getOpeningDate());row.put("normalDueDate",first.getNormalDueDate());
        row.put("finalEndAt",first.getFinalEndAt());row.put("configHash",configHash);row.put("createdAt",Date.from(clock.instant()));
        if(packages.insertBatch(row)!=1)throw invalid("包检查批次保存失败");Long batchId=number(row.get("batchId"),false);
        for(Long id:ids)if(packages.insertMember(batchId,id)!=1)throw invalid("包成员保存失败");return batchId;
    }

    public Long findBatchId(Long taskId) {
        var batch=taskId==null?null:packages.selectBatchByTask(taskId);return batch==null?null:number(batch.get("batchId"),false);
    }

    /** The anchor's CURRENT assignee determines the group; the client cannot select a partial roster. */
    // Existing getFillData derives capabilities through the policy's current locking reads.
    // This is a non-mutating endpoint, but MySQL must permit those SELECT ... FOR UPDATE calls.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> open(Long anchorTaskId) {
        Group group=readGroup(anchorTaskId,false);var views=new ArrayList<Map<String,Object>>();boolean canSubmit=group.assigneeId()!=null,canWithdraw=canSubmit;
        String reason=canSubmit?"":"请先由机构负责人分配填写人，再合并填报";
        for(var task:group.members()) {
            var data=submissions.getFillData(task.getTaskId());views.add(data);
            if(!Boolean.TRUE.equals(data.get("canSubmit"))) {canSubmit=false;if(reason.isBlank())reason=Objects.toString(data.get("submitUnavailableReason"),"当前组有任务不能提交");}
            if(!Boolean.TRUE.equals(data.get("canWithdraw")))canWithdraw=false;
        }
        var batch=new HashMap<>(group.batch());batch.put("periodLabel",QcPeriodLabels.label(String.valueOf(batch.get("periodKey"))));
        var result=new HashMap<String,Object>();result.put("batch",batch);result.put("anchorTaskId",anchorTaskId);result.put("assigneeId",group.assigneeId());
        result.put("assigneeName",Objects.toString(group.members().get(0).getAssigneeName(),"暂未指定"));result.put("requestKey",UUID.randomUUID().toString());
        result.put("members",views);result.put("canSubmit",canSubmit);result.put("canWithdraw",canWithdraw);result.put("submitUnavailableReason",reason);
        result.put("history",history(group));
        if("P4".equals(group.batch().get("packageCode")))result.put("linkedSjxhTaskId",channels.linkedSjxh(number(group.batch().get("orgId"),false),String.valueOf(group.batch().get("periodKey"))));
        return viewDates(result);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> submit(Long anchorTaskId,String requestKey,List<Map<String,Object>> members) {
        return mutate(anchorTaskId,requestKey,members,"SUBMIT");
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> withdraw(Long anchorTaskId,String requestKey,List<Map<String,Object>> members) {
        return mutate(anchorTaskId,requestKey,members,"WITHDRAW");
    }

    private Map<String,Object> mutate(Long anchorTaskId,String requestKey,List<Map<String,Object>> raw,String action) {
        if(requestKey==null || !requestKey.matches("[A-Za-z0-9_-]{16,64}"))throw invalid("提交标识无效，请刷新页面");
        var body=normalize(raw,action);String requestHash=hash(JSONArray.of(action,body.values()).toJSONString());
        // An exact acknowledged retry remains readable after annual sealing; it never writes again.
        Group initial=readGroup(anchorTaskId,true);checkExactGroup(initial,body.keySet());
        Long actor=ShiroUtils.getUserId(),batchId=number(initial.batch().get("batchId"),false);
        var prior=packages.selectRequest(batchId,actor,requestKey);
        if(prior!=null)return replay(prior,initial,requestHash,action);
        years.lockForMaterialWrite(number(initial.batch().get("assessmentYear"),false).intValue());
        var batch=packages.selectBatchForUpdate(batchId);if(batch==null)throw invalid("包检查批次不存在");
        var all=new ArrayList<QcTask>();
        for(Long id:packages.selectMemberTaskIds(batchId)) {
            var task=tasks.selectTaskForUpdate(id);if(task==null)throw invalid("包成员不存在");all.add(task);
        }
        Group group=group(batch,all,anchorTaskId,true);checkExactGroup(group,body.keySet());
        prior=packages.selectRequestForUpdate(batchId,actor,requestKey);
        if(prior!=null)return replay(prior,group,requestHash,action);
        var results=new ArrayList<Map<String,Object>>();
        for(var task:group.members()) {
            var payload=body.get(task.getTaskId());
            if("SUBMIT".equals(action)) {
                String childRequest=UUID.nameUUIDFromBytes(("package:"+batchId+":"+actor+":"+requestKey+":"+task.getTaskId()).getBytes(StandardCharsets.UTF_8)).toString();
                var result=new HashMap<>(submissions.submit(task.getTaskId(),String.valueOf(payload.get("valuesJson")),childRequest,number(payload.get("rowRevision"),true)));
                result.put("taskId",task.getTaskId());results.add(result);
            } else {
                Long subId=number(payload.get("subId"),false);
                submissions.withdraw(task.getTaskId(),subId,number(payload.get("rowRevision"),true));
                results.add(Map.of("taskId",task.getTaskId(),"subId",subId,"taskStatus","待填报"));
            }
        }
        var result=new HashMap<String,Object>();result.put("action",action);result.put("anchorTaskId",anchorTaskId);result.put("replayed",false);result.put("results",results);
        var receipt=new HashMap<String,Object>();receipt.put("batchId",batchId);receipt.put("actorId",actor);receipt.put("requestKey",requestKey);receipt.put("action",action);
        receipt.put("requestHash",requestHash);receipt.put("groupHash",groupHash(group));receipt.put("resultJson",JSON.toJSONString(result));receipt.put("createdAt",Date.from(clock.instant()));
        if(packages.insertRequest(receipt)!=1)throw invalid("包提交凭据保存失败");result.put("requestId",receipt.get("requestId"));return result;
    }

    private Group readGroup(Long anchorTaskId,boolean write) {
        if(anchorTaskId==null || anchorTaskId<=0)throw invalid("请选择包内有效任务");
        var batch=packages.selectBatchByTask(anchorTaskId);if(batch==null)throw invalid("该任务尚未加入正式合并包");
        var all=new ArrayList<QcTask>();for(Long id:packages.selectMemberTaskIds(number(batch.get("batchId"),false))) {
            var task=tasks.selectTaskById(id);if(task==null)throw invalid("包成员不存在");all.add(task);
        }
        return group(batch,all,anchorTaskId,write);
    }
    private Group group(Map<String,Object> batch,List<QcTask> all,Long anchorTaskId,boolean write) {
        var anchor=all.stream().filter(t->anchorTaskId.equals(t.getTaskId())).findFirst().orElseThrow(()->invalid("锚定任务不属于该包"));
        if(write)scope.checkTaskWriteAccess(anchor);else scope.checkTaskAccess(anchor);
        if(write && anchor.getAssigneeId()==null)throw invalid("未指定填写人的任务不能合并提交，请先分配");
        List<QcTask> selected=all.stream().filter(t->Objects.equals(anchor.getAssigneeId(),t.getAssigneeId())).sorted(Comparator.comparing(QcTask::getTaskId)).toList();
        for(var task:selected) {if(write)scope.checkTaskWriteAccess(task);else scope.checkTaskAccess(task);}
        return new Group(batch,anchor.getAssigneeId(),selected);
    }
    private static TreeMap<Long,Map<String,Object>> normalize(List<Map<String,Object>> raw,String action) {
        if(raw==null || raw.isEmpty() || raw.size()>100)throw invalid("须提交当前填写组全部事项");
        var result=new TreeMap<Long,Map<String,Object>>();Set<String> keys="SUBMIT".equals(action)?Set.of("taskId","rowRevision","valuesJson"):Set.of("taskId","rowRevision","subId");
        for(var value:raw) {
            if(value==null || !keys.equals(value.keySet()))throw invalid("包成员提交参数不完整或包含未知字段");
            Long task=number(value.get("taskId"),false),revision=number(value.get("rowRevision"),true);var row=new LinkedHashMap<String,Object>();row.put("taskId",task);row.put("rowRevision",revision);
            if("SUBMIT".equals(action)) {
                if(!(value.get("valuesJson") instanceof String json) || json.isBlank())throw invalid("成员材料必须为有效表单JSON文本");
                row.put("valuesJson",json);
            } else row.put("subId",number(value.get("subId"),false));
            if(result.put(task,row)!=null)throw invalid("包成员任务不能重复");
        }
        return result;
    }
    private static void checkExactGroup(Group group,Set<Long> supplied) {
        Set<Long> required=new TreeSet<>();for(var task:group.members())required.add(task.getTaskId());
        if(!required.equals(supplied))throw invalid("成员或填写人分配已变化，请刷新后完整提交当前组，不能漏项或夹带其他任务");
    }
    private static String groupHash(Group group) {
        return hash(JSONArray.of(group.batch().get("batchId"),group.assigneeId(),group.members().stream().map(QcTask::getTaskId).toList()).toJSONString());
    }
    private static Map<String,Object> replay(Map<String,Object> row,Group group,String requestHash,String action) {
        if(!Objects.equals(row.get("action"),action) || !Objects.equals(row.get("requestHash"),requestHash) || !Objects.equals(row.get("groupHash"),groupHash(group)))
            throw invalid("该提交标识已用于不同内容、操作或填写组，请刷新后重试");
        var result=new HashMap<String,Object>(JSON.parseObject(String.valueOf(row.get("resultJson"))));result.put("replayed",true);result.put("requestId",row.get("requestId"));return result;
    }
    private List<Map<String,Object>> history(Group group) {
        Set<Long> visible=new HashSet<>();group.members().forEach(t->visible.add(t.getTaskId()));var result=new ArrayList<Map<String,Object>>();
        for(var receipt:packages.selectRequests(number(group.batch().get("batchId"),false))) {
            var saved=JSON.parseObject(String.valueOf(receipt.get("resultJson")));var rows=new ArrayList<Object>();
            for(Object raw:saved.getJSONArray("results"))if(visible.contains(number(((JSONObject)raw).get("taskId"),false)))rows.add(raw);
            if(!rows.isEmpty())result.add(Map.of("requestId",receipt.get("requestId"),"action",receipt.get("action"),"createdAt",receipt.get("createdAt"),"results",rows));
        }
        return result;
    }
    private static boolean formalRule(JSONObject definition,String rule) {
        var parsed=JSON.parseObject(rule);for(Object raw:definition.getJSONArray("variants"))if(sameJson(parsed,JSON.parseObject(((JSONObject)raw).getJSONObject("initialRule").toJSONString())))return true;return false;
    }
    private static boolean sameJson(Object a,Object b) {
        if(a instanceof Number x && b instanceof Number y)return new BigDecimal(x.toString()).compareTo(new BigDecimal(y.toString()))==0;
        if(a instanceof Map<?,?> x && b instanceof Map<?,?> y){if(!x.keySet().equals(y.keySet()))return false;for(var key:x.keySet())if(!sameJson(x.get(key),y.get(key)))return false;return true;}
        if(a instanceof List<?> x && b instanceof List<?> y){if(x.size()!=y.size())return false;for(int i=0;i<x.size();i++)if(!sameJson(x.get(i),y.get(i)))return false;return true;}
        return Objects.equals(a,b);
    }
    private static List<Long> validIds(List<Long> values) {
        if(values==null || values.isEmpty() || values.size()>100)throw invalid("包成员清单无效");var set=new TreeSet<Long>();
        for(Long value:values)if(value==null || value<=0 || !set.add(value))throw invalid("包成员编号无效或重复");return new ArrayList<>(set);
    }
    private static Long number(Object raw,boolean zero) {
        try {long value=new BigDecimal(String.valueOf(raw)).longValueExact();if(value<0 || (!zero && value==0))throw new NumberFormatException();return value;}
        catch(RuntimeException e){throw invalid("包任务、提交或版本编号无效，请刷新");}
    }
    private static String hash(String text) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    private static ServiceException invalid(String message){return new ServiceException("合并包："+message);}
    /** JDBC map temporal types vary by driver. Only copy presentation values: business hashes,
     * mapper caches and typed domain dates stay untouched. Javascript always receives explicit
     * +08:00 timestamps rather than LocalDateTime beans or timezone-dependent date arrays. */
    static Map<String,Object> viewDates(Map<String,Object> model) {
        @SuppressWarnings("unchecked") var copy=(Map<String,Object>)viewDateValue(model);return copy;
    }
    private static Object viewDateValue(Object value) {
        var zone=com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE;
        if(value instanceof java.sql.Date date)return date.toLocalDate().toString();
        if(value instanceof LocalDate date)return date.toString();
        if(value instanceof LocalDateTime date)return date.atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        if(value instanceof OffsetDateTime date)return date.atZoneSameInstant(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        if(value instanceof ZonedDateTime date)return date.withZoneSameInstant(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        if(value instanceof Instant instant)return instant.atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        if(value instanceof Date date)return date.toInstant().atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        if(value instanceof java.time.temporal.TemporalAccessor temporal)return temporal.toString();
        if(value instanceof Map<?,?> map){var copy=new LinkedHashMap<String,Object>();map.forEach((key,entry)->copy.put(String.valueOf(key),viewDateValue(entry)));return copy;}
        if(value instanceof Collection<?> list){var copy=new ArrayList<Object>();for(Object entry:list)copy.add(viewDateValue(entry));return copy;}
        return value;
    }
    private record Group(Map<String,Object> batch,Long assigneeId,List<QcTask> members) { }
}
