package com.ca.report.it.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.*;
import com.ruoyi.common.config.RuoYiConfig;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;
import com.ruoyi.common.utils.file.FileUploadUtils;
import com.ruoyi.common.utils.file.MimeTypeUtils;

/** Always-on real disposal records. A check references event versions without uploading them again. */
@Service
public class QcSjxhService {
 @Autowired private QcSjxhMapper mapper;
 @Autowired private QcOrgMapper orgs;
 @Autowired private QcItemMapper items;
 @Autowired private QcAssignmentMapper assignments;
 @Autowired private QcTaskMapper tasks;
 @Autowired private QcWorkflowMapper workflows;
 @Autowired private QcSubmissionMapper submissions;
 @Autowired private QcSamplingMapper sampling;
 @Autowired private QcSampleVerdictMapper verdicts;
 @Autowired private QcScopeService scope;
 @Autowired private QcYearService years;
 @Autowired private QcRuleCatalogService catalog;
 @Autowired @org.springframework.context.annotation.Lazy private QcWorkflowService workflowService;
 @Autowired @org.springframework.context.annotation.Lazy private QcCorrectiveService corrective;
 @Autowired(required=false) private Clock clock=Clock.systemUTC();
 private static final ZoneId ZONE=QcWorkflowWindow.BUSINESS_ZONE;

 public List<QcOrg> selectableOrgs() {
  scope.checkNonReviewAccess();
  if(scope.isSystemAdmin() || scope.hasRole(QcScopeService.ROLE_LEADER))return scope.managedOrgs();
  var own=scope.currentOrg();if(own==null)return List.of();
  try{scope.checkTaskAccess(virtual(own.getOrgId()));return List.of(own);}catch(ServiceException|org.apache.shiro.authz.AuthorizationException e){return List.of();}
 }
 private QcTask virtual(Long orgId) {
  var org=orgId==null?null:orgs.selectOrgById(orgId);var item=items.selectItemByCode("SJXH");
  if(org==null || !"0".equals(org.getStatus()) || item==null || !"0".equals(item.getStatus()))throw invalid("机构或销毁事项未启用");
  var task=new QcTask();task.setOrgId(orgId);task.setItemId(item.getItemId());task.setItemCode("SJXH");task.setItemNo(item.getNo());
  task.setFormId(catalog.form("SJXH").getString("formId"));task.setAssigneeId(assignments.selectAssigneeId(orgId,item.getItemId()));return task;
 }
 private void read(Long orgId){scope.checkTaskAccess(virtual(orgId));}
 private void write(Long orgId){scope.checkTaskWriteAccess(virtual(orgId));}
 private void readEvent(Map<String,Object> event){var month=mapper.monthForEvent(n(event.get("eventId")));if(month==null)read(n(event.get("orgId")));else scope.checkTaskAccess(tasks.selectTaskById(n(month.get("taskId"))));}
 private boolean mayReadMonth(Map<String,Object> month){try{scope.checkTaskAccess(tasks.selectTaskById(n(month.get("taskId"))));return true;}catch(ServiceException|org.apache.shiro.authz.AuthorizationException e){return false;}}
 private boolean mayWriteMonth(Map<String,Object> month){try{scope.checkTaskWriteAccess(tasks.selectTaskById(n(month.get("taskId"))));return true;}catch(ServiceException|org.apache.shiro.authz.AuthorizationException e){return false;}}
 private void checkMonthWrite(Map<String,Object> month){if(month!=null)scope.checkTaskWriteAccess(tasks.selectTaskForUpdate(n(month.get("taskId"))));}
 private void gate(Long orgId){mapper.ensureOrg(orgId);if(mapper.lockOrg(orgId)==null)throw invalid("无法锁定机构销毁材料");}
 /** Assessment follows first submission; the actual disposal date is always retained separately. */
 public static int assessmentYear(LocalDate submittedOn){return submittedOn.isAfter(LocalDate.of(submittedOn.getYear(),11,10))?submittedOn.getYear()+1:submittedOn.getYear();}
 private Instant accepted(){return clock.instant().truncatedTo(ChronoUnit.SECONDS);}

 /** Called on every real SJXH upload: creates 1 independent task, immediately freezes with 0.00 initial deduct, and joins the month-end 60% sampling batch. */
 private Long bindEventAndFreezeImmediately(Long orgId,Long eventId,Long versionId,JSONObject values,Instant firstSubmitted,QcTask virtualTask) {
  LocalDate submittedOn=firstSubmitted.atZone(ZONE).toLocalDate();int year=assessmentYear(submittedOn);String businessMonth=YearMonth.from(submittedOn).toString();
  LocalDate opening=YearMonth.from(submittedOn).atDay(1),due=YearMonth.from(submittedOn).atEndOfMonth();
  if(submittedOn.getMonthValue()==11){if(submittedOn.getDayOfMonth()<=10)due=LocalDate.of(year,11,10);else opening=LocalDate.of(year-1,11,11);}
  var task=new QcTask();task.setOrgId(orgId);task.setItemId(virtualTask.getItemId());task.setFormId(catalog.form("SJXH").getString("formId"));task.setPeriodKey(year+"-SJXH-"+businessMonth.replace("-","")+"-E"+eventId);
  task.setBatch("实时销毁事件");task.setStatus("待填报");var institution=orgs.selectOrgById(orgId);Long assigned=virtualTask.getAssigneeId();
  if(assigned!=null && institution.getDeptId()!=null && assignments.selectUsersByDept(institution.getDeptId()).stream().anyMatch(u->assigned.equals(n(u.get("user_id")))))task.setAssigneeId(assigned);
  task.setDueDate(Date.from(due.atStartOfDay(ZONE).toInstant()));task.setRemindAt(Date.from(firstSubmitted));
  if(tasks.insertScheduledTask(task)!=1)throw invalid("销毁事件任务创建失败");Long taskId=task.getTaskId();
  Instant finalEnd=due.plusDays(1).atStartOfDay(ZONE).toInstant();
  var registered=new LinkedHashMap<String,Object>();registered.put("taskId",taskId);registered.put("assessmentYear",year);registered.put("orgId",orgId);registered.put("submissionMonth",businessMonth);
  registered.put("openingDate",java.sql.Date.valueOf(opening));registered.put("normalDueDate",java.sql.Date.valueOf(due));registered.put("finalEndAt",Date.from(finalEnd));registered.put("createdAt",Date.from(firstSubmitted));
  if(mapper.insertMonth(registered)!=1 || mapper.insertMonthEvent(Map.of("eventId",eventId,"taskId",taskId,"firstSubmittedAt",Date.from(firstSubmitted)))!=1)throw invalid("销毁事件任务关联失败");
  var window=new QcWorkflowTask();window.setTaskId(taskId);window.setAssessmentYear(year);window.setOpeningDate(Date.from(opening.atStartOfDay(ZONE).toInstant()));window.setNormalDueDate(task.getDueDate());window.setLateEnabled(false);window.setGraceDays(0);
  window.setSourceKind("EVENT");window.setSourceId(taskId);window.setScoringMode("BATCH");window.setAssessmentPhase("BATCH");window.setPolicyVersion("V2");window.setFullScoreSnapshot(BigDecimal.ONE);window.setInitialRuleJson(catalog.rule("SJXH","MONTHLY_LINK"));
  workflowService.registerMonthlyEvent(window);registerCheck(taskId,opening,due);

  // Immediately freeze this independent event task with 0.00 initial deduct; reviewer verifies timeliness & record quality if sampled at month-end.
  var initial=QcInitialScoring.evaluate(window.getInitialRuleJson(),BigDecimal.ONE,values,true);
  mapper.insertSnapshot(Map.of("taskId",taskId,"eventId",eventId,"versionId",versionId,"initialDetailJson",initial.detailJson()));
  var entry=JSONObject.of("eventId",eventId,"versionId",versionId,"values",values,"timelinessAssumedAtInitial",true,"firstSubmittedAt",firstSubmitted.atZone(ZONE).toOffsetDateTime().toString());
  var summary=JSONObject.of("event_count",1,"events",JSONArray.of(entry));
  var sub=new QcSubmission();sub.setTaskId(taskId);sub.setVersionNo(1);sub.setRequestKey(UUID.nameUUIDFromBytes(("sjxh-event:"+taskId+":"+eventId).getBytes(StandardCharsets.UTF_8)).toString());sub.setRequestHash(hash(summary.toJSONString()));sub.setFormVersion(3);
  sub.setFormSnapshotJson("{\"validationProfile\":\"V3\",\"fields\":[{\"key\":\"event_count\",\"label\":\"本批已关联销毁事件数\",\"type\":\"number\",\"required\":false}]}");
  sub.setRuleSnapshotJson(window.getInitialRuleJson());sub.setValuesJson(summary.toJSONString());sub.setStatus("已冻结");sub.setSubmitSource("system");sub.setSubmittedBy(ShiroUtils.getUserId());sub.setSubmittedTime(Date.from(firstSubmitted));
  mapper.insertSystemSubmission(sub);
  var prepared=new HashMap<String,Object>();prepared.put("taskId",taskId);prepared.put("subId",sub.getSubId());prepared.put("preparedAt",Date.from(firstSubmitted));
  if(mapper.prepareCheck(prepared)!=1)throw invalid("销毁事件即刻归档失败");
  var freeze=new QcTaskFreeze();freeze.setTaskId(taskId);freeze.setFrozenSubId(sub.getSubId());freeze.setFrozenAt(Date.from(firstSubmitted));
  freeze.setFreezeReason("SUBMITTED");freeze.setFormSnapshotJson(sub.getFormSnapshotJson());freeze.setRuleSnapshotJson(window.getInitialRuleJson());
  freeze.setValuesSnapshotJson(sub.getValuesJson());freeze.setInitialDeduct(initial.deductAmount());freeze.setInitialDetailJson(initial.detailJson());freeze.setProcessedAt(Date.from(firstSubmitted));
  if(workflows.insertFreeze(freeze)!=1)throw invalid("销毁事件即刻冻结失败");
  task.setStatus("已冻结");tasks.updateTaskStatus(task);
  years.beginSource(year,taskId,"FREEZE",freeze.getFreezeId());
  if(years.sourceAutomationEnabled(year))corrective.processSource(year,taskId,"FREEZE",freeze.getFreezeId());
  return taskId;
 }

 public Map<String,Object> data(Long orgId) {
  read(orgId);var result=new LinkedHashMap<String,Object>();result.put("org",orgs.selectOrgById(orgId));
  boolean canWrite=true;try{write(orgId);}catch(ServiceException|org.apache.shiro.authz.AuthorizationException e){canWrite=false;}
  result.put("canWrite",canWrite);result.put("requestKey",UUID.randomUUID().toString());result.put("formJson",catalog.form("SJXH").getJSONObject("formJson").toJSONString());
  var records=new ArrayList<Map<String,Object>>();
  for(var raw:mapper.events(orgId)) {
   long eventId=n(raw.get("eventId"));var month=mapper.monthForEvent(eventId);if(month!=null && !mayReadMonth(month))continue;
   var row=new LinkedHashMap<>(raw);row.put("values",JSON.parseObject(String.valueOf(row.remove("valuesJson"))));
   row.put("occurredOn",day(row.get("occurredOn")).toString());row.put("acceptedAt",instant(row.get("acceptedAt")).atZone(ZONE).toOffsetDateTime().toString());
   row.put("monthlyTaskId",month==null?null:month.get("taskId"));row.put("submissionMonth",month==null?null:month.get("submissionMonth"));
   row.put("firstSubmittedAt",month==null?null:instant(month.get("firstSubmittedAt")).atZone(ZONE).toOffsetDateTime().toString());
   row.put("locked",locked(raw));row.put("canEdit",canWrite && (month==null || mayWriteMonth(month)) && !locked(raw));
   row.put("attachments",attachmentViews(n(row.get("latestVersionId")),null));records.add(row);
  }
  var checks=new ArrayList<Map<String,Object>>();for(var raw:mapper.monthlyTasks(orgId)){if(!mayReadMonth(raw))continue;var row=new LinkedHashMap<>(raw);row.put("normalDueDate",day(raw.get("normalDueDate")).toString());row.put("finalEndAt",instant(raw.get("finalEndAt")).atZone(ZONE).toOffsetDateTime().toString());checks.add(row);}
  result.put("monthlyChecks",checks);result.put("records",records);result.put("businessDate",LocalDate.now(clock.withZone(ZONE)).toString());return result;
 }

 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Map<String,Object> save(Long orgId,Long eventId,String valuesJson,String requestKey,Long expectedRevision) {
  write(orgId);key(requestKey);JSONObject values;
  try{values=JSON.parseObject(valuesJson);}catch(RuntimeException e){throw invalid("请填写有效事件材料");}
  if(values==null)throw invalid("请填写有效事件材料");
  if(!Set.of("time","way","executor","supervisor","rec","material_note").containsAll(values.keySet()))throw invalid("事件包含未定义字段，请刷新表单");
  for(String field:List.of("executor","supervisor","material_note"))if(values.getString(field)!=null && values.getString(field).length()>(field.equals("material_note")?1000:100))throw invalid("执行人/监督人最多100字，说明最多1000字");
  var task=virtual(orgId);QcFormValidator.validate(catalog.form("SJXH").getJSONObject("formJson"),values,task);
  QcInitialScoring.evaluate(catalog.rule("SJXH","REALTIME_EVENT"),BigDecimal.ONE,values,true);
  LocalDate occurred;try{occurred=LocalDate.parse(values.getString("time"));}catch(RuntimeException e){throw invalid("销毁日期无效");}
  if(occurred.isAfter(LocalDate.now(clock.withZone(ZONE))) || occurred.isBefore(LocalDate.of(2000,1,1)))throw invalid("销毁日期须为已实际发生的日期");
  Instant proposed=accepted();var existingMonth=eventId==null?null:mapper.monthForEvent(eventId);
  int targetYear=existingMonth==null?assessmentYear(proposed.atZone(ZONE).toLocalDate()):nSignedInt(existingMonth.get("assessmentYear"));
  years.lockForMaterialWrite(targetYear);gate(orgId);
  write(orgId);task=virtual(orgId);
  checkMonthWrite(existingMonth);
  String hash=hash(JSONArray.of("SUBMIT",eventId,values).toJSONString());var prior=mapper.request(orgId,ShiroUtils.getUserId(),requestKey);
  if(prior!=null)return replayAuthorized(prior,hash);
  if(eventId!=null)throw invalid("销毁事件上传后已即刻冻结，不可修改或撤回；如有新事件请新增上报");
  var ids=attachmentIds(values);
  if(ids.isEmpty())throw invalid("必须上传销毁记录（表4）证明材料");
  for(long id:ids) {
   var file=mapper.lockAttachment(id);if(file==null || !orgId.equals(n(file.get("orgId"))))throw invalid("销毁证明附件不存在或不属于本机构");
   if(mapper.countAttachmentOtherEvent(id,-1L)>0)throw invalid("证明附件已属于另一事件，不能重复作为新事件");
   if(!ShiroUtils.getUserId().equals(n(file.get("uploadedBy"))))throw invalid("不能提交他人尚未关联本事件的附件");
  }
  Instant time=accepted();
  if(!YearMonth.from(time.atZone(ZONE)).equals(YearMonth.from(proposed.atZone(ZONE))))throw invalid("已跨月份，请刷新后重新提交");
  if(assessmentYear(time.atZone(ZONE).toLocalDate())!=targetYear)throw invalid("已跨年度收口，请刷新后重新提交");
  boolean late=false;
  Map<String,Object> event=new LinkedHashMap<>();event.put("orgId",orgId);event.put("occurredOn",java.sql.Date.valueOf(occurred));event.put("createdBy",ShiroUtils.getUserId());event.put("lateAfterArchive",late);
  if(mapper.insertEvent(event)!=1)throw invalid("销毁事件保存失败");eventId=n(event.get("eventId"));event.put("rowRevision",-1L);
  var version=new LinkedHashMap<String,Object>();version.put("eventId",eventId);version.put("rowRevision",0L);version.put("action","SUBMIT");version.put("valuesJson",values.toJSONString());version.put("formJson",catalog.form("SJXH").getJSONObject("formJson").toJSONString());version.put("acceptedAt",Date.from(time));version.put("actor",ShiroUtils.getUserId());
  if(mapper.insertVersion(version)!=1)throw invalid("事件版本保存失败");version.put("withdrawn",false);if(mapper.updateEvent(version)!=1)throw invalid("事件版本更新失败");
  for(long id:ids)mapper.insertVersionAttachment(n(version.get("versionId")),id);
  Long eventTaskId=bindEventAndFreezeImmediately(orgId,eventId,n(version.get("versionId")),values,time,task);
  var result=new LinkedHashMap<String,Object>();result.put("eventId",eventId);result.put("versionId",version.get("versionId"));result.put("rowRevision",version.get("rowRevision"));result.put("lateAfterArchive",late);result.put("replayed",false);
  result.put("monthlyTaskId",eventTaskId);result.put("frozen",true);
  receipt(orgId,requestKey,hash,result);return result;
 }

 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Map<String,Object> withdraw(Long orgId,Long eventId,Long expectedRevision,String requestKey) {
  write(orgId);key(requestKey);var month=eventId==null?null:mapper.monthForEvent(eventId);years.lockForMaterialWrite(month==null?assessmentYear(LocalDate.now(clock.withZone(ZONE))):nSignedInt(month.get("assessmentYear")));gate(orgId);
  write(orgId);
  checkMonthWrite(month);
  String hash=hash(JSONArray.of("WITHDRAW",eventId,expectedRevision).toJSONString());var prior=mapper.request(orgId,ShiroUtils.getUserId(),requestKey);if(prior!=null)return replayAuthorized(prior,hash);
  var event=eventId==null?null:mapper.lockEvent(eventId);if(event==null || !orgId.equals(n(event.get("orgId"))))throw invalid("事件不存在或不属于本机构");
  revision(expectedRevision,event.get("rowRevision"));if(truth(event.get("withdrawn")) || locked(event))throw invalid("该事件已撤回或检查截止归档，不能再次撤回");
  var latest=mapper.version(n(event.get("latestVersionId")));Instant time=accepted();if(locked(event,time))throw invalid("本事件已到检查截止，不能撤回原期材料");var version=new LinkedHashMap<String,Object>();version.put("eventId",eventId);version.put("rowRevision",expectedRevision+1);version.put("action","WITHDRAW");version.put("valuesJson",latest.get("valuesJson"));version.put("formJson",latest.get("formJson"));version.put("acceptedAt",Date.from(time));version.put("actor",ShiroUtils.getUserId());mapper.insertVersion(version);version.put("withdrawn",true);mapper.updateEvent(version);
  for(var file:mapper.attachments(n(event.get("latestVersionId"))))mapper.insertVersionAttachment(n(version.get("versionId")),n(file.get("attachmentId")));
  refreshMonthlyStatus(month==null?null:n(month.get("taskId")));
  var result=new LinkedHashMap<String,Object>();result.put("eventId",eventId);result.put("versionId",version.get("versionId"));result.put("rowRevision",expectedRevision+1);result.put("withdrawn",true);result.put("replayed",false);receipt(orgId,requestKey,hash,result);return result;
 }

 /** Called by the trusted scheduler after registering the EVENT workflow and while holding its year lock. */
 @Transactional(propagation=Propagation.MANDATORY)
 public void registerCheck(Long taskId,LocalDate from,LocalDate through) {
  var task=tasks.selectTaskById(taskId);var w=workflows.selectWorkflow(taskId);
  if(task==null || w==null || !"SJXH".equals(items.selectItemById(task.getItemId()).getCode()) || !"EVENT".equals(w.getSourceKind()) || !"BATCH".equals(w.getScoringMode()) || from==null || through==null || from.isAfter(through))throw invalid("销毁检查批次配置无效");
  gate(task.getOrgId());var existing=mapper.check(taskId);
  if(existing!=null){if(!from.equals(day(existing.get("coverageStart"))) || !through.equals(day(existing.get("coverageEnd"))) || !instant(existing.get("finalEndAt")).equals(w.getFinalEndAt().toInstant()))throw invalid("销毁检查已存在不同窗口");return;}
  if(mapper.monthForTask(taskId)==null){
   for(var check:mapper.checks(task.getOrgId()))if(!through.isBefore(day(check.get("coverageStart"))) && !from.isAfter(day(check.get("coverageEnd"))))throw invalid("销毁检查材料范围重叠，不能重复计分");
  }
  var row=new LinkedHashMap<String,Object>();row.put("taskId",taskId);row.put("orgId",task.getOrgId());row.put("coverageStart",java.sql.Date.valueOf(from));row.put("coverageEnd",java.sql.Date.valueOf(through));row.put("finalEndAt",w.getFinalEndAt());row.put("recordRuleJson",catalog.rule("SJXH","REALTIME_EVENT"));row.put("linkRuleJson",w.getInitialRuleJson());mapper.insertCheck(row);
 }

 /** Same transaction as freeze: collect immutable versions; no event means no invented submission. */
 @Transactional(propagation=Propagation.MANDATORY)
 public QcSubmission prepare(Long taskId) {
  var check=mapper.check(taskId);if(check==null)throw invalid("销毁检查尚未登记");gate(n(check.get("orgId")));
  check=mapper.check(taskId);if(check.get("preparedAt")!=null)return check.get("summarySubId")==null?null:submissions.selectSubmissionById(n(check.get("summarySubId")));
  if(clock.instant().isBefore(instant(check.get("finalEndAt"))))throw invalid("销毁检查未到最终截止，不能提前归档");
  var task=tasks.selectTaskForUpdate(taskId);var workflow=workflows.selectWorkflowForUpdate(taskId);if(task==null || workflow==null || !"EVENT".equals(workflow.getSourceKind()))throw invalid("销毁检查任务无效");
  if(submissions.selectLatestForUpdate(taskId)!=null)throw invalid("销毁检查已有非本通道材料，不能覆盖");
  var month=mapper.monthForTask(taskId);
  var events=month==null?mapper.currentVersionsAt(task.getOrgId(),java.sql.Date.valueOf(day(check.get("coverageStart"))),java.sql.Date.valueOf(day(check.get("coverageEnd"))),Date.from(instant(check.get("finalEndAt")))):mapper.monthVersionsAt(taskId,Date.from(instant(check.get("finalEndAt"))));
  var summary=new JSONObject();summary.put("event_count",events.size());var records=new JSONArray();
  for(var event:events) {
   Long eventId=n(event.get("eventId")),versionId=n(event.get("versionId"));var values=JSON.parseObject(String.valueOf(event.get("valuesJson")));
   var initial=QcInitialScoring.evaluate(String.valueOf(check.get("recordRuleJson")),BigDecimal.ONE,values,true);
   mapper.insertSnapshot(Map.of("taskId",taskId,"eventId",eventId,"versionId",versionId,"initialDetailJson",initial.detailJson()));
   var entry=JSONObject.of("eventId",eventId,"versionId",versionId,"values",values,"timelinessAssumedAtInitial",true);
   if(event.get("firstSubmittedAt")!=null)entry.put("firstSubmittedAt",instant(event.get("firstSubmittedAt")).atZone(ZONE).toOffsetDateTime().toString());records.add(entry);
  }
  summary.put("events",records);QcSubmission sub=null;
  if(!events.isEmpty()) {
   sub=new QcSubmission();sub.setTaskId(taskId);sub.setVersionNo(1);sub.setRequestKey(UUID.nameUUIDFromBytes(("sjxh-check:"+taskId).getBytes(StandardCharsets.UTF_8)).toString());sub.setRequestHash(hash(summary.toJSONString()));sub.setFormVersion(3);
   sub.setFormSnapshotJson("{\"validationProfile\":\"V3\",\"fields\":[{\"key\":\"event_count\",\"label\":\"本批已关联销毁事件数\",\"type\":\"number\",\"required\":false}]}");
   sub.setRuleSnapshotJson(workflow.getInitialRuleJson());sub.setValuesJson(summary.toJSONString());sub.setStatus("已提交");sub.setSubmitSource("system");sub.setSubmittedBy(0L);sub.setSubmittedTime(Date.from(instant(check.get("finalEndAt")).minusSeconds(1)));mapper.insertSystemSubmission(sub);
   task.setStatus("已提交");tasks.updateTaskStatus(task);
  }
  var saved=new HashMap<String,Object>();saved.put("taskId",taskId);saved.put("subId",sub==null?null:sub.getSubId());saved.put("preparedAt",Date.from(clock.instant()));if(mapper.prepareCheck(saved)!=1)throw invalid("销毁检查归档冲突");return sub;
 }
 public QcInitialScoring.Result initial(Long taskId) {
  var check=mapper.check(taskId);if(check==null || check.get("preparedAt")==null)throw invalid("销毁检查尚未归档");
  var facts=new JSONArray();
  for(var row:mapper.snapshot(taskId))for(Object raw:JSON.parseObject(String.valueOf(row.get("initialDetailJson"))).getJSONArray("facts")) {
   var fact=JSON.parseObject(((JSONObject)raw).toJSONString());fact.put("factCode","event:"+row.get("eventId")+":"+fact.getString("factCode"));facts.add(fact);
  }
  if(facts.isEmpty())return QcInitialScoring.evaluate(String.valueOf(check.get("linkRuleJson")),BigDecimal.ONE,null,false);
  var result=QcScoreComponents.normalizeDecision(String.valueOf(check.get("recordRuleJson")),BigDecimal.ONE,facts);var detail=JSON.parseObject(result.detailJson());detail.put("basis","event_initial");return new QcInitialScoring.Result(result.deductAmount(),detail.toJSONString());
 }

 public List<Map<String,Object>> material(Long taskId) {
  return material(taskId,null);
 }
 public List<Map<String,Object>> material(Long taskId,Long currentReviewTaskId) {
  checkRead(taskId,currentReviewTaskId);var check=mapper.check(taskId);var source=mapper.snapshot(taskId);
  if(check.get("preparedAt")==null && mapper.monthForTask(taskId)!=null)source=mapper.monthVersionsAt(taskId,Date.from(accepted().plusSeconds(1)));
  var result=new ArrayList<Map<String,Object>>();for(var raw:source) {
   var row=new LinkedHashMap<String,Object>();row.put("eventId",raw.get("eventId"));row.put("versionId",raw.get("versionId"));row.put("values",JSON.parseObject(String.valueOf(raw.get("valuesJson"))));
   row.put("acceptedAt",instant(raw.get("acceptedAt")).atZone(ZONE).toOffsetDateTime().toString());
   var month=mapper.monthForEvent(n(raw.get("eventId")));row.put("firstSubmittedAt",month==null?row.get("acceptedAt"):instant(month.get("firstSubmittedAt")).atZone(ZONE).toOffsetDateTime().toString());
   row.put("initialDetail",raw.get("initialDetailJson")==null?JSON.parseObject(QcInitialScoring.evaluate(String.valueOf(check.get("recordRuleJson")),BigDecimal.ONE,(JSONObject)row.get("values"),true).detailJson()):JSON.parseObject(String.valueOf(raw.get("initialDetailJson"))));row.put("formJson",mapper.version(n(raw.get("versionId"))).get("formJson"));row.put("attachments",attachmentViews(n(raw.get("versionId")),check.get("preparedAt")==null?null:taskId,currentReviewTaskId));result.add(row);
  }return result;
 }
 public List<Map<String,Object>> history(Long eventId) {
  var event=eventId==null?null:mapper.selectEvent(eventId);if(event==null)throw invalid("事件不存在");readEvent(event);
  var result=new ArrayList<Map<String,Object>>();for(var raw:mapper.versions(eventId)) {
   var row=new LinkedHashMap<String,Object>();row.put("versionId",raw.get("versionId"));row.put("eventId",eventId);row.put("revision",raw.get("rowRevision"));
   row.put("action",raw.get("action"));row.put("values",JSON.parseObject(String.valueOf(raw.get("valuesJson"))));row.put("acceptedAt",instant(raw.get("acceptedAt")).atZone(ZONE).toOffsetDateTime().toString());row.put("attachments",attachmentViews(n(raw.get("versionId")),null));result.add(row);
  }return result;
 }
 private void checkRead(Long taskId,Long currentReviewTaskId) {
  if(mapper.check(taskId)==null)throw invalid("销毁检查不存在");
  if(scope.isReviewer()){
   scope.checkReviewRole();
   if(currentReviewTaskId==null){if(mapper.reviewerCanRead(taskId,ShiroUtils.getUserId())<1)throw forbidden();}
   else {
    var review=sampling.selectReviewTask(currentReviewTaskId);var current=review==null?null:verdicts.selectFreezeById(review.getFreezeId());
    if(review==null || current==null || !ShiroUtils.getUserId().equals(review.getReviewerId()) || mapper.reviewerCanRead(current.getTaskId(),ShiroUtils.getUserId())<1)throw forbidden();
    if(!current.getTaskId().equals(taskId)) {
     var target=tasks.selectTaskById(taskId);var own=tasks.selectTaskById(current.getTaskId());var from=workflows.selectWorkflow(taskId);var to=workflows.selectWorkflow(current.getTaskId());
     if(target==null || own==null || from==null || to==null || workflows.selectFreeze(taskId)==null || !own.getOrgId().equals(target.getOrgId()) || !own.getItemId().equals(target.getItemId()) || !from.getFinalEndAt().before(to.getFinalEndAt()))throw forbidden();
    }
   }
  }
  else scope.checkTaskAccess(tasks.selectTaskById(taskId));
 }
 private static org.apache.shiro.authz.UnauthorizedException forbidden(){return new org.apache.shiro.authz.UnauthorizedException("仅可访问本人复核任务及同机构同事项的此前冻结记录");}
 private List<Map<String,Object>> attachmentViews(Long versionId,Long taskId) {
  return attachmentViews(versionId,taskId,null);
 }
 private List<Map<String,Object>> attachmentViews(Long versionId,Long taskId,Long reviewId) {
  var result=new ArrayList<Map<String,Object>>();for(var raw:mapper.attachments(versionId)) {
   var row=new LinkedHashMap<>(raw);row.put("url","/qc/sjxh/attachment/"+versionId+"/"+row.get("attachmentId")+(taskId==null?"":"?taskId="+taskId+(reviewId==null?"":"&reviewTaskId="+reviewId)));result.add(row);
  }return result;
 }
 public Map<String,Object> upload(Long orgId,MultipartFile file)throws Exception {
  write(orgId);if(file==null || file.isEmpty())throw invalid("请选择非空销毁证明文件");
  String path;try{path=com.ruoyi.common.utils.file.QcPrivateFiles.upload(file,MimeTypeUtils.DEFAULT_ALLOWED_EXTENSION);}catch(Exception e){throw invalid("证明上传失败，请检查文件格式、文件名和大小");}
  var row=new LinkedHashMap<String,Object>();row.put("orgId",orgId);row.put("uploadedBy",ShiroUtils.getUserId());row.put("fileName",file.getOriginalFilename());row.put("filePath",path);row.put("fileSize",file.getSize());
  try(var stream=file.getInputStream()){row.put("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes())));}row.put("createdAt",Date.from(accepted()));
  try{if(mapper.insertAttachment(row)!=1)throw invalid("证明记录保存失败");}catch(RuntimeException e){Files.deleteIfExists(resolvePath(path));throw e;}
  return Map.of("attachmentId",row.get("attachmentId"),"fileName",row.get("fileName"));
 }
 public Map<String,Object> resolveAttachment(Long versionId,Long attachmentId,Long taskId) {
  return resolveAttachment(versionId,attachmentId,taskId,null);
 }
 public Map<String,Object> resolveAttachment(Long versionId,Long attachmentId,Long taskId,Long reviewId) {
  var version=versionId==null?null:mapper.version(versionId);if(version==null)throw invalid("事件材料版本不存在");
  if(taskId!=null){checkRead(taskId,reviewId);if(mapper.versionBelongsToCheck(taskId,versionId)<1)throw invalid("事件不属于本次检查快照");}
  else {var event=mapper.selectEvent(n(version.get("eventId")));if(event==null)throw invalid("事件不存在");readEvent(event);}
  if(mapper.attachments(versionId).stream().noneMatch(a->attachmentId.equals(n(a.get("attachmentId")))))throw invalid("附件不属于所选事件版本");
  var raw=mapper.attachment(attachmentId);if(raw==null)throw invalid("证明附件不存在");var row=new LinkedHashMap<>(raw);row.put("absolutePath",resolvePath(String.valueOf(row.get("filePath"))).toString());return row;
 }
 private static Path resolvePath(String path) {
  return Path.of(com.ruoyi.common.utils.file.QcPrivateFiles.resolve(path));
 }
 private void refreshMonthlyStatus(Long taskId){if(taskId==null)return;var task=tasks.selectTaskForUpdate(taskId);if(task==null || workflows.selectFreeze(taskId)!=null)throw invalid("月检查任务已冻结或不存在");task.setStatus(mapper.monthVersionsAt(taskId,Date.from(accepted().plusSeconds(1))).isEmpty()?"待填报":"已提交");if(tasks.updateTaskStatus(task)!=1)throw invalid("月检查状态更新失败");}
 private static List<Long> attachmentIds(JSONObject values){var ids=new ArrayList<Long>();var raw=values.getJSONArray("rec");if(raw!=null)for(Object id:raw){long value=n(id);if(ids.contains(value))throw invalid("证明附件不能重复");ids.add(value);}return ids;}
 private void receipt(Long orgId,String key,String hash,Map<String,Object> result){var row=new LinkedHashMap<String,Object>();row.put("orgId",orgId);row.put("actor",ShiroUtils.getUserId());row.put("requestKey",key);row.put("requestHash",hash);row.put("resultJson",JSON.toJSONString(result));if(mapper.insertRequest(row)!=1)throw invalid("事件提交凭据保存失败");}
 private static Map<String,Object> replay(Map<String,Object> row,String hash){if(!hash.equals(row.get("requestHash")))throw invalid("提交标识已用于不同事件内容，请刷新");var result=new LinkedHashMap<String,Object>(JSON.parseObject(String.valueOf(row.get("resultJson"))));result.put("replayed",true);return result;}
 private Map<String,Object> replayAuthorized(Map<String,Object> row,String hash){var result=replay(row,hash);var event=mapper.selectEvent(n(result.get("eventId")));if(event==null)throw invalid("事件不存在");readEvent(event);return result;}
 private static String hash(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 private static void key(String key){if(key==null || !key.matches("[A-Za-z0-9_-]{16,64}"))throw invalid("提交标识无效");}
 private boolean locked(Map<String,Object> event){
  return locked(event,clock.instant());
 }
 private boolean locked(Map<String,Object> event,Instant time){
  if(mapper.lockedVersion(n(event.get("eventId")))>0)return true;
  var month=mapper.monthForEvent(n(event.get("eventId")));if(month!=null)return !time.isBefore(instant(month.get("finalEndAt")));
  if(truth(event.get("lateAfterArchive")))return false;
  return endedRange(n(event.get("orgId")),day(event.get("occurredOn")),time);
 }
 private boolean endedRange(Long orgId,LocalDate occurred,Instant time){for(var check:mapper.checks(orgId))if(!time.isBefore(instant(check.get("finalEndAt"))) && !occurred.isBefore(day(check.get("coverageStart"))) && !occurred.isAfter(day(check.get("coverageEnd"))))return true;return false;}
 private static void revision(Long expected,Object actual){if(expected==null || expected<0 || expected.longValue()!=nSigned(actual))throw invalid("事件版本已变化，请刷新后重试");}
 private static Long n(Object raw){long value=nSigned(raw);if(value<=0)throw invalid("事件或附件编号无效");return value;}
 private static long nSigned(Object raw){try{return new BigDecimal(String.valueOf(raw)).longValueExact();}catch(RuntimeException e){throw invalid("事件或附件编号无效");}}
 private static int nSignedInt(Object raw){try{return new BigDecimal(String.valueOf(raw)).intValueExact();}catch(RuntimeException e){throw invalid("销毁考核年度无效");}}
 private static boolean truth(Object raw){return Boolean.TRUE.equals(raw) || raw instanceof Number n&&n.intValue()==1;}
 private static LocalDate day(Object raw){if(raw instanceof LocalDate d)return d;if(raw instanceof java.sql.Date d)return d.toLocalDate();return instant(raw).atZone(ZONE).toLocalDate();}
 private static Instant instant(Object raw){if(raw instanceof Instant t)return t;if(raw instanceof Date d)return Instant.ofEpochMilli(d.getTime());if(raw instanceof LocalDateTime d)return d.atZone(ZONE).toInstant();throw invalid("销毁记录时间格式无效");}
 private static ServiceException invalid(String message){return new ServiceException("数据销毁："+message);}
}
