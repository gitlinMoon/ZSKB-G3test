package com.ca.report.it.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.time.Clock;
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

    private Map<String,Object> lock(Integer year)
    {
        validateYear(year);years.ensureYear(year);var state=years.lockYear(year);
        if(state==null || state.get("scoreFrozenAt")!=null)throw new ServiceException("年度分数已冻结，不能修改材料或任务");
        return state;
    }

    /** Internal scheduling operation, deliberately not exposed as an administrator force-seal endpoint. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void sealManifest(int year,List<QcExpectedItemPlan> plans,List<Long> expectedTaskIds)
    {
        requireCurrentReads();validateYear(year);years.ensureYear(year);var control=years.lockYear(year);
        if(control.get("scoreFrozenAt")!=null)throw new ServiceException("年度分数已冻结，不能改变应报清单");
        if(plans==null || plans.isEmpty() || expectedTaskIds==null || expectedTaskIds.isEmpty())
        { throw new ServiceException("须提供经核对的事项批次计划及完整任务清单"); }
        var enabledOrgs=orgs.selectEnabledOrgs();var enabledItems=items.selectEnabledItems();
        if(enabledOrgs.isEmpty() || enabledItems.isEmpty())throw new ServiceException("没有完整的启用机构和事项范围，不能封存年度清单");
        Map<Long,QcExpectedItemPlan> byItem=new TreeMap<>();
        for(var plan:plans)
        {
            if(plan==null || plan.itemId()==null || plan.itemId()<=0 || byItem.put(plan.itemId(),plan)!=null
                    || !Set.of("BATCH","ANNUAL_COUNT").contains(Objects.toString(plan.scoringMode(),""))
                    || plan.requiredScoredTasks()<1 || plan.requiredStageTasks()<0
                    || ("BATCH".equals(plan.scoringMode()) && plan.requiredStageTasks()!=0)
                    || ("ANNUAL_COUNT".equals(plan.scoringMode()) && plan.requiredScoredTasks()!=1))
            { throw new ServiceException("事项年度批次计划无效或重复"); }
        }
        Set<Long> activeItemIds=new TreeSet<>();for(var item:enabledItems)activeItemIds.add(item.getItemId());
        if(!byItem.keySet().equals(activeItemIds))throw new ServiceException("年度计划必须覆盖全部启用事项，不能按已生成任务反推应报数");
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
            if(!plan.scoringMode().equals(row.get("scoringMode"))
                    || ("BATCH".equals(plan.scoringMode())?!"BATCH".equals(phase):!Set.of("STAGE","FINAL").contains(phase)))
            { throw new ServiceException("任务计分方式或阶段与显式年度计划不一致"); }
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
            if(scored!=plan.requiredScoredTasks() || stage!=plan.requiredStageTasks())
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
        Map<String,List<Map<String,Object>>> grouped=new HashMap<>();
        for(var state:years.selectStates(year))
        {
            grouped.computeIfAbsent(key(number(state,"orgId"),number(state,"itemId")),k->new ArrayList<>()).add(state);
            if(date(state.get("finalEndAt")).getTime()>clock.millis())blockers.add("任务"+state.get("taskId")+"窗口未结束");
            String problem=notReady(state);if(problem!=null)blockers.add("任务"+state.get("taskId")+problem);
        }
        Map<Long,Map<String,Object>> orgResults=new TreeMap<>();
        for(var expectedItem:expectedItems)
        {
            Long org=number(expectedItem,"orgId"),item=number(expectedItem,"itemId");
            var states=grouped.getOrDefault(key(org,item),List.of());
            var itemResult=itemResult(expectedItem,states);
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
        int frozen=0,pending=0;boolean complete=true;var taskResults=new ArrayList<Map<String,Object>>();
        for(var state:states)
        {
            boolean stage="STAGE".equals(state.get("assessmentPhase"));String problem=notReady(state);
            if(problem!=null || date(state.get("finalEndAt")).getTime()>clock.millis())complete=false;
            if(Boolean.TRUE.equals(flag(state.get("selected"))) && !"COMPLETED".equals(state.get("reviewStatus")))pending++;
            var row=new HashMap<>(state);row.put("scored",!stage);taskResults.add(row);
            if(stage || state.get("freezeId")==null)continue;
            frozen++;BigDecimal auto=amount(state.get("initialDeduct")),current=auto;
            if("ANNUAL_COUNT".equals(expected.get("scoringMode")))
            {
                Long task=number(state,"taskId");var resolved=annualResults.resolve(workflows.selectFreeze(task),workflows.selectWorkflow(task));
                auto=amount(resolved.get("initialDeduct"));current=amount(resolved.get("effectiveDeduct"));row.put("annualDetails",resolved);
            }
            else if("COMPLETED".equals(state.get("reviewStatus")))current=amount(state.get("effectiveDeduct"));
            if(auto.signum()<0 || current.signum()<0)throw new ServiceException("年度任务扣分异常");
            row.put("effectiveTaskDeduct",current);initial=initial.add(auto);effective=effective.add(current);
        }
        if(states.size()!=((Number)expected.get("requiredScoredTasks")).intValue()+((Number)expected.get("requiredStageTasks")).intValue())complete=false;
        result.put("initialDeduct",initial.min(full));result.put("effectiveDeduct",effective.min(full));result.put("currentScore",full.subtract(effective.min(full)));
        result.put("confirmed",complete);result.put("status",complete?"已确认":"待完成");result.put("expectedScoredTasks",expected.get("requiredScoredTasks"));
        result.put("frozenScoredTasks",frozen);result.put("expectedStageTasks",expected.get("requiredStageTasks"));result.put("pendingReviews",pending);result.put("taskResults",taskResults);return result;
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
