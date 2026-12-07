package com.ca.report.it.service;

import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.*;
import com.ruoyi.common.exception.ServiceException;

/** Live score, progress and deduction facts share the same authoritative arithmetic as yearly sealing. */
@Service
public class QcProgressScoreService {
    @Autowired private QcProgressScoreMapper scores;
    @Autowired private QcRuleCatalogService catalog;
    @Autowired private QcYearService years;
    @Autowired private QcYearMapper yearMapper;
    @Autowired private QcOrgMapper orgs;
    @Autowired private QcItemMapper items;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcScopeService scope;
    @Autowired(required=false) private Clock clock=Clock.systemUTC();
    private static final BigDecimal ZERO=new BigDecimal("0.00");
    @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> summary(int year,Long selectedOrg) {
        if(year<2000 || year>9999)throw new ServiceException("请选择有效年度");
        scope.checkNonReviewAccess();
        if(selectedOrg!=null && !scope.canReadOrg(selectedOrg))throw new ServiceException("无权查看该机构得分");
        var byCode=new HashMap<String,QcItem>();for(var i:items.selectEnabledItems())byCode.put(i.getCode(),i);
        var grouped=new HashMap<String,List<Map<String,Object>>>();
        for(var raw:scores.states(year)) {
            var state=new HashMap<>(raw);state.put("cancelled",truth(raw.get("cancelled")));
            grouped.computeIfAbsent(raw.get("orgId")+":"+raw.get("itemId"),k->new ArrayList<>()).add(state);
        }
        var control=yearMapper.selectYear(year);boolean sealed=control!=null&&control.get("scoreFrozenAt")!=null;
        boolean manifest=control!=null&&control.get("manifestSealedAt")!=null;
        var saved=new HashMap<Long,Map<String,Object>>();
        if(sealed)for(var row:yearMapper.selectSavedResults(year))saved.put(number(row.get("orgId")),JSON.parseObject(String.valueOf(row.get("resultJson"))));
        var output=new ArrayList<Map<String,Object>>();
        for(var org:orgs.selectEnabledOrgs()) {
            if((selectedOrg!=null&&!selectedOrg.equals(org.getOrgId())) || !scope.canReadOrg(org.getOrgId()))continue;
            var row=new LinkedHashMap<String,Object>();var resultItems=new ArrayList<Map<String,Object>>();
            BigDecimal full=ZERO,total=ZERO,confirmed=ZERO,confirmedFull=ZERO;int pending=0,done=0,expected=0,unconfigured=0;
            for(var definition:catalog.items()) {
                var item=byCode.get(definition.getString("code"));if(item==null)throw new ServiceException("正式事项未启用，不能生成完整得分明细");
                String code=item.getCode();var states=grouped.getOrDefault(org.getOrgId()+":"+item.getItemId(),List.of());
                int required=required(code,year,false),stage=required(code,year,true);boolean dynamic="ZGZL".equals(code),event="SJXH".equals(code);
                var expectation=new HashMap<String,Object>();expectation.put("year",year);expectation.put("itemId",item.getItemId());expectation.put("itemCode",code);expectation.put("itemName",item.getName());
                expectation.put("fullScore",definition.getBigDecimal("fullScore"));expectation.put("scoringMode",dynamic?"DYNAMIC":event?"EVENT_DYNAMIC":definition.getString("mode").equals("ANNUAL_COUNT")?"ANNUAL_COUNT":"BATCH");
                expectation.put("requiredScoredTasks",required);expectation.put("requiredStageTasks",stage);
                boolean eventConfigured=event && yearMapper.selectExpectedItems(year).stream().anyMatch(p->Objects.equals(number(p.get("orgId")),org.getOrgId()) && Objects.equals(number(p.get("itemId")),item.getItemId()) && "EVENT_DYNAMIC".equals(p.get("scoringMode")));
                boolean configured=!"PAUSED".equals(definition.getString("scoringStatus")) && (dynamic?years.hasDynamicPlan(year):event?eventConfigured:states.size()==required+stage && required>0);
                Map<String,Object> calculated=years.projectItem(expectation,states);
                if(!configured){calculated.put("confirmed",false);unconfigured++;}
                if((dynamic || event) && (!manifest || LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE)).isBefore(LocalDate.of(year,11,11))
                    || !years.pendingDynamicSources(year).isEmpty()))calculated.put("confirmed",false);
                var view=itemView(year,definition,calculated,states,configured);resultItems.add(view);
                full=full.add(amount(view.get("fullScore")));total=total.add(amount(view.get("effectiveDeduct")));
                if(Boolean.TRUE.equals(view.get("confirmed"))){confirmed=confirmed.add(amount(view.get("currentScore")));confirmedFull=confirmedFull.add(amount(view.get("fullScore")));}
                pending+=((Number)view.get("pendingReviews")).intValue();done+=((Number)view.get("completedBatches")).intValue();expected+=((Number)view.get("expectedBatches")).intValue();
            }
            row.put("orgId",org.getOrgId());row.put("orgCode",org.getOrgCode());row.put("orgName",org.getOrgName());row.put("items",resultItems);
            row.put("fullScore",full);row.put("totalDeduct",total);row.put("tentativeScore",full.subtract(total));row.put("confirmedScore",confirmed);row.put("confirmedFullScore",confirmedFull);
            row.put("pendingReviews",pending);row.put("completedBatches",done);row.put("expectedBatches",expected);row.put("unconfiguredItems",unconfigured);
            row.put("scoreFrozen",sealed);row.put("status",sealed?"年度已封分":unconfigured>0?"配置未齐，暂计供参考":"年度进行中");
            if(sealed){var finalRow=saved.get(org.getOrgId());if(finalRow==null)throw new ServiceException("年度封分结果缺失");
                for(String field:List.of("fullScore","totalDeduct","tentativeScore","confirmedScore","confirmedFullScore"))if(!equalAmount(row.get(field),finalRow.get(field)))throw new ServiceException("实时明细与年度封分结果不一致，暂停展示以便核查");}
            output.add(row);
        }
        return Map.of("year",year,"scoreFrozen",sealed,"manifestSealed",manifest,"orgs",output,"businessDate",LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE)).toString(),
            "notice","暂计分＝100−当前有效扣分；未到期不预扣，待审暂按冻结初判计，复核最终结果替换。阶段检查不叠加年度得分。");
    }
    @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> item(int year,Long orgId,String code) {
        if(code==null)throw new ServiceException("请选择事项");
        var data=summary(year,orgId);for(Object org:(List<?>)data.get("orgs"))for(Object raw:(List<?>)((Map<?,?>)org).get("items")) {
            @SuppressWarnings("unchecked") var item=(Map<String,Object>)raw;if(code.equals(item.get("itemCode")))return item;
        }throw new ServiceException("事项不存在或无权查看");
    }
    private Map<String,Object> itemView(int year,JSONObject definition,Map<String,Object> calculated,List<Map<String,Object>> states,boolean configured) {
        var view=new LinkedHashMap<String,Object>();String code=definition.getString("code");
        for(String key:List.of("itemId","itemCode","itemName","fullScore","initialDeduct","effectiveDeduct","currentScore","confirmed","pendingReviews","initialComponentDetailJson","effectiveComponentDetailJson"))view.put(key,calculated.get(key));
        int completed=0,pending=0,unopened=0,awaitingFreeze=0,missing=0;var batches=new ArrayList<Map<String,Object>>();
        @SuppressWarnings("unchecked") var results=(List<Map<String,Object>>)calculated.get("taskResults");
        for(var state:results) {
            boolean cancelled=Boolean.TRUE.equals(state.get("cancelled")),stage="STAGE".equals(state.get("assessmentPhase"));boolean frozen=state.get("freezeId")!=null;
            boolean selected=truth(state.get("selected"));boolean reviewDone="COMPLETED".equals(state.get("reviewStatus"));
            boolean sampled="SEALED".equals(state.get("sampleStatus"));
            if(!cancelled&&selected&&!reviewDone)pending++;
            if(!cancelled&&!stage){if(frozen&&sampled&&(!selected||reviewDone))completed++;
                if(!frozen){if(state.get("openingDate")!=null&&instant(state.get("openingDate")).isAfter(clock.instant()))unopened++;else if("已提交".equals(state.get("latestSubStatus")))awaitingFreeze++;}
                if(frozen&&state.get("frozenSubId")==null&&!"EVENT".equals(state.get("sourceKind")))missing++;}
            String status=cancelled?"义务已撤销":stage?frozen?!sampled?"阶段待抽样":selected&&!reviewDone?"阶段待复核":"阶段已归档":"阶段待归档":!frozen?
                state.get("openingDate")!=null&&instant(state.get("openingDate")).isAfter(clock.instant())?"未开放":"已提交".equals(state.get("latestSubStatus"))?"已提交待冻结":"待填报":!sampled?"已初判待抽样":selected&&!reviewDone?"待复核":reviewDone?"复核完成":state.get("frozenSubId")==null?"已冻结缺报":"初判完成（未抽中）";
            if(frozen && state.get("frozenSubId")==null && "EVENT".equals(state.get("sourceKind")))status="已归档（无有效事件）";
            var batch=new LinkedHashMap<String,Object>();Long taskId=number(state.get("taskId"));
            batch.put("taskId",taskId);batch.put("periodLabel",QcPeriodLabels.label(String.valueOf(state.get("periodKey"))));batch.put("batch",state.get("batch"));batch.put("status",status);
            batch.put("phase",stage?"阶段检查":"年度计分批次");batch.put("normalDue",day(state.get("normalDueDate")));batch.put("finalDue",instant(state.get("finalEndAt")).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate().minusDays(1).toString());
            batch.put("submittedTime",state.get("submittedTime")==null?null:instant(state.get("submittedTime")).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDateTime().toString());
            batch.put("initialDeduct",frozen?state.get("initialDeduct"):null);batch.put("effectiveDeduct",frozen?state.getOrDefault("effectiveTaskDeduct",state.get("initialDeduct")):null);
            batch.put("countsTowardYear",!stage&&!cancelled);batch.put("deductionFacts",facts(state.get("effectiveComponentDetailJson")));
            boolean canView=false;try{scope.checkTaskAccess(tasks.selectTaskById(taskId));canView=true;}catch(ServiceException|org.apache.shiro.authz.AuthorizationException ignored){}
            batch.put("canViewMaterial",canView);batches.add(batch);
        }
        view.put("batches",batches);view.put("completedBatches",completed);view.put("expectedBatches",calculated.get("expectedScoredTasks"));
        view.put("unopenedBatches",unopened);view.put("awaitingFreeze",awaitingFreeze);view.put("missingBatches",missing);view.put("pendingReviews",pending);view.put("configured",configured);
        view.put("status",!configured?"PAUSED".equals(definition.getString("scoringStatus"))?"评分暂停":"排程待配置":Boolean.TRUE.equals(view.get("confirmed"))?"已确认":"待完成");
        view.put("deductionFacts",facts(calculated.get("effectiveComponentDetailJson")));view.put("manualRules",definition.getJSONArray("manualRules"));return view;
    }
    private int required(String code,int year,boolean stages) {
        if(year==2026) {
            var plan=new QcSchedulePlan();int count=(int)plan.batches(code).stream().filter(b->stages=="STAGE".equals(b.phase())).count();
            if(count>0||stages)return count;
            if(code.equals("BF"))return 10;if(code.equals("RB"))return 4;if(code.equals("ZGZL")||code.equals("SJXH"))return 0;
        }return 0;
    }
    private static List<Map<String,Object>> facts(Object raw) {
        var result=new ArrayList<Map<String,Object>>();if(raw==null)return result;
        var detail=JSON.parseObject(String.valueOf(raw));if(detail==null||detail.getJSONArray("facts")==null)return result;
        var labels=new HashMap<String,String>();for(Object c:detail.getJSONObject("scorePolicy").getJSONArray("components")){var component=(JSONObject)c;labels.put(component.getString("id"),component.getString("label"));}
        for(Object value:detail.getJSONArray("facts")){var fact=(JSONObject)value;if(fact.getBigDecimal("points").signum()<=0)continue;
            var row=new LinkedHashMap<String,Object>();row.put("component",labels.getOrDefault(fact.getString("componentId"),fact.getString("componentId")));row.put("reason",fact.getString("reason"));row.put("points",fact.getBigDecimal("points"));row.put("source",fact.get("namespace"));
            String operation=Objects.toString(fact.get("op"),"manual");
            if(Objects.toString(fact.get("factCode"),"").startsWith("annual_quantity_"))operation="annual_quantity";
            row.put("category",switch(operation){case "missing_submission"->"到期缺报";case "annual_quantity","attachment_count_lt","all_attachments_missing","any_attachments_missing","count_lt","row_count_lt"->"缺件或缺量";case "bool_false"->"自报不达标";case "rate"->"报送或覆盖率";case "manual"->"人工最终裁定（含认可初判）";default->"条款扣分";});result.add(row);}
        return result;
    }
    private static String day(Object value){return instant(value).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate().toString();}
    private static Instant instant(Object value) {
        if(value instanceof java.sql.Date d)return d.toLocalDate().atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant();
        if(value instanceof Date d)return d.toInstant();if(value instanceof LocalDateTime d)return d.atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant();
        if(value instanceof LocalDate d)return d.atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant();throw new ServiceException("批次日期缺失");
    }
    private static boolean truth(Object value){return Boolean.TRUE.equals(value)||value instanceof Number n&&n.intValue()!=0;}
    private static long number(Object value){if(value instanceof Number n)return n.longValue();throw new ServiceException("得分来源编号无效");}
    private static BigDecimal amount(Object value){if(value==null)return ZERO;return new BigDecimal(value.toString());}
    private static boolean equalAmount(Object a,Object b){return a!=null&&b!=null&&amount(a).compareTo(amount(b))==0;}
}
