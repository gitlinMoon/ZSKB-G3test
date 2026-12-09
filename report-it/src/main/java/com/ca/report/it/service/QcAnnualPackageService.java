package com.ca.report.it.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcScoreComponents;
import com.ca.report.it.util.QcPeriodLabels;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;

/** P2 is an annual collection workspace, not another periodic submission or countable case. */
@Service
public class QcAnnualPackageService {
 @Autowired private QcAnnualPackageMapper packages;
 @Autowired private QcAnnualMaterialMapper collections;
 @Autowired private QcTaskMapper tasks;
 @Autowired private QcItemMapper items;
 @Autowired private QcWorkflowService workflows;
 @Autowired private QcYearService years;
 @Autowired private QcAnnualMaterialService materials;
 @Autowired private QcScopeService scope;
 @Autowired private QcRuleCatalogService catalog;
 @Autowired(required=false) private Clock clock=Clock.systemUTC();

 /** Trusted scheduler API; does not create cases or change assignees. */
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Long registerCollection(Long orgId,Integer year,String periodKey,List<Long> anchors) {
  if(orgId==null || orgId<=0 || year==null || year<2000 || year>9999 || periodKey==null || periodKey.length()>64 || !periodKey.startsWith(year+"-")
    || anchors==null || anchors.size()!=2 || anchors.stream().anyMatch(v->v==null || v<=0) || new HashSet<>(anchors).size()!=2)throw invalid("须指定同年度账号生命周期和离转岗两个集合");
  var ids=new ArrayList<>(anchors);Collections.sort(ids);years.lockForRegistration(year);
  Set<String> codes=new HashSet<>();QcWorkflowTask first=null;JSONArray identity=new JSONArray();
  for(Long id:ids) {
   var task=tasks.selectTaskForUpdate(id);var window=workflows.lockedWindow(id);var collection=collections.selectCollectionForUpdate(id);
   if(task==null || window==null || collection==null || !orgId.equals(task.getOrgId()) || !year.equals(window.getAssessmentYear())
    || !"ANNUAL_COUNT".equals(window.getScoringMode()) || !"FINAL".equals(window.getAssessmentPhase()) || !"FORM".equals(window.getSourceKind()))throw invalid("成员须为同机构同年度的真实年度收口集合");
   var item=items.selectItemById(task.getItemId());if(item==null || !Set.of("ZHLC","LZDG").contains(item.getCode()) || !codes.add(item.getCode()))throw invalid("年度账号组合成员无效或重复");
   var definition=catalog.item(item.getCode());
   if(!Objects.equals(task.getFormId(),definition.getString("formId")) || !QcScoreComponents.isV3(collection.getRecordRuleJson())
    || !sameJson(JSON.parseObject(collection.getRecordRuleJson()),JSON.parseObject(definition.getJSONObject("annual").getJSONObject("recordRule").toJSONString()))
    || !sameJson(JSON.parseObject(window.getInitialRuleJson()),JSON.parseObject(catalog.rule(item.getCode(),"FINAL"))))throw invalid("年度账号组合须使用正式版本表单和规则");
   if(first!=null && (!Objects.equals(first.getOpeningDate(),window.getOpeningDate()) || !Objects.equals(first.getNormalDueDate(),window.getNormalDueDate())
    || !Objects.equals(first.getFinalEndAt(),window.getFinalEndAt())))throw invalid("年度账号组合须有一致的连续登记和收口窗口");
   if(first==null)first=window;
   identity.add(JSONArray.of(id,item.getCode(),task.getFormId(),window.getOpeningDate().getTime(),window.getNormalDueDate().getTime(),window.getFinalEndAt().getTime(),JSON.parseObject(collection.getRecordRuleJson())));
  }
  String configHash=hash(JSONArray.of(orgId,year,periodKey,identity).toJSONString());var existing=packages.selectByKey(orgId,year,periodKey);
  if(existing!=null) {
   if(!configHash.equals(existing.get("configHash")) || !ids.equals(packages.selectAnchors(n(existing.get("packageId"),false))))throw invalid("年度组合已存在不同集合或窗口，不能静默替换");
   return n(existing.get("packageId"),false);
  }
  for(Long id:ids)if(packages.selectByAnchor(id)!=null)throw invalid("年度集合已属于另一账号组合");
  var row=new HashMap<String,Object>();row.put("orgId",orgId);row.put("assessmentYear",year);row.put("periodKey",periodKey);row.put("configHash",configHash);row.put("createdAt",Date.from(clock.instant()));
  if(packages.insertCollection(row)!=1)throw invalid("年度组合保存失败");Long id=n(row.get("packageId"),false);
  for(Long anchor:ids)if(packages.insertMember(id,anchor)!=1)throw invalid("年度组合成员保存失败");return id;
 }
 public Long findPackageId(Long anchor) {var row=anchor==null?null:packages.selectByAnchor(anchor);return row==null?null:n(row.get("packageId"),false);}

 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Map<String,Object> open(Long anchorTaskId) {
  Group group=readGroup(anchorTaskId,false);materials.checkFinalOpening(anchorTaskId);var data=new ArrayList<Map<String,Object>>();boolean writable=group.assigneeId()!=null;
  for(var task:group.members()) {var member=materials.data(task.getTaskId());data.add(member);if(!Boolean.TRUE.equals(member.get("canWrite")))writable=false;}
  var batch=new HashMap<>(group.batch());batch.put("packageCode","P2");batch.put("packageName","年度账号组合");batch.put("periodLabel",QcPeriodLabels.label(String.valueOf(batch.get("periodKey"))));
  var result=new HashMap<String,Object>();result.put("batch",batch);result.put("anchorTaskId",anchorTaskId);result.put("assigneeId",group.assigneeId());
  result.put("assigneeName",Objects.toString(group.members().get(0).getAssigneeName(),"暂未指定"));
  result.put("members",data);result.put("canWrite",writable);result.put("requestKey",UUID.randomUUID().toString());
  String reason=group.assigneeId()==null?"请先分配填写人":"";
  if(!writable && reason.isEmpty())for(var member:data)if(!Boolean.TRUE.equals(member.get("canWrite"))) {reason=String.valueOf(member.getOrDefault("writeUnavailableReason","当前年度集合不允许修改，请检查提交窗口和权限"));break;}
  if(!writable && reason.isBlank())reason="当前年度集合仅供查看，请使用机构负责人或填写人账号并检查提交窗口";
  result.put("writeUnavailableReason",reason);return QcPackageService.viewDates(result);
 }

 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Map<String,Object> save(Long anchorTaskId,String requestKey,List<Map<String,Object>> raw) {
  if(requestKey==null || !requestKey.matches("[A-Za-z0-9_-]{16,64}"))throw invalid("包请求标识无效，请刷新页面");
  var body=normalize(raw);String requestHash=hash(JSON.toJSONString(body.values()));Group initial=readGroup(anchorTaskId,true);exact(initial,body.keySet());materials.checkFinalOpening(anchorTaskId);
  Long actor=ShiroUtils.getUserId(),packageId=n(initial.batch().get("packageId"),false);
  var previous=packages.selectRequest(packageId,actor,requestKey);if(previous!=null)return replay(previous,initial,requestHash);
  years.lockForMaterialWrite(n(initial.batch().get("assessmentYear"),false).intValue());var batch=packages.lockCollection(packageId);if(batch==null)throw invalid("年度组合不存在");
  var all=new ArrayList<QcTask>();for(Long id:packages.selectAnchors(packageId)) {var task=tasks.selectTaskForUpdate(id);if(task==null)throw invalid("年度集合不存在");all.add(task);}
  Group group=group(batch,all,anchorTaskId,true);exact(group,body.keySet());previous=packages.selectRequest(packageId,actor,requestKey);if(previous!=null)return replay(previous,group,requestHash);
  for(var task:group.members()) {
   if(!Objects.equals(task.getRowRevision(),n(body.get(task.getTaskId()).get("rowRevision"),true)))throw invalid("年度集合已变化，请刷新后提交");
   materials.checkCollectionWrite(task.getTaskId());
  }
  var results=new ArrayList<Map<String,Object>>();
  for(var task:group.members())for(Object rawOperation:(JSONArray)body.get(task.getTaskId()).get("records")) {
   var operation=(JSONObject)rawOperation;String operationKey=operation.getString("operationKey");
   if(packages.selectOperationRequest(packageId,actor,hash(operationKey))!=null)throw invalid("此条变更已由另一包请求保存，请刷新结果，不能更换包标识重复新增");
   String childKey=UUID.nameUUIDFromBytes(("annual-package:"+packageId+":"+actor+":"+requestKey+":"+task.getTaskId()+":"+operationKey).getBytes(StandardCharsets.UTF_8)).toString();
   var current=tasks.selectTaskForUpdate(task.getTaskId());
   var saved=new HashMap<>(materials.saveRecord(task.getTaskId(),operation.getLong("recordId"),operation.getString("valuesJson"),childKey,current.getRowRevision(),operation.getLong("recordRevision")));
   saved.put("collectionTaskId",task.getTaskId());saved.put("operationKey",operationKey);results.add(saved);
  }
  var result=new HashMap<String,Object>();result.put("anchorTaskId",anchorTaskId);result.put("replayed",false);result.put("results",results);
  var row=new HashMap<String,Object>();row.put("packageId",packageId);row.put("actorId",actor);row.put("requestKey",requestKey);row.put("requestHash",requestHash);
  row.put("groupHash",groupHash(group));row.put("requestPayloadJson",JSON.toJSONString(body.values()));row.put("resultJson",JSON.toJSONString(result));row.put("createdAt",Date.from(clock.instant()));
  if(packages.insertRequest(row)!=1)throw invalid("年度组合保存凭据失败");result.put("requestId",row.get("requestId"));return result;
 }

 private Group readGroup(Long anchor,boolean write) {
  if(anchor==null || anchor<=0)throw invalid("请选择有效年度集合");var batch=packages.selectByAnchor(anchor);if(batch==null)throw invalid("此年度集合尚未配置账号组合");
  var all=new ArrayList<QcTask>();for(Long id:packages.selectAnchors(n(batch.get("packageId"),false))) {var task=tasks.selectTaskById(id);if(task==null)throw invalid("年度集合不存在");all.add(task);}
  return group(batch,all,anchor,write);
 }
 private Group group(Map<String,Object> batch,List<QcTask> all,Long anchor,boolean write) {
  var task=all.stream().filter(t->anchor.equals(t.getTaskId())).findFirst().orElseThrow(()->invalid("年度集合不属于该组合"));
  if(write)scope.checkTaskWriteAccess(task);else scope.checkTaskAccess(task);
  if(write && task.getAssigneeId()==null)throw invalid("请先分配填写人");
  var selected=all.stream().filter(t->Objects.equals(task.getAssigneeId(),t.getAssigneeId())).sorted(Comparator.comparing(QcTask::getTaskId)).toList();
  for(var member:selected) {if(write)scope.checkTaskWriteAccess(member);else scope.checkTaskAccess(member);}
  return new Group(batch,task.getAssigneeId(),selected);
 }
 private static TreeMap<Long,Map<String,Object>> normalize(List<Map<String,Object>> raw) {
  if(raw==null || raw.isEmpty() || raw.size()>2)throw invalid("须提供当前组全部年度集合");
  var result=new TreeMap<Long,Map<String,Object>>();Set<String> operationKeys=new HashSet<>();int count=0;
  for(var member:raw) {
   if(member==null || !member.keySet().equals(Set.of("collectionTaskId","rowRevision","records")))throw invalid("年度集合参数不完整或包含未知字段");
   Long id=n(member.get("collectionTaskId"),false),revision=n(member.get("rowRevision"),true);
   if(!(member.get("records") instanceof List<?> operations) || operations.size()>100)throw invalid("年度案例变更列表无效");
   JSONArray values=new JSONArray();
   for(Object rawOperation:operations) {
    if(!(rawOperation instanceof Map<?,?> op) || !op.keySet().equals(Set.of("recordId","recordRevision","valuesJson","operationKey")))throw invalid("年度案例变更参数不完整或包含未知字段");
    Object record=op.get("recordId"),recordRevision=op.get("recordRevision");
    if((record==null)!=(recordRevision==null))throw invalid("编辑案例须同时提供案例和版本，新增二者均为空");
    Long recordId=record==null?null:n(record,false),expected=recordRevision==null?null:n(recordRevision,true);
    if(!(op.get("operationKey") instanceof String key) || !key.matches("[A-Za-z0-9_-]{16,64}") || !operationKeys.add(key))throw invalid("案例变更标识无效或重复");
    if(!(op.get("valuesJson") instanceof String json) || json.isBlank())throw invalid("案例必须提供有效表单JSON文本");
    JSONObject value=new JSONObject();value.put("recordId",recordId);value.put("recordRevision",expected);value.put("valuesJson",json);value.put("operationKey",key);value.put("operationKeyHash",hash(key));values.add(value);count++;
   }
   var entry=new LinkedHashMap<String,Object>();entry.put("collectionTaskId",id);entry.put("rowRevision",revision);entry.put("records",values);
   if(result.put(id,entry)!=null)throw invalid("年度集合不能重复");
  }
  if(count==0)throw invalid("本次至少新增或修改一条真实案例，不能提交空组合");return result;
 }
 private static void exact(Group group,Set<Long> supplied) {
  var required=new TreeSet<Long>();group.members().forEach(t->required.add(t.getTaskId()));if(!required.equals(supplied))throw invalid("填写人分配或集合成员已变化，请刷新完整当前组");
 }
 private static String groupHash(Group group) {return hash(JSONArray.of(group.batch().get("packageId"),group.assigneeId(),group.members().stream().map(QcTask::getTaskId).toList()).toJSONString());}
 private static Map<String,Object> replay(Map<String,Object> previous,Group group,String requestHash) {
  if(!Objects.equals(previous.get("requestHash"),requestHash) || !Objects.equals(previous.get("groupHash"),groupHash(group)))throw invalid("包请求标识已用于其他变更或填写组，请刷新重试");
  var result=new HashMap<String,Object>(JSON.parseObject(String.valueOf(previous.get("resultJson"))));result.put("requestId",previous.get("requestId"));result.put("replayed",true);return result;
 }
 private static Long n(Object value,boolean zero) {
  try {long number=new BigDecimal(String.valueOf(value)).longValueExact();if(number<0 || (!zero && number==0))throw new NumberFormatException();return number;}
  catch(RuntimeException e){throw invalid("集合、案例或版本参数无效");}
 }
 private static boolean sameJson(Object a,Object b) {
  if(a instanceof Number x && b instanceof Number y)return new BigDecimal(x.toString()).compareTo(new BigDecimal(y.toString()))==0;
  if(a instanceof Map<?,?> x && b instanceof Map<?,?> y){if(!x.keySet().equals(y.keySet()))return false;for(var key:x.keySet())if(!sameJson(x.get(key),y.get(key)))return false;return true;}
  if(a instanceof List<?> x && b instanceof List<?> y){if(x.size()!=y.size())return false;for(int i=0;i<x.size();i++)if(!sameJson(x.get(i),y.get(i)))return false;return true;}
  return Objects.equals(a,b);
 }
 private static String hash(String value) {try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 private static ServiceException invalid(String message){return new ServiceException("年度账号组合："+message);}
 private record Group(Map<String,Object> batch,Long assigneeId,List<QcTask> members) { }
}
