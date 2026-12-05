package com.ca.report.it.service;

import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;

/** Dormant candidate, not an approved RB policy. Only trusted activation may supply resolved Policy. */
@Service
public class QcRbService {
 public enum ZeroPolicy { UNDECIDED,ZERO_RATE }
 public enum MissingMajorPolicy { UNDECIDED,NO_INVENTED,FULL }
 public record Policy(ZeroPolicy zero,MissingMajorPolicy missingMajor) {
  public static Policy undecided(){return new Policy(ZeroPolicy.UNDECIDED,MissingMajorPolicy.UNDECIDED);}
 }
 @Autowired private QcRbMapper mapper;
 @Autowired private QcTaskMapper tasks;
 @Autowired private QcItemMapper items;
 @Autowired private QcWorkflowMapper workflows;
 @Autowired private QcSubmissionMapper submissions;
 @Autowired private QcYearService years;
 @Autowired private QcScopeService scope;
 @Autowired private QcYearMapper yearMapper;
 @Autowired(required=false) private Clock clock=Clock.systemUTC();

 public Map<String,Object> baseline(Long taskId) {
  var task=task(taskId);scope.checkTaskAccess(task);var raw=mapper.baseline(taskId);if(raw==null)return null;
  var result=new LinkedHashMap<>(raw);result.put("updatedAt",instant(raw.get("updatedAt")).atZone(QcWorkflowWindow.BUSINESS_ZONE).toOffsetDateTime().toString());return result;
 }
 public List<Map<String,Object>> history(Long taskId){scope.checkTaskAccess(task(taskId));var result=new ArrayList<Map<String,Object>>();for(var raw:mapper.history(taskId)){var row=new LinkedHashMap<>(raw);row.put("beforeExpected",raw.get("beforeExpected"));row.put("acceptedAt",instant(raw.get("acceptedAt")).atZone(QcWorkflowWindow.BUSINESS_ZONE).toOffsetDateTime().toString());result.add(row);}return result;}
 /** Candidate input screen: lists existing authorized tasks only; never creates or enables an RB workflow. */
 public Map<String,Object> page(Long selectedTaskId) {
  scope.checkNonReviewAccess();var query=new QcTask();query.setItemCode("RB");
  if(!scope.isSystemAdmin()) {
   if(scope.hasRole(QcScopeService.ROLE_LEADER))query.getParams().put("managedOrgIds",scope.managedOrgIds());
   else {var own=scope.currentOrg();query.setOrgId(own==null?-1L:own.getOrgId());query.setAssigneeId(ShiroUtils.getUserId());if(!scope.hasRole(QcScopeService.ROLE_FILLER))query.setOrgId(-1L);}
  }
  var rows=new ArrayList<Map<String,Object>>();for(var task:tasks.selectTaskList(query)) {
   scope.checkTaskAccess(task);var baseline=mapper.baseline(task.getTaskId());var row=new LinkedHashMap<String,Object>();
   row.put("taskId",task.getTaskId());row.put("orgName",task.getOrgName());row.put("periodLabel",task.getPeriodLabel());row.put("batch",task.getBatch());row.put("status",task.getStatus());row.put("dueDate",day(task.getDueDate()).toString());row.put("expectedReports",baseline==null?null:baseline.get("expectedReports"));rows.add(row);
  }
  if(selectedTaskId==null && !rows.isEmpty())selectedTaskId=number(rows.get(0).get("taskId"));
  var result=new LinkedHashMap<String,Object>();result.put("tasks",rows);result.put("selected",null);result.put("baseline",null);result.put("history",List.of());result.put("canEdit",false);result.put("unavailableReason","");
  result.put("businessDate",LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE)).toString());
  if(selectedTaskId!=null) {
   var selected=task(selectedTaskId);scope.checkTaskAccess(selected);
   if(rows.stream().noneMatch(row->Objects.equals(row.get("taskId"),selected.getTaskId())))throw invalid("该任务不在当前授权列表中");
   result.put("selected",selected);result.put("baseline",baseline(selectedTaskId));result.put("history",history(selectedTaskId));
   String reason="";
   try{leader(selected);}catch(ServiceException e){reason="应报基数仅由绑定本机构的负责人维护，当前账号只读";}
   var state=yearMapper.selectYear(year(selected));var workflow=workflows.selectWorkflow(selectedTaskId);var latest=submissions.selectSubmissionByTaskId(selectedTaskId);
   Instant end=workflow==null?QcWorkflowWindow.of(null,day(selected.getDueDate()),false,0).getFinalEndExclusive():workflow.getFinalEndAt().toInstant();
   if(reason.isEmpty() && (state!=null && state.get("scoreFrozenAt")!=null || workflows.selectFreeze(selectedTaskId)!=null || !clock.instant().isBefore(end)))reason="本任务已截止或冻结，应报基数不能再改";
   if(reason.isEmpty() && (latest!=null && !"已撤回".equals(latest.getStatus()) || !"待填报".equals(selected.getStatus())))reason="当前材料已提交，窗口内需先协同撤回材料，再核对应报基数";
   result.put("canEdit",reason.isEmpty());result.put("unavailableReason",reason);
  }return result;
 }

 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Map<String,Object> saveExpected(Long taskId,int expectedReports,Long expectedRevision,String reason) {
  var hint=task(taskId);leader(hint);count(expectedReports,"本批应报数");
  if(expectedRevision==null || expectedRevision<0 || reason==null || reason.isBlank() || reason.length()>1000)throw invalid("请提供基数版本和变更原因（最多1000字）");
  years.lockForMaterialWrite(year(hint));var task=tasks.selectTaskForUpdate(taskId);leader(task);
  var workflow=workflows.selectWorkflowForUpdate(taskId);var latest=submissions.selectLatestForUpdate(taskId);
  if(workflows.selectFreezeForUpdate(taskId)!=null || latest!=null && !"已撤回".equals(latest.getStatus()))throw invalid("当前材料已提交或冻结，不能改变基数；窗口内可先协同撤回材料再核对");
  Instant accepted=clock.instant().truncatedTo(ChronoUnit.SECONDS);
  Instant end=workflow==null?QcWorkflowWindow.of(null,day(task.getDueDate()),false,0).getFinalEndExclusive():workflow.getFinalEndAt().toInstant();
  if(!accepted.isBefore(end))throw invalid("已到最终截止，不能修改应报基数");
  if(!"待填报".equals(task.getStatus()))throw invalid("仅未交或已撤回的待填报任务可调整应报基数");
  var before=mapper.lockBaseline(taskId);long revision=before==null?0:number(before.get("rowRevision"));if(expectedRevision!=revision)throw invalid("应报基数已变化，请刷新后核对");
  var row=new LinkedHashMap<String,Object>();row.put("taskId",taskId);row.put("expectedReports",expectedReports);row.put("previousRevision",revision);row.put("rowRevision",revision+1);row.put("beforeExpected",before==null?null:before.get("expectedReports"));row.put("actor",ShiroUtils.getUserId());row.put("acceptedAt",Date.from(accepted));row.put("reason",reason.trim());
  if((before==null?mapper.insertBaseline(row):mapper.updateBaseline(row))!=1 || mapper.insertAudit(row)!=1)throw invalid("应报基数保存冲突，请刷新后重试");
  if(tasks.updateTaskStatus(task)!=1)throw invalid("任务版本更新冲突，请刷新后重试");
  return Map.of("taskId",taskId,"expectedReports",expectedReports,"rowRevision",revision+1,"taskRowRevision",task.getRowRevision()+1,"scoringEnabled",false,"notice","仅保存候选应报基数，不启用暂停的RB评分");
 }

 /** Trusted submit integration only. It never overwrites caller input or silently changes old submissions. */
 public JSONObject normalize(Long taskId,JSONObject original) {
  task(taskId);var baseline=requiredBaseline(taskId);if(original==null)throw invalid("请提供真实本批报送情况");
  var result=JSON.parseObject(original.toJSONString());int expected=count(baseline.get("expectedReports"),"负责人应报基数");long revision=number(baseline.get("rowRevision"));
  if(result.containsKey("expected_reports") && count(result.get("expected_reports"),"应报数")!=expected)throw invalid("本批应报数与负责人基数不一致，请先核对");
  if(result.containsKey("rbBaselineRevision") && number(result.get("rbBaselineRevision"))!=revision)throw invalid("负责人应报基数已更新，请重新核对本批材料");
  int ontime=count(result.get("ontime_reports"),"按期数"),majorExpected=count(result.get("major_expected"),"重大问题应闭环数"),majorClosed=count(result.get("major_closed"),"重大问题已闭环数");
  if(ontime>expected || majorClosed>majorExpected)throw invalid("按期数不能大于应报数，已闭环数不能大于应闭环数");
  result.put("expected_reports",expected);result.put("rbBaselineRevision",revision);result.put("major_unclosed",majorExpected-majorClosed);return result;
 }

 public QcInitialScoring.Result evaluate(Long taskId,QcWorkflowTask window,JSONObject values,boolean present) {
  return evaluate(taskId,window,values,present,Policy.undecided());
 }
 public QcInitialScoring.Result evaluate(Long taskId,QcWorkflowTask window,JSONObject values,boolean present,Policy policy) {
  resolved(policy);task(taskId);if(window==null || !Objects.equals(taskId,window.getTaskId()) || !"FORM".equals(window.getSourceKind()) || !"BATCH".equals(window.getScoringMode()) || window.getFullScoreSnapshot()==null || window.getFullScoreSnapshot().compareTo(new BigDecimal("4"))!=0)throw invalid("RB评分窗口不完整");
  String rule=candidateRule(taskId,policy);var result=QcInitialScoring.evaluate(rule,new BigDecimal("4"),present?normalize(taskId,values):null,present);
  var detail=JSON.parseObject(result.detailJson());detail.put("rbBaselineRevision",number(requiredBaseline(taskId).get("rowRevision")));return new QcInitialScoring.Result(result.deductAmount(),detail.toJSONString());
 }
 /** Registration must use this exact task-specific rule, after explicit business approval. */
 public String candidateRule(Long taskId,Policy policy){resolved(policy);task(taskId);return draftRule(policy,count(requiredBaseline(taskId).get("expectedReports"),"负责人应报基数"));}
 public static String draftRule(Policy policy,int expectedReports) {
  resolved(policy);count(expectedReports,"本批应报数");
  var weighted=JSONObject.of("id","timely_reporting","label","按期报送率","cap",2,"aggregation","WEIGHTED_RATE","zeroDenominatorPolicy","ZERO_RATE");
  var scorePolicy=JSONObject.of("policyId","2026.RB","revision",1,"itemCap",4,"components",JSONArray.of(weighted,JSONObject.of("id","major_issue_closure","label","重大问题响应闭环","cap",2,"aggregation","SUM")));
  var missing=JSONArray.of(JSONObject.of("componentId","timely_reporting","ruleId","missing_reports","factCode","missing_reports","points",2,"op","rate","numerator",0,"denominator",expectedReports,"fullPoints",2,"reason","整批未报，按期数为0；应报量来自负责人真实基数"),
   JSONObject.of("componentId","major_issue_closure","ruleId","missing_major","factCode","missing_major","points",policy.missingMajor()==MissingMajorPolicy.FULL?2:0,"reason",policy.missingMajor()==MissingMajorPolicy.FULL?"整批未报按明确批准的闭环分项全不达标处理":"整批未报未据此虚构实际重大问题，具体缺陷由证据裁定"));
  return JSONObject.of("version",3,"scorePolicy",scorePolicy,"missing_submission",JSONObject.of("facts",missing),"checks",JSONArray.of(
   JSONObject.of("id","reporting_rate","componentId","timely_reporting","op","rate","num","ontime_reports","den","expected_reports","points",2,"desc","按负责人应报基数和本批按期数计算报送率"),
   JSONObject.of("id","major_unclosed","componentId","major_issue_closure","op","count_gt","field","major_unclosed","threshold",0,"per",new BigDecimal("0.5"),"desc","本批重大问题未闭环，每例扣0.5分"))).toJSONString();
 }
 private Map<String,Object> requiredBaseline(Long taskId){var row=mapper.baseline(taskId);if(row==null)throw invalid("负责人尚未核对应报基数，不能猜分母或计算本批得分");return row;}
 private QcTask task(Long id){var task=id==null?null:tasks.selectTaskById(id);var item=task==null?null:items.selectItemById(task.getItemId());if(task==null || item==null || !"RB".equals(item.getCode()) || !"0".equals(item.getStatus()))throw invalid("请选择有效RB任务");return task;}
 private void leader(QcTask task){scope.checkNonReviewAccess();if(scope.isSystemAdmin() || !scope.hasRole(QcScopeService.ROLE_LEADER) || !scope.canManageOrg(task.getOrgId()))throw invalid("应报基数由本机构负责人核对，填写人和运维不能代设");}
 private static void resolved(Policy policy){if(policy==null || policy.zero()!=ZeroPolicy.ZERO_RATE || policy.missingMajor()==null || policy.missingMajor()==MissingMajorPolicy.UNDECIDED)throw invalid("RB业务评分口径尚未批准，候选底座不能自行启用");}
 private static int year(QcTask task){try{return Integer.parseInt(task.getPeriodKey().substring(0,4));}catch(RuntimeException e){throw invalid("任务考核年度无效");}}
 private static int count(Object value,String label){try{if(!(value instanceof Number))throw new NumberFormatException();int count=new BigDecimal(value.toString()).intValueExact();if(count<0)throw new NumberFormatException();return count;}catch(RuntimeException e){throw invalid(label+"须为有效非负整数");}}
 private static long number(Object value){try{if(!(value instanceof Number))throw new NumberFormatException();long v=new BigDecimal(value.toString()).longValueExact();if(v<0)throw new NumberFormatException();return v;}catch(RuntimeException e){throw invalid("应报基数版本无效");}}
 private static LocalDate day(Object value){return instant(value).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();}
 private static Instant instant(Object value){if(value instanceof java.sql.Date d)return d.toLocalDate().atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant();if(value instanceof Date d)return Instant.ofEpochMilli(d.getTime());if(value instanceof LocalDateTime d)return d.atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant();throw invalid("任务日期不完整");}
 private static ServiceException invalid(String message){return new ServiceException("RB候选："+message);}
}
