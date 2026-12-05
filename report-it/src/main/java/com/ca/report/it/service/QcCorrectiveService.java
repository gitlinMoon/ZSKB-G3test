package com.ca.report.it.service;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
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

/** Source facts become real 30-day tasks, retaining source/result/material identities and audit history. */
@Service
public class QcCorrectiveService {
 private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(QcCorrectiveService.class);
 @Autowired private QcCorrectiveMapper corrective;
 @Autowired private QcCorrectiveFactsService facts;
 @Autowired private QcYearService years;
 @Autowired private QcYearMapper yearMapper;
 @Autowired private QcWorkflowMapper workflows;
 @Autowired private QcWorkflowService workflowService;
 @Autowired private QcTaskMapper tasks;
 @Autowired private QcItemMapper items;
 @Autowired private QcOrgMapper orgs;
 @Autowired private QcAssignmentMapper assignments;
 @Autowired private QcRuleCatalogService catalog;
 @Autowired private QcScopeService scope;
 @Autowired private PlatformTransactionManager transactions;
 @Autowired(required=false) private Clock clock=Clock.systemUTC();

 /** Called from the freeze/current-verdict RC transaction, after its immutable evidence is saved. */
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Map<String,Object> processSource(int year,Long sourceTaskId,String kind,Long versionId) {
  years.lockForMaterialWrite(year);
  var window=workflows.selectWorkflow(sourceTaskId);
  if(window==null||!Objects.equals(window.getAssessmentYear(),year))throw invalid("源任务年度不符");
  if("ZGZL".equals(window.getSourceKind()))return Map.of("processed",false,"reason","整改任务不递归生成整改");
  if(!years.hasDynamicPlan(year))return Map.of("processed",false,"reason","年度动态来源尚未声明启用");
  Long eventId=years.beginSource(year,sourceTaskId,kind,versionId);
  if(eventId==null)return Map.of("processed",false,"reason","来源不参与整改");
  var event=yearMapper.selectSourceEvent(eventId);
  if("RESOLVED".equals(event.get("status")))return Map.of("processed",false,"eventId",eventId,"replayed",true);
  var projected=facts.facts(sourceTaskId,kind,versionId);var sourceTask=tasks.selectTaskById(sourceTaskId);
  var zgzl=items.selectItemByCode("ZGZL");if(zgzl==null||!"0".equals(zgzl.getStatus()))throw invalid("整改事项未启用");
  var effective=new ArrayList<Long>();Set<String> identities=new HashSet<>();
  for(var detail:projected) {
   String issueKey=detail.getString("issueKey");if(!identities.add(issueKey))throw invalid("来源事实身份重复");
   var existing=yearMapper.selectObligationByKey(sourceTask.getOrgId(),sourceTask.getItemId(),issueKey);
   Long obligation;
   if(existing!=null && !Objects.equals(n(existing.get("sourceTaskId")),sourceTaskId)) {
    obligation=n(existing.get("obligationId"));years.inheritSourceObligation(eventId,obligation);
   }else obligation=years.recordObligation(eventId,issueKey,zgzl.getItemId(),detail.toJSONString());
   effective.add(obligation);
   var saved=yearMapper.selectObligation(obligation);
   if("ACTIVE".equals(saved.get("status")) && saved.get("taskId")==null)createTask(obligation);
  }
  // A new final component verdict replaces all old component problems in that exact task/record scope.
  if("VERDICT".equals(kind)) {
   var recordScope=new HashSet<Long>();for(var row:corrective.selectRecordScope(sourceTaskId))recordScope.add(n(row.get("recordId")));
   for(var old:corrective.selectSourceObligations(sourceTaskId,window.getCollectionTaskId())) {
    if("CANCELLED".equals(old.get("status")) || identities.contains(old.get("issueKey")))continue;
    var oldDetail=JSON.parseObject(String.valueOf(old.get("detailsJson")));
    if(oldDetail==null || oldDetail.getIntValue("processorVersion")!=QcCorrectiveFactsService.PROCESSOR_VERSION)throw invalid("现有整改义务缺少可核验的分项来源，不能静默撤销");
    boolean inScope=Objects.equals(n(old.get("sourceTaskId")),sourceTaskId)
      || ("RECORD_COMPONENT".equals(oldDetail.getString("identityKind")) && recordScope.contains(oldDetail.getLong("recordId")));
    if(inScope)years.cancelFactObligation(eventId,n(old.get("obligationId")),"当前有效复核已将该具体分项问题更正为零，保留材料和全部历史");
   }
  }
  years.resolveSource(eventId,effective,projected.isEmpty()?"已核对真实来源，无有效整改分项；原有误判义务已按当前裁定处理":"已登记具体分项问题，当前义务或继承引用均可追溯");
  return Map.of("processed",true,"eventId",eventId,"obligationIds",effective,"factCount",projected.size());
 }

 /** Trusted worker API. Each source/issuance transaction is independent; failures retain a pending seal blocker. */
 public Map<String,Integer> runReady(int limit) {
  if(limit<1||limit>1000)throw invalid("整改批量大小须为1至1000");
  int processed=0,issued=0,created=0,failed=0;
  var tx=new TransactionTemplate(transactions);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
  for(int year:corrective.selectSourceYears(100)) {
   if(!years.hasDynamicPlan(year))continue;
   for(var pending:years.pendingDynamicSources(year)) {
    if(processed+failed>=limit)break;
    try {
     tx.executeWithoutResult(status->{
      if(Boolean.TRUE.equals(pending.get("superseded")))years.resolveSource(n(pending.get("eventId")),List.of(),"旧裁定已由真实有效新版本替代，不新增义务");
      else processSource(year,n(pending.get("sourceTaskId")),String.valueOf(pending.get("sourceKind")),n(pending.get("versionId")));
     });processed++;
    }catch(RuntimeException e){failed++;LOG.error("整改来源处理失败，保留待处理状态 year={} task={} kind={} version={}",year,pending.get("sourceTaskId"),pending.get("sourceKind"),pending.get("versionId"),e);}
   }
  }
  for(Long obligation:corrective.selectDeferredReady(today().getYear(),limit)) {
   try {tx.executeWithoutResult(status->{years.activateDeferredObligation(obligation);createTask(obligation);});issued++;}
   catch(RuntimeException e){failed++;LOG.error("跨年整改下发失败，保留原义务 obligation={}",obligation,e);}
  }
  for(Long obligation:corrective.selectUnboundActive(limit)) {
   try {tx.executeWithoutResult(status->createTask(obligation));created++;}
   catch(RuntimeException e){failed++;LOG.error("整改任务生成失败，保留来源义务 obligation={}",obligation,e);}
  }
  return Map.of("sourcesProcessed",processed,"deferredIssued",issued,"tasksRecovered",created,"failed",failed);
 }

 /** Registration is only for a real existing active obligation, with the original date and annual fence. */
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Long createTask(Long obligationId) {
  var hint=yearMapper.selectObligation(obligationId);if(hint==null)throw invalid("整改义务不存在");
  int year=n(hint.get("targetYear")).intValue();years.lockForDynamicRegistration(year,obligationId);
  var obligation=yearMapper.selectObligation(obligationId);
  if(obligation.get("taskId")!=null)return n(obligation.get("taskId"));
  if(!"ACTIVE".equals(obligation.get("status")))throw invalid("整改义务尚未正式下发或已撤销");
  var item=items.selectItemById(n(obligation.get("targetItemId")));var org=orgs.selectOrgById(n(obligation.get("orgId")));
  if(item==null||!"ZGZL".equals(item.getCode())||!"0".equals(item.getStatus())||org==null||!"0".equals(org.getStatus()))throw invalid("整改机构或事项不可用");
  LocalDate due=day(obligation.get("dueDate")),issued=day(obligation.get("issuedAt"));
  if(!due.equals(issued.plusDays(30)))throw invalid("整改义务必须是正式下发后30自然日");
  var task=new QcTask();task.setOrgId(org.getOrgId());task.setItemId(item.getItemId());task.setFormId(catalog.form("ZGZL").getString("formId"));
  task.setPeriodKey(year+"-ZGZL-"+obligationId);task.setBatch("动态整改");task.setDueDate(date(due));task.setRemindAt(date(due.minusDays(3)));task.setStatus("待填报");
  Long assignee=assignments.selectAssigneeId(org.getOrgId(),item.getItemId());
  boolean valid=assignee!=null&&org.getDeptId()!=null&&assignments.selectUsersByDept(org.getDeptId()).stream().anyMatch(row->Objects.equals(n(row.get("user_id")),assignee));
  task.setAssigneeId(valid?assignee:null);
  if(corrective.insertTask(task)!=1||task.getTaskId()==null)throw invalid("整改任务保存失败");
  var w=new QcWorkflowTask();w.setTaskId(task.getTaskId());w.setAssessmentYear(year);w.setOpeningDate(date(issued));w.setNormalDueDate(date(due));w.setGraceDays(0);w.setLateEnabled(false);
  w.setSourceKind("ZGZL");w.setSourceId(obligationId);w.setScoringMode("BATCH");w.setAssessmentPhase("BATCH");w.setFullScoreSnapshot(item.getScore());w.setInitialRuleJson(catalog.rule("ZGZL","DEFAULT"));
  workflowService.registerDynamic(w);
  var reminder=new HashMap<String,Object>();reminder.put("obligationId",obligationId);reminder.put("taskId",task.getTaskId());reminder.put("remindDate",date(due.minusDays(3)));reminder.put("createdAt",Date.from(clock.instant()));
  if(corrective.insertReminder(reminder)!=1)throw invalid("整改到期提醒保存失败");
  return task.getTaskId();
 }

 public Map<String,Object> detailForTask(Long taskId){scope.checkTaskAccess(tasks.selectTaskById(taskId));return taskContext(taskId);}
 /** Internal material context. Caller must already have authorized its task or assigned-review scope. */
 public Map<String,Object> taskContext(Long taskId) {
  var row=corrective.selectDynamicTaskDetail(taskId);if(row==null)return Map.of();
  var detail=JSON.parseObject(String.valueOf(row.get("detailsJson")));var result=new LinkedHashMap<String,Object>();
  result.put("obligationId",row.get("obligationId"));result.put("sourceTaskId",row.get("sourceTaskId"));result.put("sourceItemCode",row.get("sourceItemCode"));result.put("sourceItemName",row.get("sourceItemName"));
  result.put("problem",detail.getString("problem"));result.put("source",row.get("sourceItemName")+" / "+com.ca.report.it.util.QcPeriodLabels.label(String.valueOf(row.get("sourcePeriod"))));
  result.put("issuedOn",day(row.get("issuedAt")).toString());result.put("due",day(row.get("dueDate")).toString());result.put("status",row.get("status"));result.put("details",detail);return result;
 }
 public List<Map<String,Object>> reminders() {
  scope.checkNonReviewAccess();var query=new HashMap<String,Object>();query.put("today",date(today()));
  if(!scope.isSystemAdmin()) {if(scope.hasRole(QcScopeService.ROLE_LEADER))query.put("managedOrgIds",scope.managedOrgIds());else {var org=scope.currentOrg();query.put("orgId",org==null?-1L:org.getOrgId());query.put("assigneeId",scope.hasRole(QcScopeService.ROLE_FILLER)?com.ruoyi.common.utils.ShiroUtils.getUserId():-1L);}}
  var result=new ArrayList<Map<String,Object>>();for(var raw:corrective.selectReminders(query)) {var row=new LinkedHashMap<>(raw);row.put("remindDate",day(row.get("remindDate")).toString());row.put("dueDate",day(row.get("dueDate")).toString());row.put("problem",JSON.parseObject(String.valueOf(row.remove("detailsJson"))).getString("problem"));result.add(row);}return result;
 }
 public List<Map<String,Object>> obligations(int year) {
  scope.checkNonReviewAccess();if(year<2000||year>9999)throw invalid("请选择有效年度");
  var query=new HashMap<String,Object>();query.put("year",year);
  if(!scope.isSystemAdmin()) {if(scope.hasRole(QcScopeService.ROLE_LEADER))query.put("managedOrgIds",scope.managedOrgIds());else {var org=scope.currentOrg();query.put("orgId",org==null?-1L:org.getOrgId());query.put("assigneeId",scope.hasRole(QcScopeService.ROLE_FILLER)?com.ruoyi.common.utils.ShiroUtils.getUserId():-1L);}}
  var rows=new ArrayList<Map<String,Object>>();for(var raw:corrective.selectObligationList(query)) {
   var row=new LinkedHashMap<>(raw);var detail=JSON.parseObject(String.valueOf(row.remove("detailsJson")));row.put("problem",detail.getString("problem"));
   for(String key:List.of("taskId","taskStatus","assigneeId","assigneeName"))row.putIfAbsent(key,null);
   row.put("dueDate",day(row.get("dueDate")).toString());row.put("issuedDate",row.get("issuedAt")==null?"次年正式下发后起算":day(row.get("issuedAt")).toString());row.remove("issuedAt");
   row.put("statusLabel",switch(Objects.toString(row.get("obligationStatus"),"")){case "ACTIVE"->"已下发";case "DEFERRED"->"待下年下发";case "CANCELLED"->"已撤销";default->"待核对";});rows.add(row);
  }return rows;
 }
 private LocalDate today(){return LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE));}
 private static Date date(LocalDate day){return Date.from(day.atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant());}
 private static LocalDate day(Object raw){if(raw instanceof java.sql.Date d)return d.toLocalDate();if(raw instanceof Date d)return d.toInstant().atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();if(raw instanceof LocalDate d)return d;if(raw instanceof LocalDateTime d)return d.toLocalDate();throw invalid("来源日期格式不完整");}
 private static Long n(Object value){if(!(value instanceof Number n))throw invalid("来源编号无效");return n.longValue();}
 private static ServiceException invalid(String message){return new ServiceException("自动整改："+message);}
}
