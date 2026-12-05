package com.ca.report.it.service;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ruoyi.common.exception.ServiceException;

/** Trusted fact projection, independent from YearService so annual control can verify issue receipts. */
@Service
public class QcCorrectiveFactsService {
 public static final int PROCESSOR_VERSION=1;
 @Autowired private QcWorkflowMapper workflows;
 @Autowired private QcTaskMapper tasks;
 @Autowired private QcItemMapper items;
 @Autowired private QcCorrectiveMapper corrective;
 @Autowired private QcAnnualResultResolver annual;

 /** Each positive component in a task/actual record is one actionable problem. Raw positive facts retain quantity and evidence. */
 public List<JSONObject> facts(Long sourceTaskId,String kind,Long versionId) {
  var task=sourceTaskId==null?null:tasks.selectTaskById(sourceTaskId);var window=workflows.selectWorkflow(sourceTaskId);var freeze=workflows.selectFreeze(sourceTaskId);
  if(task==null||window==null||freeze==null||!Set.of("FREEZE","VERDICT").contains(Objects.toString(kind,"")))throw invalid("来源必须为真实冻结或当前有效复核");
  var item=items.selectItemById(task.getItemId());if(item==null||"ZGZL".equals(item.getCode())||"ZGZL".equals(window.getSourceKind()))return List.of();
  boolean annualMode="ANNUAL_COUNT".equals(window.getScoringMode());String detail;
  if("FREEZE".equals(kind)) {
   if(!Objects.equals(versionId,freeze.getFreezeId()))throw invalid("冻结来源版本不一致");
   // FINAL keeps its original automatic audit snapshot, but a record already corrected by
   // its stage reviewer must not resurrect an invalid problem when this later check freezes.
   detail=annualMode?Objects.toString(annual.resolve(freeze,window).get("effectiveComponentDetailJson"),null):freeze.getInitialDetailJson();
  }else {
   var verdict=corrective.selectCurrentVerdict(sourceTaskId);
   if(verdict==null||!(verdict.get("verdictId") instanceof Number n)||!Objects.equals(n.longValue(),versionId))throw invalid("复核来源已被新版本替代");
   detail=annualMode?Objects.toString(annual.resolve(freeze,window).get("effectiveComponentDetailJson"),null):Objects.toString(verdict.get("detailJson"),null);
  }
  JSONObject parsed=detail==null?null:JSON.parseObject(detail);
  if(parsed==null||parsed.getIntValue("version")!=3||parsed.getJSONArray("facts")==null)throw invalid("来源缺少正式分项事实，不能按旧总额猜整改问题");
  var grouped=new TreeMap<String,JSONObject>();
  for(Object raw:parsed.getJSONArray("facts")) {
   var fact=(JSONObject)raw;BigDecimal points=fact.getBigDecimal("points");if(points==null||points.signum()<0)throw invalid("来源扣分事实无效");if(points.signum()==0)continue;
   String component=fact.getString("componentId");if(component==null||!component.matches("[A-Za-z0-9_.:-]{1,80}"))throw invalid("来源分项身份无效");
   Long recordId=null,subId=null;String namespace=fact.getString("namespace"),identityKind="TASK_COMPONENT",base="TASK:"+sourceTaskId+":COMP:"+component;long origin=sourceTaskId;
   if(annualMode) {
    if("ANNUAL_QUANTITY".equals(namespace)) {
     if(!"FINAL".equals(window.getAssessmentPhase()))throw invalid("阶段不能生成未来全年缺量整改");
     identityKind="ANNUAL_QUANTITY";base="QUANTITY:"+window.getCollectionTaskId()+":COMP:"+component;
    }else {
     if(namespace==null||!namespace.matches("RECORD:[1-9][0-9]*:[1-9][0-9]*"))throw invalid("年度整改须引用具体业务记录及材料版本");
     String[] tokens=namespace.split(":");recordId=Long.valueOf(tokens[1]);subId=Long.valueOf(tokens[2]);
     Long first=corrective.selectFirstRecordTask(recordId,subId);if(first==null)throw invalid("年度记录缺少真实冻结来源");origin=first;
     identityKind="RECORD_COMPONENT";base="RECORD:"+window.getCollectionTaskId()+":"+recordId+":COMP:"+component;
    }
   }
   var group=grouped.get(base);
   if(group==null) {
    group=JSONObject.of("processorVersion",PROCESSOR_VERSION,"baseIssueKey",base,"issueKey",base,"identityKind",identityKind,
     "originTaskId",origin,"collectionTaskId",annualMode?window.getCollectionTaskId():null,"recordId",recordId,"recordSubId",subId,
     "componentId",component,"points",BigDecimal.ZERO,"facts",new JSONArray());grouped.put(base,group);
   }
   group.put("points",group.getBigDecimal("points").add(points));group.getJSONArray("facts").add(JSON.parseObject(fact.toJSONString()));
  }
  for(var group:grouped.values()) {
   String component=group.getString("componentId"),label=component;
   for(Object raw:parsed.getJSONObject("scorePolicy").getJSONArray("components")) {var c=(JSONObject)raw;if(component.equals(c.getString("id"))){label=c.getString("label");group.put("points",group.getBigDecimal("points").min(c.getBigDecimal("cap")));break;}}
   group.put("problem",item.getName()+"："+label+"；"+group.getJSONArray("facts").stream().map(v->Objects.toString(((JSONObject)v).get("reason"),"已确认缺漏")).distinct().reduce((a,b)->a+"；"+b).orElse("已确认缺漏"));
   // A cancelled error is never silently resurrected. A later real reassertion has its own durable occurrence identity.
   var old=corrective.selectBaseIssues(task.getOrgId(),task.getItemId(),group.getString("baseIssueKey"));
   var active=old.stream().filter(row->!"CANCELLED".equals(row.get("status"))).findFirst();
   if(active.isPresent()) {group.put("issueKey",active.get().get("issueKey"));var d=JSON.parseObject(String.valueOf(active.get().get("detailsJson")));group.put("originTaskId",d.getLong("originTaskId"));}
   else if(!old.isEmpty())group.put("issueKey",group.getString("baseIssueKey")+":REOPEN:"+kind+":"+versionId);
   group.put("sourceTaskId",sourceTaskId);group.put("sourceKind",kind);group.put("sourceVersionId",versionId);
  }
  return new ArrayList<>(grouped.values());
 }
 private static ServiceException invalid(String text){return new ServiceException("整改事实："+text);}
}
