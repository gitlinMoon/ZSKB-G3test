package com.ca.report.it.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.domain.QcExpectedItemPlan;
import com.ca.report.it.mapper.*;
import com.ruoyi.common.exception.ServiceException;

/** Explicit expected schedule, live result projection and automatic completeness-based sealing. */
@Service
public class QcYearService
{
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(QcYearService.class);
    private static final BigDecimal ZERO=new BigDecimal("0.00");
    @Autowired private QcYearMapper years;
    @Autowired private QcOrgMapper orgs;
    @Autowired private QcItemMapper items;
    @Autowired private QcWorkflowMapper workflows;
    @Autowired private QcAnnualResultResolver annualResults;
    @Autowired private QcScopeService scope;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private DataSource dataSource;
    @Autowired private QcCorrectiveFactsService correctiveFacts;
    @Autowired private QcAnnualMaterialMapper annualMaterials;
    @Autowired(required=false) private Clock clock=Clock.systemUTC();

    /** Must be the first business lock, before sampling batches and material/task locks. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void lockForRegistration(Integer year)
    {
        Map<String,Object> state=lock(year);
        if(state.get("manifestSealedAt")!=null)throw new ServiceException("年度应报清单已封存，不能追加或静默改变任务");
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void lockForMaterialWrite(Integer year)
    { lock(year); }

    /** SJXH first submissions may append only their genuine active monthly check. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void lockForEventRegistration(int year)
    {
        requireCurrentReads();lock(year);
        if(clock.instant().isBefore(eventYearStart(year).toInstant()) || !clock.instant().isBefore(eventYearEnd(year).toInstant()))
            throw new ServiceException("销毁月任务只能在本考核年度的实际提交窗口内生成");
    }

    /** Called after the month registry, first event receipt and real EVENT workflow have been saved. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void appendEventTask(int year,Long taskId)
    {
        lockForEventRegistration(year);
        var row=years.selectWorkflows(year).stream().filter(t->number(t,"taskId").equals(taskId)).findFirst()
            .orElseThrow(()->new ServiceException("销毁月任务工作流尚未完整保存"));
        validateEventWorkflow(year,row);
        var control=years.selectYear(year);
        if(control.get("manifestSealedAt")==null)return;
        if(years.selectExpectedItems(year).stream().noneMatch(i->"EVENT_DYNAMIC".equals(i.get("scoringMode"))
                && Objects.equals(i.get("orgId"),row.get("orgId")) && Objects.equals(i.get("itemId"),row.get("itemId"))))
            throw new ServiceException("年度清单未明确声明该机构SJXH主动月任务，不能绕开固定计划追加");
        var itemRows=years.selectExpectedItems(year);var priorTasks=years.selectExpectedTasks(year);
        if(!sha(canonical(itemRows,priorTasks).toJSONString()).equals(control.get("manifestHash")))
            throw new ServiceException("现有年度清单校验失败，不能借月任务追加覆盖原计划");
        var existing=priorTasks.stream().filter(t->number(t,"taskId").equals(taskId)).findFirst().orElse(null);
        if(existing!=null){if(!configHash(row).equals(existing.get("configHash")))throw new ServiceException("既有月任务配置已变化");return;}
        var copy=new HashMap<>(row);copy.put("configHash",configHash(row));
        if(years.insertExpectedTask(copy)!=1)throw new ServiceException("销毁月任务年度登记失败");
        refreshDynamicManifest(year);
    }

    private Map<String,Object> lock(Integer year)
    {
        validateYear(year);years.ensureYear(year);var state=years.lockYear(year);
        if(state==null || state.get("scoreFrozenAt")!=null)throw new ServiceException("年度分数已冻结，不能修改材料或任务");
        return state;
    }

    /** An explicit DYNAMIC declaration is required; ordinary fixed-year fixtures are unchanged. */
    public boolean hasDynamicPlan(int year)
    {
        validateYear(year);var state=years.selectYear(year);
        return state!=null && Boolean.TRUE.equals(flag(state.get("dynamicSourceEnabled")))
            || years.selectExpectedItems(year).stream().anyMatch(row->"DYNAMIC".equals(row.get("scoringMode")));
    }

    /** Trusted channel activation records source processing before the full yearly inventory is sealed. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void declareDynamicSources(int year)
    {
        requireCurrentReads();lock(year);
        if(years.enableDynamicSources(year)!=1 && !hasDynamicPlan(year))throw new ServiceException("整改来源处理声明保存失败");
    }
    public boolean sourceAutomationEnabled(int year)
    { validateYear(year);var state=years.selectYear(year);return state!=null && Boolean.TRUE.equals(flag(state.get("dynamicSourceEnabled"))); }

    /** Called in the same RC transaction as an actual freeze/verdict, never in a later best-effort transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public Long beginSource(int year,Long sourceTaskId,String kind,Long versionId)
    {
        if(!hasDynamicPlan(year))return null;
        requireCurrentReads();lock(year);
        var sourceWorkflow=sourceTaskId==null?null:workflows.selectWorkflow(sourceTaskId);
        if(sourceWorkflow!=null && "ZGZL".equals(sourceWorkflow.getSourceKind()) && Objects.equals(sourceWorkflow.getAssessmentYear(),year))return null;
        if(sourceTaskId==null || versionId==null || !Set.of("FREEZE","VERDICT").contains(Objects.toString(kind,"")))
        { throw new ServiceException("整改来源必须引用真实冻结或当前有效裁定"); }
        var evidence=sourceEvidence(year,sourceTaskId,kind,versionId);
        if(evidence==null)throw new ServiceException("整改来源不属于本年机构任务的真实有效版本，或来源为ZGZL自身");
        var existing=years.selectSourceEventByVersion(kind,versionId);
        if(existing!=null)
        {
            if(!number(existing,"sourceTaskId").equals(sourceTaskId) || number(existing,"year").intValue()!=year)
            { throw new ServiceException("整改来源版本已用于其他任务"); }
            return number(existing,"eventId");
        }
        var row=new HashMap<>(evidence);row.put("now",Date.from(clock.instant()));
        if(years.insertSourceEvent(row)!=1)throw new ServiceException("整改来源待处理登记失败");
        return number(row,"eventId");
    }

    /** Read-only worklist, also finds receipts missed before the explicit manifest was prepared. */
    public List<Map<String,Object>> pendingDynamicSources(int year)
    {
        if(!hasDynamicPlan(year))return List.of();
        var events=new HashMap<String,Map<String,Object>>();
        for(var event:years.selectSourceEvents(year))events.put(sourceKey(event),event);
        var result=new ArrayList<Map<String,Object>>();
        for(var evidence:years.selectSourceEvidence(year))
        {
            var event=events.get(sourceKey(evidence));
            if(event==null || !"RESOLVED".equals(event.get("status")))
            { var row=new HashMap<>(evidence);row.put("eventId",event==null?null:event.get("eventId"));row.put("effectiveDeduct",effectiveSourceDeduct(evidence));result.add(row); }
            events.remove(sourceKey(evidence));
        }
        for(var old:events.values())if("PENDING".equals(old.get("status")))
        {var row=new HashMap<>(old);row.put("superseded",true);result.add(row);}
        return result;
    }

    /** Concrete stable issue identity is supplied by the source-specific processor, not a random task/request key. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Long recordObligation(Long eventId,String issueKey,Long targetItemId,String detailsJson)
    {
        requireCurrentReads();var source=lockedSource(eventId,true);
        if(issueKey==null || !issueKey.matches("[A-Za-z0-9_.:/-]{1,160}"))throw new ServiceException("整改问题须有稳定非空来源标识");
        var target=items.selectItemById(targetItemId);
        if(target==null || !"ZGZL".equals(target.getCode()) || !"0".equals(target.getStatus()))throw new ServiceException("整改目标须为有效ZGZL事项");
        JSONObject detail=parseDetail(detailsJson);String normalized=detail.toJSONString();
        Long org=number(source,"orgId"),sourceItem=number(source,"sourceItemId");int sourceYear=number(source,"year").intValue();
        var old=years.selectObligationByKey(org,sourceItem,issueKey);
        if(old!=null && !number(old,"sourceTaskId").equals(number(source,"sourceTaskId")))
        {throw new ServiceException("同一整改问题标识已属于另一来源任务，不能串联覆盖或撤销其他任务的事实");}
        Date now=Date.from(clock.instant());
        var priorAction=old==null?null:action(source,eventId,number(old,"obligationId"),"UPSERT");
        if(priorAction!=null)
        {
            if(!targetItemId.equals(number(old,"targetItemId")) || !Objects.equals(JSON.parseObject(String.valueOf(priorAction.get("detailsJson"))).getString("details"),normalized))
            {throw new ServiceException("同一来源问题重试内容不同，请使用新的有效裁定版本");}
            return number(old,"obligationId");
        }
        if(!"PENDING".equals(source.get("status")) || sourceEvidence(sourceYear,number(source,"sourceTaskId"),String.valueOf(source.get("sourceKind")),number(source,"versionId"))==null)
        {throw new ServiceException("来源已完成处理或已被更正，不能登记新的整改事实");}
        if(effectiveSourceDeduct(source).signum()<=0)throw new ServiceException("无有效扣分的来源不能新增整改义务");
        if(old!=null)
        {
            lockTargetAfterSource(sourceYear,number(old,"targetYear").intValue());
            if(!number(old,"targetItemId").equals(targetItemId))throw new ServiceException("同一问题不能静默更换整改事项");
            if("CANCELLED".equals(old.get("status")))throw new ServiceException("已撤销问题不能静默重新下发，须建立明确的新事实标识");
            old.put("eventId",eventId);old.put("detailsJson",normalized);old.put("now",now);
            if(years.updateObligation(old)!=1)throw new ServiceException("整改来源更正登记失败");
            audit(eventId,number(old,"obligationId"),"UPSERT",JSONObject.of("details",normalized,"previousSourceEventId",old.get("latestSourceEventId")));
            return number(old,"obligationId");
        }
        LocalDate issued=LocalDate.now(clock.withZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE));
        if(issued.getYear()!=sourceYear && !earlyMonthlyEventSource(sourceYear,source,issued))
            throw new ServiceException("来源年已过或不在真实主动月任务考核周期，不得补造下发日期");
        LocalDate due=issued.plusDays(30),cutoff=LocalDate.of(sourceYear,11,10);boolean deferred=due.isAfter(cutoff);
        int targetYear=deferred?sourceYear+1:sourceYear;validateYear(targetYear);lockTargetAfterSource(sourceYear,targetYear);
        if(deferred)due=LocalDate.of(targetYear,1,1).plusDays(30);
        var row=new HashMap<String,Object>();row.put("orgId",org);row.put("sourceItemId",sourceItem);row.put("sourceTaskId",source.get("sourceTaskId"));
        row.put("issueKey",issueKey);row.put("targetItemId",targetItemId);row.put("targetYear",targetYear);row.put("eventId",eventId);
        row.put("status",deferred?"DEFERRED":"ACTIVE");row.put("issuedAt",deferred?null:now);row.put("dueDate",java.sql.Date.valueOf(due));
        row.put("detailsJson",normalized);row.put("now",now);
        if(years.insertObligation(row)!=1)throw new ServiceException("整改义务登记失败");
        audit(eventId,number(row,"obligationId"),"UPSERT",JSONObject.of("details",normalized,"status",row.get("status"),"targetYear",targetYear,"dueDate",due.toString()));
        return number(row,"obligationId");
    }

    /** November/December SJXH submissions already belong to the next open assessment year. */
    private boolean earlyMonthlyEventSource(int sourceYear,Map<String,Object> source,LocalDate issued)
    {
        if(issued.getYear()!=sourceYear-1 || issued.isBefore(LocalDate.of(sourceYear-1,11,11)))return false;
        var row=years.selectWorkflows(sourceYear).stream().filter(w->number(w,"taskId").equals(number(source,"sourceTaskId"))).findFirst().orElse(null);
        if(row==null || !"EVENT".equals(row.get("sourceKind")))return false;
        // Uses the same real registry, first-receipt, institution, form and window checks as appending.
        validateEventWorkflow(sourceYear,row);
        var evidence=sourceEvidence(sourceYear,number(source,"sourceTaskId"),String.valueOf(source.get("sourceKind")),number(source,"versionId"));
        if(evidence==null || evidence.get("sourceAt")==null)return false;
        Date actualSourceTime=date(evidence.get("sourceAt"));
        return !actualSourceTime.before(eventYearStart(sourceYear)) && !actualSourceTime.after(Date.from(clock.instant()));
    }

    /** The processor must prove outcomes with matching issue receipts; positive deductions cannot be acknowledged as empty. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void resolveSource(Long eventId,List<Long> effectiveObligationIds,String reason)
    {
        requireCurrentReads();var source=lockedSource(eventId,true);reason=reason(reason);
        if(effectiveObligationIds==null)throw new ServiceException("须提供明确的整改义务处理结果");
        var ids=new TreeSet<Long>();for(Long id:effectiveObligationIds)if(id==null || id<=0 || !ids.add(id))throw new ServiceException("整改义务结果含无效或重复编号");
        if("RESOLVED".equals(source.get("status")))
        {
            var prior=JSON.parseObject(String.valueOf(source.get("outcomeJson")));var priorIds=new TreeSet<Long>();
            for(Object id:prior.getJSONArray("obligationIds"))priorIds.add(((Number)id).longValue());
            if(ids.equals(priorIds) && reason.equals(prior.getString("reason")) && outcomeHash(prior.toJSONString()).equals(source.get("outcomeHash")))return;
            throw new ServiceException("来源已经处理，不能用不同结果覆盖历史");
        }
        boolean current=sourceEvidence(number(source,"year").intValue(),number(source,"sourceTaskId"),String.valueOf(source.get("sourceKind")),number(source,"versionId"))!=null;
        if(current && effectiveSourceDeduct(source).signum()>0 && ids.isEmpty())throw new ServiceException("正扣分来源未登记具体整改义务，不能标记处理完成");
        if(!current && !ids.isEmpty())throw new ServiceException("已被更正替代的来源不能确认新的有效义务");
        Set<Long> actions=new HashSet<>();for(var event:years.selectObligationEvents(eventId))if(Set.of("UPSERT","INHERIT").contains(event.get("action")))actions.add(number(event,"obligationId"));
        for(Long id:ids)
        {
            var obligation=years.selectObligation(id);
            if(obligation==null || !actions.contains(id) || !number(source,"orgId").equals(number(obligation,"orgId"))
                    || !number(source,"sourceItemId").equals(number(obligation,"sourceItemId")) || "CANCELLED".equals(obligation.get("status")))
            { throw new ServiceException("整改处理结果须引用本来源实际登记的同机构同事项有效义务"); }
        }
        if(current && effectiveSourceDeduct(source).signum()==0)
        {
            for(var obligation:allSourceObligations(source))if(!"CANCELLED".equals(obligation.get("status")) && number(obligation,"sourceTaskId").equals(number(source,"sourceTaskId")))
            { throw new ServiceException("无扣分更正仍有该源任务的有效整改义务，须先撤销并留痕"); }
        }
        String outcome=JSONObject.of("outcome",current?(ids.isEmpty()?"NO_ISSUE":"OBLIGATIONS"):"SUPERSEDED","obligationIds",ids,"reason",reason).toJSONString();
        String hash=outcomeHash(outcome);
        var update=new HashMap<String,Object>();update.put("eventId",eventId);update.put("outcomeJson",outcome);update.put("outcomeHash",hash);update.put("now",Date.from(clock.instant()));
        if(years.resolveSourceEvent(update)!=1)throw new ServiceException("整改来源完成登记失败");
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void cancelObligation(Long eventId,Long obligationId,String cancellationReason)
    {
        requireCurrentReads();var source=lockedSource(eventId,false);cancellationReason=reason(cancellationReason);
        if(!"VERDICT".equals(source.get("sourceKind")) || effectiveSourceDeduct(source).signum()!=0)
        { throw new ServiceException("仅真实有效裁定更正为零后可撤销衍生整改义务"); }
        var obligation=years.selectObligation(obligationId);
        if(obligation==null || !number(obligation,"orgId").equals(number(source,"orgId")) || !number(obligation,"sourceItemId").equals(number(source,"sourceItemId"))
                || !number(obligation,"sourceTaskId").equals(number(source,"sourceTaskId")))
        { throw new ServiceException("不能撤销其他机构或其他源事项的整改义务"); }
        lockTargetAfterSource(number(source,"year").intValue(),number(obligation,"targetYear").intValue());
        if("CANCELLED".equals(obligation.get("status")))
        { if(action(source,eventId,obligationId,"CANCEL")!=null)return;throw new ServiceException("整改义务已经由其他来源撤销"); }
        obligation.put("eventId",eventId);obligation.put("status","CANCELLED");obligation.put("now",Date.from(clock.instant()));
        if(years.updateObligation(obligation)!=1)throw new ServiceException("整改义务撤销失败");
        audit(eventId,obligationId,"CANCEL",JSONObject.of("reason",cancellationReason,"preservedTaskId",obligation.get("taskId")));
    }

    /** A corrected component may disappear while other components of the same task remain deducted. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void cancelFactObligation(Long eventId,Long obligationId,String cancellationReason)
    {
        requireCurrentReads();var source=lockedSource(eventId,false);var obligation=checkedFactObligation(source,obligationId);
        if(!"VERDICT".equals(source.get("sourceKind")))throw new ServiceException("仅当前有效复核更正可撤销分项整改");
        String issue=String.valueOf(obligation.get("issueKey"));
        if(currentFacts(source).stream().anyMatch(f->issue.equals(f.getString("issueKey"))))
            throw new ServiceException("该问题仍在当前有效扣分事实中，不能撤销整改");
        lockTargetAfterSource(number(source,"year").intValue(),number(obligation,"targetYear").intValue());
        if("CANCELLED".equals(obligation.get("status"))){if(action(source,eventId,obligationId,"CANCEL")!=null)return;throw new ServiceException("整改义务已经撤销");}
        obligation.put("eventId",eventId);obligation.put("status","CANCELLED");obligation.put("now",Date.from(clock.instant()));
        if(years.updateObligation(obligation)!=1)throw new ServiceException("分项整改撤销失败");
        audit(eventId,obligationId,"CANCEL",JSONObject.of("reason",reason(cancellationReason),"preservedTaskId",obligation.get("taskId"),"issueKey",issue));
    }

    /** FINAL references a real earlier record problem; it never restarts its date or creates a second task. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void inheritSourceObligation(Long eventId,Long obligationId)
    {
        requireCurrentReads();var source=lockedSource(eventId,false);var obligation=checkedFactObligation(source,obligationId);
        if("CANCELLED".equals(obligation.get("status")))throw new ServiceException("已撤销问题不能作为有效整改继承");
        var stored=JSON.parseObject(String.valueOf(obligation.get("detailsJson")));
        var fact=currentFacts(source).stream().filter(f->Objects.equals(f.getString("issueKey"),obligation.get("issueKey"))).findFirst()
            .orElseThrow(()->new ServiceException("当前材料不存在可继承的真实问题"));
        for(String key:List.of("collectionTaskId","recordId","recordSubId","componentId"))
            if(!Objects.equals(Objects.toString(stored.get(key),null),Objects.toString(fact.get(key),null)))throw new ServiceException("继承问题的记录、版本或分项不一致");
        if(!"RECORD_COMPONENT".equals(fact.getString("identityKind")))throw new ServiceException("只有同一年度记录问题可跨检查批次继承");
        lockTargetAfterSource(number(source,"year").intValue(),number(obligation,"targetYear").intValue());
        if(action(source,eventId,obligationId,"INHERIT")==null)
            audit(eventId,obligationId,"INHERIT",JSONObject.of("issueKey",obligation.get("issueKey"),"originTaskId",obligation.get("sourceTaskId"),"recordId",fact.get("recordId")));
    }

    private List<JSONObject> currentFacts(Map<String,Object> source)
    { return correctiveFacts.facts(number(source,"sourceTaskId"),String.valueOf(source.get("sourceKind")),number(source,"versionId")); }
    private Map<String,Object> checkedFactObligation(Map<String,Object> source,Long obligationId)
    {
        var obligation=years.selectObligation(obligationId);
        if(obligation==null || !Objects.equals(source.get("orgId"),obligation.get("orgId"))
            || !Objects.equals(source.get("sourceItemId"),obligation.get("sourceItemId")))throw new ServiceException("无权关联其他机构或事项的整改义务");
        var detail=JSON.parseObject(String.valueOf(obligation.get("detailsJson")));
        if(detail==null || detail.getIntValue("processorVersion")!=1 || !Objects.equals(detail.getString("issueKey"),obligation.get("issueKey")))
            throw new ServiceException("整改义务缺少可核验的分项来源凭据");
        boolean own=Objects.equals(source.get("sourceTaskId"),obligation.get("sourceTaskId"));
        var window=workflows.selectWorkflow(number(source,"sourceTaskId"));
        if(!own && (window==null || window.getCollectionTaskId()==null
            || !Objects.equals(Objects.toString(window.getCollectionTaskId()),Objects.toString(detail.get("collectionTaskId")))))
            throw new ServiceException("整改问题不属于当前源任务或年度材料集合");
        if(!own)
        {
            var frozen=workflows.selectFreeze(number(source,"sourceTaskId"));
            if(frozen==null || annualMaterials.selectSnapshotRecords(frozen.getFreezeId()).stream().noneMatch(row->
                Objects.equals(Objects.toString(row.get("recordId"),null),Objects.toString(detail.get("recordId"),null))
                && Objects.equals(Objects.toString(row.get("subId"),null),Objects.toString(detail.get("recordSubId"),null))))
                throw new ServiceException("整改问题所引用的具体记录版本不在本次年度冻结材料中");
        }
        return new HashMap<>(obligation);
    }

    /** First lock in the specialized workflow registration path; generic registration remains closed. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void lockForDynamicRegistration(int year,Long obligationId)
    {
        requireCurrentReads();var hint=years.selectObligation(obligationId);
        if(hint==null)throw new ServiceException("整改任务缺少真实来源义务");
        var source=years.selectSourceEvent(number(hint,"latestSourceEventId"));
        if(source==null)throw new ServiceException("整改义务缺少来源处理记录");
        int sourceYear=number(source,"year").intValue();
        if(sourceYear==year)lock(year);
        else {validateYear(sourceYear);years.ensureYear(sourceYear);years.lockYear(sourceYear);lockTargetAfterSource(sourceYear,year);}
        var obligation=years.selectObligation(obligationId);
        if(number(obligation,"targetYear").intValue()!=year || !"ACTIVE".equals(obligation.get("status")) || obligation.get("issuedAt")==null)
        { throw new ServiceException("该整改义务尚未正式下发、已撤销或年度不符"); }
        var plan=dynamicPlan(year,number(obligation,"orgId"),number(obligation,"targetItemId"));
        if(plan==null)throw new ServiceException("目标年度须先明确登记DYNAMIC事项计划，不能临时绕开固定批次数");
    }

    /** January issuance is explicit and idempotent. A late worker records the actual issue date and restarts 30 days. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void activateDeferredObligation(Long obligationId)
    {
        requireCurrentReads();var hint=years.selectObligation(obligationId);
        if(hint==null)throw new ServiceException("待下发整改义务不存在");
        var source=years.selectSourceEvent(number(hint,"latestSourceEventId"));
        if(source==null || !"RESOLVED".equals(source.get("status")))throw new ServiceException("整改来源尚未完成处理");
        int sourceYear=number(source,"year").intValue(),targetYear=number(hint,"targetYear").intValue();
        years.lockYear(sourceYear);lockTargetAfterSource(sourceYear,targetYear);
        var sourceControl=years.selectYear(sourceYear);
        if(sourceControl!=null && Boolean.TRUE.equals(flag(sourceControl.get("dynamicSourceEnabled"))))years.enableDynamicSources(targetYear);
        var obligation=years.selectObligation(obligationId);
        if("ACTIVE".equals(obligation.get("status")))return;
        if(!"DEFERRED".equals(obligation.get("status")))throw new ServiceException("该义务不是待下年正式下发状态");
        LocalDate today=LocalDate.now(clock.withZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE));
        if(today.getYear()!=targetYear || today.isBefore(LocalDate.of(targetYear,1,1)))throw new ServiceException("尚未到目标年度下发时间");
        obligation.put("status","ACTIVE");obligation.put("issuedAt",Date.from(clock.instant()));obligation.put("dueDate",java.sql.Date.valueOf(today.plusDays(30)));
        obligation.put("eventId",obligation.get("latestSourceEventId"));obligation.put("now",Date.from(clock.instant()));
        if(years.updateObligation(obligation)!=1)throw new ServiceException("下年度整改正式下发失败");
        audit(number(obligation,"latestSourceEventId"),obligationId,"ISSUE",JSONObject.of("issuedOn",today.toString(),"dueDate",today.plusDays(30).toString()));
    }

    /** Call after inserting the real workflow, in the same year-locked RC transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void registerDynamicTask(int year,Long taskId,Long obligationId)
    {
        lockForDynamicRegistration(year,obligationId);var obligation=years.selectObligation(obligationId);
        var row=years.selectWorkflows(year).stream().filter(t->number(t,"taskId").equals(taskId)).findFirst()
                .orElseThrow(()->new ServiceException("动态任务工作流未完整保存"));
        validateDynamicWorkflow(year,row);
        if(!number(row,"sourceId").equals(obligationId))throw new ServiceException("整改任务来源义务不一致");
        if(obligation.get("taskId")!=null)
        { if(number(obligation,"taskId").equals(taskId))return;throw new ServiceException("整改义务已绑定其他任务"); }
        obligation.put("taskId",taskId);obligation.put("eventId",obligation.get("latestSourceEventId"));obligation.put("now",Date.from(clock.instant()));
        if(years.updateObligation(obligation)!=1)throw new ServiceException("整改任务绑定失败");
        var control=years.selectYear(year);
        if(control.get("manifestSealedAt")!=null)
        {
            if(!sha(canonical(years.selectExpectedItems(year),years.selectExpectedTasks(year)).toJSONString()).equals(control.get("manifestHash")))
            {throw new ServiceException("现有年度清单校验失败，不能借动态追加覆盖固定计划");}
            var copy=new HashMap<>(row);copy.put("configHash",configHash(row));
            if(years.insertExpectedTask(copy)!=1)throw new ServiceException("动态年度应报登记失败");
            refreshDynamicManifest(year);
        }
        audit(number(obligation,"latestSourceEventId"),obligationId,"REGISTER",JSONObject.of("taskId",taskId,"targetYear",year,"manifestHash",years.selectYear(year).get("manifestHash")));
    }

    public boolean isDynamicTaskCancelled(Long taskId)
    {
        var workflow=taskId==null?null:workflows.selectWorkflow(taskId);
        if(workflow==null || !"ZGZL".equals(workflow.getSourceKind()) || workflow.getSourceId()==null)return false;
        var obligation=years.selectObligation(workflow.getSourceId());
        return obligation!=null && "CANCELLED".equals(obligation.get("status"));
    }

    private Map<String,Object> lockedSource(Long eventId,boolean allowResolved)
    {
        var hint=eventId==null?null:years.selectSourceEvent(eventId);
        if(hint==null)throw new ServiceException("整改来源处理记录不存在");
        lock(number(hint,"year").intValue());var source=years.selectSourceEvent(eventId);
        if(!allowResolved && !"PENDING".equals(source.get("status")))throw new ServiceException("整改来源已经处理完成");
        if(!allowResolved && sourceEvidence(number(source,"year").intValue(),number(source,"sourceTaskId"),String.valueOf(source.get("sourceKind")),number(source,"versionId"))==null)
        { throw new ServiceException("整改来源已被后续有效裁定替代"); }
        return source;
    }
    private Map<String,Object> sourceEvidence(int year,Long task,String kind,Long version)
    { return years.selectSourceEvidence(year).stream().filter(r->task.equals(number(r,"sourceTaskId")) && kind.equals(r.get("sourceKind")) && version.equals(number(r,"versionId"))).findFirst().orElse(null); }
    private BigDecimal effectiveSourceDeduct(Map<String,Object> source)
    {
        // Both annual freeze and verdict headers retain their original audit totals.
        // Inherited reviewed records must use their current effective result instead.
        if("VERDICT".equals(source.get("sourceKind")) || "FREEZE".equals(source.get("sourceKind")))
        {
            Long task=number(source,"sourceTaskId");var workflow=workflows.selectWorkflow(task);
            if(workflow!=null && "ANNUAL_COUNT".equals(workflow.getScoringMode()))
            {return amount(annualResults.resolve(workflows.selectFreeze(task),workflow).get("effectiveDeduct"));}
        }
        return amount(source.get("sourceDeduct"));
    }
    private static String sourceKey(Map<String,Object> row){return row.get("sourceKind")+":"+row.get("versionId");}
    private static String outcomeHash(String json)
    { var row=JSON.parseObject(json);var ids=new TreeSet<Long>();for(Object id:row.getJSONArray("obligationIds"))ids.add(((Number)id).longValue());return sha(JSONArray.of(row.getString("outcome"),ids,row.getString("reason")).toJSONString()); }
    private void lockTargetAfterSource(int sourceYear,int targetYear)
    { if(targetYear<sourceYear || targetYear>sourceYear+1)throw new ServiceException("整改义务年度必须为来源当年或下一年度");if(targetYear!=sourceYear)lock(targetYear); }
    private Map<String,Object> dynamicPlan(int year,Long org,Long item)
    {
        var saved=years.selectExpectedItems(year).stream().filter(r->org.equals(number(r,"orgId")) && item.equals(number(r,"itemId")) && "DYNAMIC".equals(r.get("scoringMode"))).findFirst().orElse(null);
        if(saved!=null)return saved;
        var control=years.selectYear(year);var target=items.selectItemById(item);var institution=orgs.selectOrgById(org);
        if(control!=null && Boolean.TRUE.equals(flag(control.get("dynamicSourceEnabled"))) && control.get("manifestSealedAt")==null
            && target!=null && "ZGZL".equals(target.getCode()) && "0".equals(target.getStatus())
            && institution!=null && "0".equals(institution.getStatus()))
            return Map.of("year",year,"orgId",org,"itemId",item,"scoringMode","DYNAMIC","fullScore",target.getScore(),"requiredScoredTasks",0,"requiredStageTasks",0);
        return null;
    }

    /** Shared read-only arithmetic for score presentation; readiness and year sealing still use sealed inventories only. */
    public Map<String,Object> projectItem(Map<String,Object> expected,List<Map<String,Object>> states)
    {
        List<Map<String,Object>> copies=new ArrayList<>();for(var row:states)copies.add(new HashMap<>(row));
        return itemResult(new HashMap<>(expected),copies);
    }
    private List<Map<String,Object>> allSourceObligations(Map<String,Object> source)
    { var result=new ArrayList<Map<String,Object>>(years.selectObligations(number(source,"year").intValue()));result.addAll(years.selectObligations(number(source,"year").intValue()+1));return result; }
    private Map<String,Object> action(Map<String,Object> source,Long eventId,Long obligationId,String action)
    { return years.selectObligationEvents(eventId).stream().filter(r->obligationId.equals(number(r,"obligationId")) && action.equals(r.get("action"))).findFirst().orElse(null); }
    private void audit(Long sourceEvent,Long obligation,String action,JSONObject detail)
    {
        var row=new HashMap<String,Object>();row.put("eventId",sourceEvent);row.put("obligationId",obligation);row.put("action",action);
        row.put("detailsJson",detail.toJSONString());row.put("now",Date.from(clock.instant()));if(years.insertObligationEvent(row)!=1)throw new ServiceException("整改义务操作留痕失败");
    }
    private static JSONObject parseDetail(String value)
    { try{var detail=JSON.parseObject(value);if(detail==null || detail.isEmpty())throw new IllegalArgumentException();return detail;}catch(RuntimeException e){throw new ServiceException("须提供具体整改问题说明和来源事实");} }
    private static String reason(String value)
    { if(value==null || value.isBlank() || value.length()>1000)throw new ServiceException("须填写1至1000字处理说明");return value.trim(); }
    private void validateDynamicWorkflow(int year,Map<String,Object> row)
    {
        if(!"BATCH".equals(row.get("scoringMode")) || !"BATCH".equals(row.get("assessmentPhase")) || !"ZGZL".equals(row.get("sourceKind")) || row.get("sourceId")==null)
        { throw new ServiceException("动态整改须为带真实唯一来源的独立任务"); }
        var obligation=years.selectObligation(number(row,"sourceId"));
        if(obligation==null || number(obligation,"targetYear").intValue()!=year || !number(row,"orgId").equals(number(obligation,"orgId"))
                || !number(row,"itemId").equals(number(obligation,"targetItemId")) || "DEFERRED".equals(obligation.get("status")) || obligation.get("issuedAt")==null)
        { throw new ServiceException("动态任务机构、事项、年度或正式下发来源不符"); }
        var plan=dynamicPlan(year,number(row,"orgId"),number(row,"itemId"));
        if(plan!=null && amount(plan.get("fullScore")).compareTo(amount(row.get("fullScore")))!=0)
        {throw new ServiceException("动态任务满分与年度计划快照不一致");}
        LocalDate due=date(obligation.get("dueDate")).toInstant().atZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();
        LocalDate normal=date(row.get("normalDueDate")).toInstant().atZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();
        if(!due.equals(normal) || Boolean.TRUE.equals(flag(row.get("lateEnabled"))) || ((Number)row.get("graceDays")).intValue()!=0
                || !Date.from(due.plusDays(1).atStartOfDay(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toInstant()).equals(date(row.get("finalEndAt"))))
        { throw new ServiceException("整改任务必须沿用正式下发30自然日期限且无补交"); }
        if(obligation.get("taskId")!=null && !number(obligation,"taskId").equals(number(row,"taskId")))throw new ServiceException("整改来源已绑定另一任务");
    }

    private void validateEventWorkflow(int year,Map<String,Object> row)
    {
        Long id=number(row,"taskId");var registry=years.selectEventMonthRegistration(id);
        var item=items.selectItemById(number(row,"itemId"));var org=orgs.selectOrgById(number(row,"orgId"));
        if(registry==null || !"F_V3_2026_SJXH2".equals(registry.get("taskFormId")) || item==null || !"SJXH".equals(item.getCode()) || !"0".equals(item.getStatus())
            || org==null || !"0".equals(org.getStatus()) || !Objects.equals(row.get("orgId"),registry.get("orgId"))
            || number(registry,"year").intValue()!=year || number(row,"year").intValue()!=year
            || !"EVENT".equals(row.get("sourceKind")) || !id.equals(row.get("sourceId"))
            || !"BATCH".equals(row.get("scoringMode")) || !"BATCH".equals(row.get("assessmentPhase")) || row.get("collectionTaskId")!=null
            || !Objects.equals(((Number)row.get("workflowVersion")).intValue(),2)
            || amount(row.get("fullScore")).compareTo(item.getScore())!=0)
            throw new ServiceException("SJXH主动月任务必须绑定同机构真实月登记及对应事项");
        java.time.YearMonth month;
        try{month=java.time.YearMonth.parse(String.valueOf(registry.get("submissionMonth")));}
        catch(RuntimeException e){throw new ServiceException("销毁月任务月份无效");}
        LocalDate start=month.atDay(1),due=month.atEndOfMonth();
        LocalDate first=LocalDate.of(year-1,11,11),last=LocalDate.of(year,11,10);
        if(start.isBefore(first))start=first;if(due.isAfter(last))due=last;
        if(start.isAfter(due) || !java.time.YearMonth.from(start).equals(month) || !java.time.YearMonth.from(due).equals(month)
            || !date(registry.get("openingDate")).equals(businessDay(start)) || !date(registry.get("normalDueDate")).equals(businessDay(due))
            || !date(registry.get("finalEndAt")).equals(businessDay(due.plusDays(1)))
            || !date(row.get("openingDate")).equals(businessDay(start)) || !date(row.get("normalDueDate")).equals(businessDay(due))
            || !date(row.get("finalEndAt")).equals(businessDay(due.plusDays(1)))
            || !Boolean.FALSE.equals(flag(row.get("lateEnabled"))) || ((Number)row.get("graceDays")).intValue()!=0)
            throw new ServiceException("销毁月任务必须按首次提交月月底截止，末批11/10结束且无补交");
        if(number(registry,"evidenceCount")<1)throw new ServiceException("销毁月任务没有本月真实首次提交凭据，不能预造缺报任务");
    }

    private Set<Long> eventInventoryBlockers(int year,List<Map<String,Object>> expectedItems,List<Map<String,Object>> registered,List<String> blockers)
    {
        var eventItems=expectedItems.stream().filter(i->"EVENT_DYNAMIC".equals(i.get("scoringMode"))).toList();
        Set<Long> blocked=new HashSet<>();if(eventItems.isEmpty())return blocked;
        Map<Long,Map<String,Object>> live=new HashMap<>(),monthly=new HashMap<>();
        for(var row:registered)live.put(number(row,"taskId"),row);
        for(var row:years.selectEventMonthRegistrations(year))
        {
            Long id=number(row,"taskId"),org=number(row,"orgId");monthly.put(id,row);var workflow=live.get(id);
            try{
                if(workflow==null || eventItems.stream().noneMatch(i->Objects.equals(i.get("orgId"),row.get("orgId")) && Objects.equals(i.get("itemId"),workflow.get("itemId"))))
                    throw new ServiceException("月登记未进入该机构的SJXH年度计划");
                validateEventWorkflow(year,workflow);
            }catch(ServiceException e){blockers.add("销毁月任务"+id+e.getMessage());blocked.add(org);}
        }
        for(var workflow:registered)if(eventItems.stream().anyMatch(i->Objects.equals(i.get("orgId"),workflow.get("orgId")) && Objects.equals(i.get("itemId"),workflow.get("itemId"))))
            if(!monthly.containsKey(number(workflow,"taskId"))){blockers.add("销毁任务"+workflow.get("taskId")+"缺少唯一月份登记");blocked.add(number(workflow,"orgId"));}
        for(var receipt:years.selectEventFirstReceipts(eventYearStart(year),eventYearEnd(year)))
        {
            Long org=number(receipt,"orgId");if(eventItems.stream().noneMatch(i->Objects.equals(i.get("orgId"),org)))continue;
            var registry=receipt.get("taskId")==null?null:monthly.get(number(receipt,"taskId"));
            if(registry==null || !Objects.equals(registry.get("orgId"),org) || receipt.get("firstSubmittedAt")==null
                || !date(receipt.get("acceptedAt")).equals(date(receipt.get("firstSubmittedAt")))
                || date(receipt.get("acceptedAt")).before(date(registry.get("openingDate")))
                || !date(receipt.get("acceptedAt")).before(date(registry.get("finalEndAt"))))
            {blockers.add("销毁事件"+receipt.get("eventId")+"首次提交尚未完整关联正确月份任务");blocked.add(org);}
        }
        return blocked;
    }

    private static Date businessDay(LocalDate value){return Date.from(value.atStartOfDay(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toInstant());}
    private static Date eventYearStart(int year){return businessDay(LocalDate.of(year-1,11,11));}
    private static Date eventYearEnd(int year){return businessDay(LocalDate.of(year,11,11));}
    private void refreshDynamicManifest(int year)
    {
        var tasks=years.selectExpectedTasks(year);var itemRows=years.selectExpectedItems(year);var canon=canonical(itemRows,tasks);
        Date last=null;for(var row:tasks){Date end=date(row.get("finalEndAt"));if(last==null || end.after(last))last=end;}
        if(itemRows.stream().anyMatch(r->"EVENT_DYNAMIC".equals(r.get("scoringMode"))) && (last==null || last.before(eventYearEnd(year))))last=eventYearEnd(year);
        var update=new HashMap<String,Object>();update.put("year",year);update.put("expectedCount",tasks.size());update.put("manifestHash",sha(canon.toJSONString()));
        update.put("lastEndAt",last);update.put("planJson",canon.toJSONString());if(years.refreshManifest(update)!=1)throw new ServiceException("动态应报清单更新失败");
    }
    private static JSONArray canonical(List<Map<String,Object>> itemRows,List<Map<String,Object>> tasks)
    {
        var canon=new JSONArray();for(var row:itemRows)canon.add(JSONArray.of(row.get("orgId"),row.get("itemId"),row.get("scoringMode"),amount(row.get("fullScore")).toPlainString(),row.get("requiredScoredTasks"),row.get("requiredStageTasks")));
        for(var row:tasks)canon.add(JSONArray.of(row.get("taskId"),row.get("configHash")));return canon;
    }

    /** Internal scheduling operation, deliberately not exposed as an administrator force-seal endpoint. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void sealManifest(int year,List<QcExpectedItemPlan> plans,List<Long> expectedTaskIds)
    {
        requireCurrentReads();validateYear(year);years.ensureYear(year);var control=years.lockYear(year);
        if(control.get("scoreFrozenAt")!=null)throw new ServiceException("年度分数已冻结，不能改变应报清单");
        if(plans==null || plans.isEmpty() || expectedTaskIds==null)
        { throw new ServiceException("须提供经核对的事项批次计划及完整任务清单"); }
        var enabledOrgs=orgs.selectEnabledOrgs();var enabledItems=items.selectEnabledItems();
        if(enabledOrgs.isEmpty() || enabledItems.isEmpty())throw new ServiceException("没有完整的启用机构和事项范围，不能封存年度清单");
        Map<Long,QcExpectedItemPlan> byItem=new TreeMap<>();
        for(var plan:plans)
        {
            if(plan==null || plan.itemId()==null || plan.itemId()<=0 || byItem.put(plan.itemId(),plan)!=null
                    || !Set.of("BATCH","ANNUAL_COUNT","DYNAMIC","EVENT_DYNAMIC").contains(Objects.toString(plan.scoringMode(),""))
                    || plan.requiredScoredTasks()<0 || plan.requiredStageTasks()<0
                    || (!Set.of("DYNAMIC","EVENT_DYNAMIC").contains(plan.scoringMode()) && plan.requiredScoredTasks()<1)
                    || (Set.of("DYNAMIC","EVENT_DYNAMIC").contains(plan.scoringMode()) && (plan.requiredScoredTasks()!=0 || plan.requiredStageTasks()!=0))
                    || ("BATCH".equals(plan.scoringMode()) && plan.requiredStageTasks()!=0)
                    || ("ANNUAL_COUNT".equals(plan.scoringMode()) && plan.requiredScoredTasks()!=1))
            { throw new ServiceException("事项年度批次计划无效或重复"); }
        }
        Set<Long> activeItemIds=new TreeSet<>();for(var item:enabledItems)activeItemIds.add(item.getItemId());
        if(!byItem.keySet().equals(activeItemIds))throw new ServiceException("年度计划必须覆盖全部启用事项，不能按已生成任务反推应报数");
        for(var item:enabledItems)if("DYNAMIC".equals(byItem.get(item.getItemId()).scoringMode()) && !"ZGZL".equals(item.getCode()))
        { throw new ServiceException("本批动态应报计划仅用于ZGZL，不能静默降低其他事项的固定批次要求"); }
        for(var item:enabledItems)if("EVENT_DYNAMIC".equals(byItem.get(item.getItemId()).scoringMode()) && !"SJXH".equals(item.getCode()))
        { throw new ServiceException("主动月任务计划仅用于SJXH，不能替代其他事项固定应报批次"); }
        Set<Long> supplied=new TreeSet<>();
        for(Long id:expectedTaskIds)if(id==null || id<=0 || !supplied.add(id))throw new ServiceException("年度任务清单包含无效或重复编号");
        var registered=years.selectWorkflows(year);Set<Long> actual=new TreeSet<>();
        for(var row:registered)actual.add(number(row,"taskId"));
        if(!supplied.equals(actual))throw new ServiceException("年度任务清单与已注册任务不一致，不能漏报或纳入别年任务");
        Set<Long> activeOrgIds=new TreeSet<>();for(var org:enabledOrgs)activeOrgIds.add(org.getOrgId());
        Map<String,List<Map<String,Object>>> grouped=new HashMap<>();Date last=null;
        List<Map<String,Object>> expectedRows=new ArrayList<>();
        for(var row:registered)
        {
            Long org=number(row,"orgId"),item=number(row,"itemId");
            if(!activeOrgIds.contains(org) || !activeItemIds.contains(item))throw new ServiceException("年度任务包含计划外或已停用机构/事项，请先核对范围");
            String phase=Objects.toString(row.get("assessmentPhase"),"");var plan=byItem.get(item);
            boolean eventDynamic="EVENT_DYNAMIC".equals(plan.scoringMode()),dynamic="DYNAMIC".equals(plan.scoringMode()) || eventDynamic;
            if(!(dynamic?"BATCH":plan.scoringMode()).equals(row.get("scoringMode"))
                    || ((dynamic || "BATCH".equals(plan.scoringMode()))?!"BATCH".equals(phase):!Set.of("STAGE","FINAL").contains(phase)))
            { throw new ServiceException("任务计分方式或阶段与显式年度计划不一致"); }
            if(eventDynamic)validateEventWorkflow(year,row);else if(dynamic)validateDynamicWorkflow(year,row);
            if("ANNUAL_COUNT".equals(plan.scoringMode()) && (row.get("annualRequiredCount")==null
                    || ((Number)row.get("annualRequiredCount")).intValue()<1 || row.get("annualMissingPerRecord")==null
                    || amount(row.get("annualMissingPerRecord")).signum()<0 || row.get("annualRecordRuleJson")==null))
            { throw new ServiceException("年度累计事项缺少有效的数量和逐记录计分规则"); }
            if(!Objects.equals(((Number)row.get("workflowVersion")).intValue(),2) || row.get("finalEndAt")==null)
            { throw new ServiceException("年度任务流程或截止配置不完整"); }
            var copy=new HashMap<>(row);copy.put("configHash",configHash(row));expectedRows.add(copy);
            grouped.computeIfAbsent(key(org,item),k->new ArrayList<>()).add(row);
            Date end=date(row.get("finalEndAt"));if(last==null || end.after(last))last=end;
        }
        List<Map<String,Object>> itemRows=new ArrayList<>();
        for(var org:enabledOrgs)for(var item:enabledItems)
        {
            var plan=byItem.get(item.getItemId());var tasks=grouped.getOrDefault(key(org.getOrgId(),item.getItemId()),List.of());
            long scored=tasks.stream().filter(t->!"STAGE".equals(t.get("assessmentPhase"))).count();
            long stage=tasks.stream().filter(t->"STAGE".equals(t.get("assessmentPhase"))).count();
            if((!Set.of("DYNAMIC","EVENT_DYNAMIC").contains(plan.scoringMode()) && scored!=plan.requiredScoredTasks()) || stage!=plan.requiredStageTasks())
            { throw new ServiceException(org.getOrgCode()+"/"+item.getCode()+"生成批次数与年度计划不符，暂停封存"); }
            Long finalTask=null;Date finalEnd=null;
            if("ANNUAL_COUNT".equals(plan.scoringMode()))
            {
                var finalRow=tasks.stream().filter(t->"FINAL".equals(t.get("assessmentPhase"))).findFirst()
                        .orElseThrow(()->new ServiceException("年度累计事项缺少唯一收口任务"));
                finalTask=number(finalRow,"taskId");finalEnd=date(finalRow.get("finalEndAt"));
            }
            for(var task:tasks)
            {
                if(amount(task.get("fullScore")).compareTo(item.getScore())!=0)throw new ServiceException("任务满分快照与年度事项满分不一致");
                if(finalTask!=null && ((task.get("collectionTaskId")!=null && !finalTask.equals(number(task,"collectionTaskId")))
                        || ("STAGE".equals(task.get("assessmentPhase")) && (task.get("collectionTaskId")==null || date(task.get("finalEndAt")).after(finalEnd)))))
                { throw new ServiceException("年度阶段任务未关联同一收口任务或阶段截止晚于收口"); }
            }
            var row=new HashMap<String,Object>();row.put("year",year);row.put("orgId",org.getOrgId());row.put("itemId",item.getItemId());
            row.put("orgCode",org.getOrgCode());row.put("orgName",org.getOrgName());row.put("itemCode",item.getCode());row.put("itemName",item.getName());
            row.put("scoringMode",plan.scoringMode());row.put("fullScore",item.getScore());
            row.put("requiredScoredTasks",plan.requiredScoredTasks());row.put("requiredStageTasks",plan.requiredStageTasks());itemRows.add(row);
        }
        expectedRows.sort(Comparator.comparingLong(t->number(t,"taskId")));
        itemRows.sort(Comparator.comparingLong((Map<String,Object> t)->number(t,"orgId")).thenComparingLong(t->number(t,"itemId")));
        var eventProblems=new ArrayList<String>();eventInventoryBlockers(year,itemRows,registered,eventProblems);
        if(!eventProblems.isEmpty())throw new ServiceException("销毁主动月任务年度清单不完整："+eventProblems.get(0));
        if(itemRows.stream().anyMatch(i->"EVENT_DYNAMIC".equals(i.get("scoringMode"))) && (last==null || last.before(eventYearEnd(year))))last=eventYearEnd(year);
        var canon=new JSONArray();for(var row:itemRows)canon.add(JSONArray.of(row.get("orgId"),row.get("itemId"),row.get("scoringMode"),amount(row.get("fullScore")).toPlainString(),row.get("requiredScoredTasks"),row.get("requiredStageTasks")));
        for(var row:expectedRows)canon.add(JSONArray.of(row.get("taskId"),row.get("configHash")));
        String hash=sha(canon.toJSONString());
        if(control.get("manifestSealedAt")!=null)
        {
            if(hash.equals(control.get("manifestHash")))return;
            throw new ServiceException("年度应报清单已经封存，不能覆盖为另一份计划");
        }
        if(!years.selectExpectedItems(year).isEmpty() || !years.selectExpectedTasks(year).isEmpty())throw new ServiceException("发现未完成的年度清单，暂停以便核对");
        for(var row:itemRows)if(years.insertExpectedItem(row)!=1)throw new ServiceException("年度事项计划保存失败");
        for(var row:expectedRows)if(years.insertExpectedTask(row)!=1)throw new ServiceException("年度任务清单保存失败");
        var update=new HashMap<String,Object>();update.put("year",year);update.put("now",Date.from(clock.instant()));
        update.put("expectedCount",expectedRows.size());update.put("manifestHash",hash);update.put("lastEndAt",last);update.put("planJson",canon.toJSONString());
        if(years.sealManifest(update)!=1)throw new ServiceException("年度清单封存失败");
    }

    /** Caller permissions are applied after calculation; reviewers never gain global score access. */
    public Map<String,Object> summary(int year,Long orgId)
    {
        scope.checkNonReviewAccess();
        if(orgId!=null && !scope.canReadOrg(orgId))throw new ServiceException("无权查看该机构年度得分");
        var result=new HashMap<>(snapshotInternal(year));var permitted=new ArrayList<Map<String,Object>>();
        for(var row:orgRows(result))
        {
            Long id=number(row,"orgId");
            if((orgId==null || orgId.equals(id)) && scope.canReadOrg(id))permitted.add(row);
        }
        result.put("orgs",permitted);
        if(!scope.isSystemAdmin())
        {
            Set<Long> readable=new HashSet<>();
            for(var org:permitted)readable.add(number(org,"orgId"));
            // The inventory itself stays internal. Never return other institutions' identifiers,
            // per-task blockers or global batch counts to a leader/filler score request.
            for(var org:orgs.selectEnabledOrgs())
            {
                Long id=org.getOrgId();
                if((orgId==null || orgId.equals(id)) && scope.canReadOrg(id))readable.add(id);
            }
            long expected=years.selectExpectedTasks(year).stream().filter(row->readable.contains(number(row,"orgId"))).count();
            long registered=years.selectWorkflows(year).stream().filter(row->readable.contains(number(row,"orgId"))).count();
            result.put("expectedTaskCount",expected);result.put("registeredTaskCount",registered);
            result.put("blockingReasons",Boolean.TRUE.equals(result.get("readyToFreeze"))?List.of():
                    List.of("集团年度考核尚未全部完成，暂未封分"));
        }
        return result;
    }

    /** Internal calculation for the automatic worker; no controller exposes it without summary() scope. */
    public Map<String,Object> snapshotInternal(int year)
    {
        validateYear(year);var control=years.selectYear(year);var result=new HashMap<String,Object>();
        result.put("year",year);result.put("manifestSealed",control!=null && control.get("manifestSealedAt")!=null);
        result.put("scoreFrozen",control!=null && control.get("scoreFrozenAt")!=null);
        result.put("frozenAt",control==null?null:control.get("scoreFrozenAt"));
        var expected=years.selectExpectedTasks(year);var registered=years.selectWorkflows(year);var blockers=new ArrayList<String>();
        result.put("expectedTaskCount",expected.size());result.put("registeredTaskCount",registered.size());
        if(control==null || control.get("manifestSealedAt")==null)
        {
            blockers.add("年度完整应报清单尚未封存");result.put("orgs",List.of());result.put("blockingReasons",blockers);result.put("readyToFreeze",false);return result;
        }
        if(control.get("scoreFrozenAt")!=null)
        {
            var saved=new ArrayList<Map<String,Object>>();for(var row:years.selectSavedResults(year))saved.add(JSON.parseObject(String.valueOf(row.get("resultJson"))));
            Set<Long> expectedOrgIds=new HashSet<>();for(var row:years.selectExpectedItems(year))expectedOrgIds.add(number(row,"orgId"));
            Set<Long> resultOrgIds=new HashSet<>();for(var row:saved)resultOrgIds.add(number(row,"orgId"));
            if(expectedOrgIds.isEmpty() || !expectedOrgIds.equals(resultOrgIds) || saved.size()!=expectedOrgIds.size())
            { throw new ServiceException("年度封分标记缺少完整结果快照，请联系运维核对"); }
            result.put("orgs",saved);result.put("blockingReasons",List.of());result.put("readyToFreeze",true);return result;
        }
        Map<Long,Map<String,Object>> live=new HashMap<>();for(var row:registered)live.put(number(row,"taskId"),row);
        Set<Long> wanted=new HashSet<>();for(var row:expected)wanted.add(number(row,"taskId"));
        if(!wanted.equals(live.keySet()) || !(control.get("expectedCount") instanceof Number count)
                || expected.size()!=count.intValue())blockers.add("年度已注册任务与封存清单不一致");
        for(var row:expected)
        {
            var current=live.get(number(row,"taskId"));
            if(current==null || !Objects.equals(row.get("configHash"),configHash(current)))blockers.add("任务"+row.get("taskId")+"配置与年度快照不一致");
        }
        List<Map<String,Object>> expectedItems=years.selectExpectedItems(year);
        var storedCanonical=new JSONArray();
        for(var row:expectedItems)storedCanonical.add(JSONArray.of(row.get("orgId"),row.get("itemId"),row.get("scoringMode"),amount(row.get("fullScore")).toPlainString(),row.get("requiredScoredTasks"),row.get("requiredStageTasks")));
        for(var row:expected)storedCanonical.add(JSONArray.of(row.get("taskId"),row.get("configHash")));
        if(!sha(storedCanonical.toJSONString()).equals(control.get("manifestHash")))blockers.add("年度封存清单内容校验失败");
        Set<Long> plannedOrgs=new HashSet<>(),plannedItems=new HashSet<>();
        for(var row:expectedItems){plannedOrgs.add(number(row,"orgId"));plannedItems.add(number(row,"itemId"));}
        Set<Long> activeOrgs=new HashSet<>(),activeItems=new HashSet<>();
        for(var org:orgs.selectEnabledOrgs())activeOrgs.add(org.getOrgId());for(var item:items.selectEnabledItems())activeItems.add(item.getItemId());
        if(!plannedOrgs.equals(activeOrgs) || !plannedItems.equals(activeItems))blockers.add("启用机构/事项范围与年度清单不一致");
        Set<String> pairs=new HashSet<>();for(var row:expectedItems)pairs.add(key(number(row,"orgId"),number(row,"itemId")));
        if((long)pairs.size()!=(long)activeOrgs.size()*activeItems.size())blockers.add("年度机构事项组合清单不完整");
        Set<Long> dynamicBlocked=dynamicBlockers(year,expectedItems,registered,blockers);
        Set<Long> eventBlocked=eventInventoryBlockers(year,expectedItems,registered,blockers);
        if(expectedItems.stream().anyMatch(i->"EVENT_DYNAMIC".equals(i.get("scoringMode"))) && clock.instant().isBefore(eventYearEnd(year).toInstant()))
            blockers.add("SJXH年度主动提交窗口尚未结束（11/10含当天）");
        Set<Long> cancelled=new HashSet<>();if(expectedItems.stream().anyMatch(r->"DYNAMIC".equals(r.get("scoringMode"))))
        { for(var obligation:years.selectObligations(year))if("CANCELLED".equals(obligation.get("status")) && obligation.get("taskId")!=null)cancelled.add(number(obligation,"taskId")); }
        Map<String,List<Map<String,Object>>> grouped=new HashMap<>();
        for(var state:years.selectStates(year))
        {
            grouped.computeIfAbsent(key(number(state,"orgId"),number(state,"itemId")),k->new ArrayList<>()).add(state);
            state.put("cancelled",cancelled.contains(number(state,"taskId")));
            if(Boolean.TRUE.equals(state.get("cancelled")))continue;
            if(date(state.get("finalEndAt")).getTime()>clock.millis())blockers.add("任务"+state.get("taskId")+"窗口未结束");
            String problem=notReady(state);if(problem!=null)blockers.add("任务"+state.get("taskId")+problem);
        }
        Map<Long,Map<String,Object>> orgResults=new TreeMap<>();
        for(var expectedItem:expectedItems)
        {
            Long org=number(expectedItem,"orgId"),item=number(expectedItem,"itemId");
            var states=grouped.getOrDefault(key(org,item),List.of());
            var itemResult=itemResult(expectedItem,states);
            if("DYNAMIC".equals(expectedItem.get("scoringMode")) && dynamicBlocked.contains(org))
            {itemResult.put("confirmed",false);itemResult.put("status","来源待处理");}
            if("EVENT_DYNAMIC".equals(expectedItem.get("scoringMode")) && eventBlocked.contains(org))
            {itemResult.put("confirmed",false);itemResult.put("status","月任务关联待核对");}
            if(!Boolean.TRUE.equals(itemResult.get("confirmed")))blockers.add("机构"+org+"事项"+item+"年度要求尚未完成");
            var orgResult=orgResults.computeIfAbsent(org,id->{var row=new HashMap<String,Object>();row.put("orgId",id);row.put("orgCode",expectedItem.get("orgCode"));row.put("orgName",expectedItem.get("orgName"));row.put("items",new ArrayList<Map<String,Object>>());return row;});
            itemRows(orgResult).add(itemResult);
        }
        for(var org:orgResults.values())
        {
            BigDecimal full=ZERO,deduct=ZERO,confirmed=ZERO,confirmedFull=ZERO;
            for(var item:itemRows(org))
            {
                full=full.add(amount(item.get("fullScore")));deduct=deduct.add(amount(item.get("effectiveDeduct")));
                if(Boolean.TRUE.equals(item.get("confirmed"))){confirmed=confirmed.add(amount(item.get("currentScore")));confirmedFull=confirmedFull.add(amount(item.get("fullScore")));}
            }
            org.put("fullScore",full);org.put("totalDeduct",deduct);org.put("tentativeScore",full.subtract(deduct));org.put("confirmedScore",confirmed);org.put("confirmedFullScore",confirmedFull);
        }
        result.put("orgs",new ArrayList<>(orgResults.values()));result.put("blockingReasons",blockers);result.put("readyToFreeze",blockers.isEmpty());return result;
    }

    private Map<String,Object> itemResult(Map<String,Object> expected,List<Map<String,Object>> states)
    {
        var result=new HashMap<>(expected);BigDecimal initial=ZERO,effective=ZERO,full=amount(expected.get("fullScore"));
        boolean annual="ANNUAL_COUNT".equals(expected.get("scoringMode"));
        Boolean componentMode=null;JSONObject scorePolicy=null;
        var initialFacts=new ArrayList<com.ca.report.it.util.QcScoreComponents.Contribution>();
        var effectiveFacts=new ArrayList<com.ca.report.it.util.QcScoreComponents.Contribution>();
        // Check all registered active tasks, including future work: a mixed annual budget cannot be inferred.
        for(var state:states)
        {
            if(Boolean.TRUE.equals(state.get("cancelled")))continue;
            String rule=Objects.toString(state.get("initialRuleJson"),null);
            boolean v3=com.ca.report.it.util.QcScoreComponents.isV3(rule);
            if(componentMode!=null && componentMode!=v3)throw new ServiceException("同机构同事项年度不能混合旧总额与新分项评分");
            componentMode=v3;
            if(v3)
            {
                var policy=com.ca.report.it.util.QcScoreComponents.scorePolicy(rule,full);
                if(scorePolicy!=null && !scorePolicy.equals(policy))throw new ServiceException("同机构同事项年度分项政策不一致");
                scorePolicy=policy;
            }
        }
        int frozen=0,pending=0;boolean complete=true;var taskResults=new ArrayList<Map<String,Object>>();
        for(var state:states)
        {
            if(Boolean.TRUE.equals(state.get("cancelled")))
            {var cancelled=new HashMap<>(state);cancelled.put("scored",false);taskResults.add(cancelled);continue;}
            boolean stage="STAGE".equals(state.get("assessmentPhase"));String problem=notReady(state);
            if(problem!=null || date(state.get("finalEndAt")).getTime()>clock.millis())complete=false;
            if(Boolean.TRUE.equals(flag(state.get("selected"))) && !"COMPLETED".equals(state.get("reviewStatus")))pending++;
            var row=new HashMap<>(state);row.put("scored",!stage);taskResults.add(row);
            if(stage && state.get("freezeId")!=null && annual)
            {
                Long task=number(state,"taskId");var stageResult=annualResults.resolve(workflows.selectFreeze(task),workflows.selectWorkflow(task));
                row.put("effectiveTaskDeduct",stageResult.get("effectiveDeduct"));row.put("annualDetails",stageResult);
                row.put("initialComponentDetailJson",stageResult.get("initialComponentDetailJson"));
                row.put("effectiveComponentDetailJson",stageResult.get("effectiveComponentDetailJson"));
            }
            if(stage || state.get("freezeId")==null)continue;
            frozen++;BigDecimal auto=amount(state.get("initialDeduct")),current=auto;
            if(annual)
            {
                Long task=number(state,"taskId");var resolved=annualResults.resolve(workflows.selectFreeze(task),workflows.selectWorkflow(task));
                auto=amount(resolved.get("initialDeduct"));current=amount(resolved.get("effectiveDeduct"));row.put("annualDetails",resolved);
                if(Boolean.TRUE.equals(componentMode))
                {
                    // The resolver already aggregated exact RECORD namespaces and annual quantity once.
                    // Feeding that result back through Contribution would double-namespace the source facts.
                    var autoDetail=componentDetail(resolved.get("initialComponentDetailJson"),auto,scorePolicy,true);
                    var currentDetail=componentDetail(resolved.get("effectiveComponentDetailJson"),current,scorePolicy,true);
                    result.put("initialComponentDetailJson",autoDetail.toJSONString());
                    result.put("effectiveComponentDetailJson",currentDetail.toJSONString());
                    row.put("initialComponentDetailJson",autoDetail.toJSONString());row.put("effectiveComponentDetailJson",currentDetail.toJSONString());
                }
            }
            else
            {
                if("COMPLETED".equals(state.get("reviewStatus")))current=amount(state.get("effectiveDeduct"));
                if(Boolean.TRUE.equals(componentMode))
                {
                    String namespace="TASK:"+number(state,"taskId");
                    var autoDetail=componentDetail(state.get("initialDetailJson"),auto,scorePolicy,false);
                    Object effectiveDetail="COMPLETED".equals(state.get("reviewStatus"))?state.get("componentDetailJson"):state.get("initialDetailJson");
                    var currentDetail=componentDetail(effectiveDetail,current,scorePolicy,false);
                    initialFacts.add(new com.ca.report.it.util.QcScoreComponents.Contribution(namespace,autoDetail.toJSONString()));
                    effectiveFacts.add(new com.ca.report.it.util.QcScoreComponents.Contribution(namespace,currentDetail.toJSONString()));
                    row.put("initialComponentDetailJson",autoDetail.toJSONString());row.put("effectiveComponentDetailJson",currentDetail.toJSONString());
                }
            }
            if(auto.signum()<0 || current.signum()<0)throw new ServiceException("年度任务扣分异常");
            row.put("effectiveTaskDeduct",current);initial=initial.add(auto);effective=effective.add(current);
        }
        boolean eventDynamic="EVENT_DYNAMIC".equals(expected.get("scoringMode")),dynamic="DYNAMIC".equals(expected.get("scoringMode")) || eventDynamic;
        if(eventDynamic && (!(expected.get("year") instanceof Number year) || clock.instant().isBefore(eventYearEnd(year.intValue()).toInstant())))complete=false;
        if(Boolean.TRUE.equals(componentMode) && !annual)
        {
            var auto=com.ca.report.it.util.QcScoreComponents.aggregate(scorePolicy,initialFacts);
            var current=com.ca.report.it.util.QcScoreComponents.aggregate(scorePolicy,effectiveFacts);
            initial=auto.deductAmount();effective=current.deductAmount();
            result.put("initialComponentDetailJson",auto.detailJson());result.put("effectiveComponentDetailJson",current.detailJson());
        }
        if(!dynamic && states.size()!=((Number)expected.get("requiredScoredTasks")).intValue()+((Number)expected.get("requiredStageTasks")).intValue())complete=false;
        result.put("initialDeduct",initial.min(full));result.put("effectiveDeduct",effective.min(full));result.put("currentScore",full.subtract(effective.min(full)));
        result.put("confirmed",complete);result.put("status",complete?"已确认":"待完成");
        result.put("expectedScoredTasks",dynamic?states.stream().filter(r->!Boolean.TRUE.equals(r.get("cancelled"))).count():expected.get("requiredScoredTasks"));
        result.put("frozenScoredTasks",frozen);result.put("expectedStageTasks",expected.get("requiredStageTasks"));result.put("pendingReviews",pending);result.put("taskResults",taskResults);return result;
    }

    private static JSONObject componentDetail(Object raw,BigDecimal stored,JSONObject policy,boolean alreadyAggregated)
    {
        JSONObject detail;
        try{detail=raw==null?null:JSON.parseObject(String.valueOf(raw));}
        catch(RuntimeException e){throw new ServiceException("新分项计分缺少有效的裁定明细");}
        if(detail==null || detail.getIntValue("version")!=3 || detail.getJSONObject("scorePolicy")==null
                || detail.getBigDecimal("deductAmount")==null
                || detail.getBigDecimal("deductAmount").compareTo(stored)!=0)
        {throw new ServiceException("分项明细、政策或已保存总扣分不一致，暂停年度汇总");}
        // MySQL JSON normalizes numeric representations (3.00 -> 3.0 and 1L -> 1).
        // Re-parse through the policy contract so only representation changes disappear;
        // real changes to IDs/revisions/components/caps/aggregation remain mismatches.
        var storedPolicy=com.ca.report.it.util.QcScoreComponents.scorePolicy(JSONObject.of(
            "version",3,"scorePolicy",detail.getJSONObject("scorePolicy"),
            "missing_submission",JSONObject.of("facts",new JSONArray()),"checks",new JSONArray()).toJSONString(),policy.getBigDecimal("itemCap"));
        if(!policy.equals(storedPolicy))throw new ServiceException("分项明细政策与年度任务政策不一致，暂停年度汇总");
        if(!alreadyAggregated)
        {
            var calculated=com.ca.report.it.util.QcScoreComponents.aggregate(policy,List.of(
                new com.ca.report.it.util.QcScoreComponents.Contribution("VALIDATE",detail.toJSONString())));
            if(calculated.deductAmount().compareTo(stored)!=0)throw new ServiceException("分项事实与总扣分不一致，不能采用旧总额猜测");
        }
        return detail;
    }

    private Set<Long> dynamicBlockers(int year,List<Map<String,Object>> expectedItems,List<Map<String,Object>> registered,List<String> blockers)
    {
        Set<Long> blocked=new HashSet<>();
        if(expectedItems.stream().noneMatch(row->"DYNAMIC".equals(row.get("scoringMode"))))return blocked;
        Map<String,Map<String,Object>> events=new HashMap<>();
        for(var event:years.selectSourceEvents(year))
        {
            events.put(sourceKey(event),event);
            if(!"RESOLVED".equals(event.get("status")))
            {blockers.add("整改来源"+event.get("eventId")+"处理尚未完成");blocked.add(number(event,"orgId"));}
            else if(event.get("outcomeJson")==null || !outcomeHash(String.valueOf(event.get("outcomeJson"))).equals(event.get("outcomeHash")))
            {blockers.add("整改来源"+event.get("eventId")+"处理凭据缺失或校验失败");blocked.add(number(event,"orgId"));}
        }
        for(var evidence:years.selectSourceEvidence(year))
        {
            var receipt=events.get(sourceKey(evidence));
            if(receipt==null || !"RESOLVED".equals(receipt.get("status")) || !number(receipt,"sourceTaskId").equals(number(evidence,"sourceTaskId"))
                    || amount(receipt.get("sourceDeduct")).compareTo(amount(evidence.get("sourceDeduct")))!=0)
            {blockers.add("任务"+evidence.get("sourceTaskId")+"的"+evidence.get("sourceKind")+"来源尚未完成整改义务核对");blocked.add(number(evidence,"orgId"));}
        }
        Map<Long,Map<String,Object>> tasks=new HashMap<>();for(var row:registered)tasks.put(number(row,"taskId"),row);
        Set<Long> obligationTasks=new HashSet<>();
        for(var obligation:years.selectObligations(year))
        {
            Long org=number(obligation,"orgId"),target=number(obligation,"targetItemId");
            if(dynamicPlan(year,org,target)==null)
            {blockers.add("整改义务"+obligation.get("obligationId")+"不属于已声明的动态事项");blocked.add(org);}
            if("CANCELLED".equals(obligation.get("status")))
            {if(obligation.get("taskId")!=null)obligationTasks.add(number(obligation,"taskId"));continue;}
            if(!"ACTIVE".equals(obligation.get("status")) || obligation.get("issuedAt")==null || obligation.get("taskId")==null)
            {blockers.add("整改义务"+obligation.get("obligationId")+"尚未正式下发或登记对应任务");blocked.add(org);continue;}
            Long taskId=number(obligation,"taskId");obligationTasks.add(taskId);var task=tasks.get(taskId);
            if(task==null)
            {blockers.add("整改义务"+obligation.get("obligationId")+"缺少真实年度任务");blocked.add(org);continue;}
            validateDynamicWorkflow(year,task);
        }
        for(var row:registered)if(dynamicPlan(year,number(row,"orgId"),number(row,"itemId"))!=null && !obligationTasks.contains(number(row,"taskId")))
        {blockers.add("动态任务"+row.get("taskId")+"未绑定唯一真实来源义务");blocked.add(number(row,"orgId"));}
        return blocked;
    }

    private static String notReady(Map<String,Object> row)
    {
        if(row.get("freezeId")==null)return "尚未冻结初判";
        if(row.get("memberId")==null || !"SEALED".equals(row.get("sampleStatus")))return "尚未完整抽样封池";
        if(!Objects.equals(row.get("policyVersion"),row.get("samplePolicyVersion"))
                || !Objects.equals(row.get("finalEndAt"),row.get("sampleFinalEndAt")))return "抽样截止批次与年度任务不一致";
        Boolean selected=flag(row.get("selected")),eligible=flag(row.get("eligible"));
        if(selected==null || eligible==null || eligible!=(row.get("frozenSubId")!=null))return "抽样材料清单不一致";
        if(selected && (!"COMPLETED".equals(row.get("reviewStatus")) || row.get("effectiveVerdictId")==null
                || row.get("referencedVerdictId")==null || row.get("effectiveDeduct")==null))return "抽样复核尚未完成（含待分派）";
        if(!selected && row.get("reviewTaskId")!=null)return "未抽中却存在复核任务，需核对";
        return null;
    }

    /** RC is mandatory even inside a caller transaction: stale RR snapshots must fail closed. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public boolean tryFreeze(int year)
    {
        requireCurrentReads();validateYear(year);years.ensureYear(year);var control=years.lockYear(year);
        if(control.get("scoreFrozenAt")!=null)
        {
            if(control.get("manifestSealedAt")==null)throw new ServiceException("年度封分标记缺少完整应报清单，请联系运维核对");
            snapshotInternal(year);return true;
        }
        var result=snapshotInternal(year);if(!Boolean.TRUE.equals(result.get("readyToFreeze")))return false;
        Date now=Date.from(clock.instant());
        for(var org:orgRows(result))
        {
            var row=new HashMap<>(org);row.put("year",year);row.put("now",now);row.put("resultJson",JSON.toJSONString(org));
            if(years.insertResult(row)!=1)throw new ServiceException("年度结果快照保存失败");
        }
        if(years.freezeYear(year,now)!=1)throw new ServiceException("年度封分状态保存失败");return true;
    }

    /** One fresh RC transaction per year, called by the workflow worker after freeze/sample/assignment. */
    public int trySealReady(int limit)
    {
        if(limit<1 || limit>1000)throw new ServiceException("年度处理批量须为1至1000");
        var tx=new TransactionTemplate(transactionManager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);int sealed=0;
        for(Integer year:years.selectUnfrozenYears(limit))
        {
            try{if(Boolean.TRUE.equals(tx.execute(status->tryFreeze(year))))sealed++;}
            catch(RuntimeException e){LOG.error("V2 year {} could not seal; remaining years continue",year,e);}
        }
        return sealed;
    }

    private void requireCurrentReads()
    {
        Connection connection=DataSourceUtils.getConnection(dataSource);
        try{if(connection.getTransactionIsolation()!=Connection.TRANSACTION_READ_COMMITTED)throw new ServiceException("年度清单/封分须使用READ_COMMITTED事务，拒绝旧快照核对");}
        catch(java.sql.SQLException e){throw new ServiceException("无法核对年度事务隔离级别");}
        finally{DataSourceUtils.releaseConnection(connection,dataSource);}
    }
    private static String configHash(Map<String,Object> row)
    {
        var data=new JSONArray();for(String key:List.of("taskId","year","orgId","itemId","workflowVersion","openingDate","normalDueDate","lateEnabled","graceDays","finalEndAt","sourceKind","sourceId","policyVersion","initialRuleJson","fullScore","scoringMode","assessmentPhase","collectionTaskId","annualRequiredCount","annualMissingPerRecord","annualRecordRuleJson","annualEventDateField"))
        {Object value=row.get(key);data.add(value instanceof Date || value instanceof java.time.LocalDateTime || value instanceof java.time.LocalDate?date(value).getTime():value);}
        return sha(data.toJSONString());
    }
    private static String sha(String value)
    {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static void validateYear(Integer year){if(year==null || year<2000 || year>9999)throw new ServiceException("考核年度无效");}
    private static Long number(Map<String,Object> row,String field){Object value=row.get(field);if(!(value instanceof Number))throw new ServiceException("年度任务缺少"+field);return ((Number)value).longValue();}
    private static BigDecimal amount(Object value){if(value==null)throw new ServiceException("年度分值依据缺失");return value instanceof BigDecimal number?number:new BigDecimal(String.valueOf(value));}
    /** JDBC map results may expose DATETIME as LocalDateTime; its zone is the business zone. */
    private static Date date(Object value)
    {
        if(value instanceof java.sql.Date date)return Date.from(date.toLocalDate().atStartOfDay(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toInstant());
        if(value instanceof Date date)return date;
        if(value instanceof java.time.LocalDateTime date)return Date.from(date.atZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toInstant());
        if(value instanceof java.time.LocalDate date)return Date.from(date.atStartOfDay(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toInstant());
        throw new ServiceException("年度截止时间缺失或格式无效");
    }
    private static String key(Long org,Long item){return org+":"+item;}
    private static Boolean flag(Object value){return value==null?null:value instanceof Boolean bool?bool:((Number)value).intValue()!=0;}
    @SuppressWarnings("unchecked") private static List<Map<String,Object>> orgRows(Map<String,Object> row){return (List<Map<String,Object>>)row.get("orgs");}
    @SuppressWarnings("unchecked") private static List<Map<String,Object>> itemRows(Map<String,Object> row){return (List<Map<String,Object>>)row.get("items");}
}
