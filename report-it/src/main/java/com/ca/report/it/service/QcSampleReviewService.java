package com.ca.report.it.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.*;
import org.apache.shiro.authz.UnauthorizedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcAttachmentPreview;
import com.ca.report.it.util.QcPeriodLabels;
import com.ruoyi.common.config.RuoYiConfig;
import com.ruoyi.common.constant.Constants;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;
import com.ruoyi.common.utils.StringUtils;

/** Review authority belongs to the system-assigned task, never a general institution role. */
@Service
public class QcSampleReviewService
{
    @Autowired private QcScopeService scope;
    @Autowired private QcSamplingMapper sampling;
    @Autowired private QcSampleVerdictMapper verdicts;
    @Autowired private QcRuleCatalogService catalog;
    @Autowired private QcWorkflowMapper workflows;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcItemMapper itemMapper;
    @Autowired private QcScheduleMapper schedules;
    @Autowired private QcAttachmentMapper attachments;
    @Autowired private QcAnnualMaterialMapper annualMaterials;
    @Autowired private QcAnnualRecordVerdictMapper annualVerdicts;
    @Autowired private QcAnnualResultResolver annualResults;
    @Autowired private QcYearService yearService;
    @Autowired @org.springframework.context.annotation.Lazy private QcCorrectiveService corrective;
    @Autowired @org.springframework.context.annotation.Lazy private QcSjxhService sjxh;
    @Autowired(required=false) private Clock clock=Clock.systemUTC();

    private Long actor()
    {
        scope.checkReviewRole();
        Long id=ShiroUtils.getUserId();
        // Check current DB state as well as cached Shiro roles after disabling/removing a reviewer.
        if(id==null || verdicts.selectActiveReviewer(id)==null)
        { throw new UnauthorizedException("复核账号已停用或不再具有复核角色"); }
        return id;
    }

    private QcSampleReviewTask owned(Long id,boolean lock)
    {
        Long user=actor();
        QcSampleReviewTask task=id==null?null:lock?sampling.selectReviewTaskForUpdate(id):sampling.selectReviewTask(id);
        if(task==null || !user.equals(task.getReviewerId()) || "PENDING_ASSIGNMENT".equals(task.getStatus()))
        { throw new UnauthorizedException("无权访问该复核任务或任务不存在"); }
        return task;
    }

    public Map<String,Object> pageData()
    {
        Long user=actor();
        Map<String,Object> filters=new HashMap<>();filters.put("reviewerId",user);
        List<Map<String,Object>> mine=sampling.selectReviewList(filters);
        Map<String,Map<String,Object>> orgs=new LinkedHashMap<>();
        for(var row:mine)
        {
            String org=String.valueOf(row.get("orgCode"));
            orgs.putIfAbsent(org,Map.of("orgCode",org,"orgName",Objects.toString(row.get("orgName"),"")));
        }
        return Map.of("orgs", new ArrayList<>(orgs.values()), "items", itemMapper.selectEnabledItems());
    }

    private Map<String,Object> filters(Map<String,Object> input)
    {
        Long user=actor();Map<String,Object> query=new HashMap<>();
        String state=input==null?null:Objects.toString(input.get("q"),"");
        if(state==null || state.isBlank() || "all".equals(state))state="";
        else if("pending".equals(state))state="PENDING";
        else if("done".equals(state))state="COMPLETED";
        else throw new ServiceException("复核范围无效");
        query.put("reviewerId",user);query.put("status",state);
        if(input!=null)for(String field:List.of("orgCode","itemCode"))
        {
            String value=Objects.toString(input.get(field),"").trim();
            if(value.length()>64)throw new ServiceException("筛选条件过长");
            query.put(field,value);
        }
        // In particular, never copy a caller-supplied reviewerId or raw SQL sort expression.
        return query;
    }

    public List<Map<String,Object>> list(Map<String,Object> input)
    { return decorate(sampling.selectReviewList(filters(input))); }

    public List<Map<String,Object>> page(Map<String,Object> input)
    {
        var query=filters(input);
        com.ruoyi.common.utils.PageUtils.startPage();
        return decorate(sampling.selectReviewList(query));
    }

    private List<Map<String,Object>> decorate(List<Map<String,Object>> rows)
    {
        for(var row:rows)
        {
            row.put("status",row.get("reviewStatus"));
            row.put("periodLabel",QcPeriodLabels.label(Objects.toString(row.get("periodKey"),"")));
            row.put("statusLabel","COMPLETED".equals(row.get("status"))?"已复核":"待复核");
            if("ANNUAL_COUNT".equals(row.get("scoringMode")) && "COMPLETED".equals(row.get("status")))
            {
                var config=workflows.selectWorkflow(number(row.get("taskId")));
                var frozen=verdicts.selectFreezeById(number(row.get("freezeId")));
                row.put("verdictDeduct",row.get("effectiveDeduct"));
                row.put("effectiveDeduct",annualResults.resolve(frozen,config).get("effectiveDeduct"));
            }
        }
        return rows;
    }

    public Map<String,Object> material(Long reviewTaskId)
    {
        QcSampleReviewTask review=owned(reviewTaskId,false);
        return materialData(review,requiredFreeze(review.getFreezeId()),false);
    }

    public Map<String,Object> history(Long reviewTaskId,Long freezeId)
    {
        QcSampleReviewTask review=owned(reviewTaskId,false);
        QcTaskFreeze frozen=allowedFreeze(review,freezeId);
        return materialData(review,frozen,!review.getFreezeId().equals(frozen.getFreezeId()));
    }

    private QcTaskFreeze requiredFreeze(Long freezeId)
    {
        QcTaskFreeze frozen=freezeId==null?null:verdicts.selectFreezeById(freezeId);
        if(frozen==null || frozen.getFrozenSubId()==null || frozen.getFormSnapshotJson()==null)
        { throw new ServiceException("冻结材料不存在，请联系系统管理员检查任务"); }
        return frozen;
    }

    private QcTaskFreeze allowedFreeze(QcSampleReviewTask review,Long freezeId)
    {
        QcTaskFreeze current=requiredFreeze(review.getFreezeId());
        if(current.getFreezeId().equals(freezeId))return current;
        QcTaskFreeze target=requiredFreeze(freezeId);
        QcTask ownTask=tasks.selectTaskById(current.getTaskId()),targetTask=tasks.selectTaskById(target.getTaskId());
        var ownWindow=workflows.selectWorkflow(current.getTaskId());
        var targetWindow=workflows.selectWorkflow(target.getTaskId());
        if(ownTask==null || targetTask==null || ownWindow==null || targetWindow==null
                || !ownTask.getOrgId().equals(targetTask.getOrgId()) || !ownTask.getItemId().equals(targetTask.getItemId())
                || !targetWindow.getFinalEndAt().before(ownWindow.getFinalEndAt()))
        { throw new UnauthorizedException("仅可关联本次任务同机构同事项的此前冻结材料"); }
        return target;
    }

    private Map<String,Object> materialData(QcSampleReviewTask review,QcTaskFreeze frozen,boolean historical)
    {
        QcTask task=tasks.selectTaskById(frozen.getTaskId());
        QcWorkflowTask workflow=workflows.selectWorkflow(frozen.getTaskId());
        var current=requiredFreeze(review.getFreezeId());
        var currentTask=tasks.selectTaskById(current.getTaskId());
        var currentWindow=workflows.selectWorkflow(current.getTaskId());
        if(task==null || workflow==null || currentTask==null || currentWindow==null)
        { throw new ServiceException("复核任务关联配置不完整"); }
        var year=verdicts.selectYear(workflow.getAssessmentYear());
        boolean scoreFrozen=year!=null && year.get("scoreFrozenAt")!=null;
        Map<String,Object> data=new HashMap<>();
        data.put("reviewTask",review);data.put("freeze",frozen);data.put("workflow",workflow);data.put("task",task);
        var itemRules = catalog.item(task.getItemCode());
        var rules = itemRules.getList("manualRules", String.class);
        if (rules == null || rules.isEmpty()) rules = itemRules.getList("ruleNotes", String.class);
        data.put("scoringRulesHint", rules == null ? "" : String.join("；", rules));
        data.put("formJson",frozen.getFormSnapshotJson());
        data.put("valuesJson",frozen.getValuesSnapshotJson()==null?"{}":frozen.getValuesSnapshotJson());
        data.put("initialDetailJson",frozen.getInitialDetailJson());
        data.put("ruleJson",frozen.getRuleSnapshotJson());data.put("initialComponentDetailJson",frozen.getInitialDetailJson());
        var previousVerdicts=verdicts.selectVerdicts(review.getReviewTaskId());
        data.put("effectiveComponentDetailJson",previousVerdicts.isEmpty()?null:previousVerdicts.get(0).get("componentDetailJson"));
        boolean annual = "ANNUAL_COUNT".equals(workflow.getScoringMode());
        data.put("annual",annual);
        data.put("annualPhase",workflow.getAssessmentPhase());
        var metadata = schedules.selectTaskMetadata(Map.of("taskIds", List.of(task.getTaskId())));
        String period = QcPeriodLabels.label(task.getPeriodKey());
        if (!metadata.isEmpty()) {
            var snapshot = JSON.parseObject(String.valueOf(metadata.get(0).get("snapshotJson")));
            if (snapshot.getString("packageName") != null) period += " · " + snapshot.getString("packageName");
        }
        data.put("periodLabel", period);
        data.put("historical",historical);data.put("scoreFrozen",scoreFrozen);
        if("MAIL".equals(workflow.getSourceKind()))data.put("mailReviewUrl","/qc/bf/review/"+review.getReviewTaskId()+"/freeze/"+frozen.getFreezeId());
        if("EVENT".equals(workflow.getSourceKind()))data.put("sourceRecords",sjxh.material(task.getTaskId(),review.getReviewTaskId()));
        if("ZGZL".equals(workflow.getSourceKind()))data.put("correctiveContext",corrective.taskContext(task.getTaskId()));
        data.put("canDecide",!historical && !scoreFrozen);
        data.put("requestKey",UUID.randomUUID().toString());
        List<Map<String,Object>> files=new ArrayList<>();
        for(QcAttachment a:attachments.selectAttachmentsByBiz("submission",frozen.getFrozenSubId()))
        {
            if(!Objects.equals(a.getTaskId(),task.getTaskId()))continue;
            String url="/qc/review/task/"+review.getReviewTaskId()+"/freeze/"+frozen.getFreezeId()+"/att/"+a.getAttId();
            Map<String,Object> file=new HashMap<>();file.put("attId",a.getAttId());file.put("fieldKey",a.getFieldKey());
            file.put("fileName",a.getFileName());file.put("url",url);
            file.put("previewUrl",QcAttachmentPreview.supportsName(a.getFileName())?url+"/preview":null);files.add(file);
        }
        data.put("attachments",files);
        if (annual)
        {
            String recordRule=JSON.parseObject(frozen.getRuleSnapshotJson()).getJSONObject("recordRule").toJSONString();
            data.put("recordRuleJson",recordRule);
            data.put("fixedAccountCaseReview", "F_V3_2026_ZHLC2".equals(task.getFormId()));
            data.put("declarationSnapshot",JSON.parseObject(frozen.getRuleSnapshotJson()).getJSONObject("declarationSnapshot"));
            List<Map<String,Object>> recordViews=new ArrayList<>();
            for (var raw : annualMaterials.selectSnapshotRecords(frozen.getFreezeId()))
            {
                Map<String,Object> record=new HashMap<>(raw);
                Long recordId=number(raw.get("recordId")),subId=number(raw.get("subId"));
                var effective=annualVerdicts.selectEffectiveRecord(recordId,subId);
                var sourceReview=annualMaterials.selectRecordReviewSource(recordId,subId);
                Long source=sourceReview==null?null:number(sourceReview.get("reviewTaskId"));
                if (effective!=null) { source=number(effective.get("reviewTaskId")); }
                record.put("inherited",source!=null && !source.equals(review.getReviewTaskId()));
                record.put("awaitingSourceReview",source!=null && !source.equals(review.getReviewTaskId()) && effective==null);
                record.put("canReview",!historical && !scoreFrozen && (source==null || source.equals(review.getReviewTaskId())));
                record.put("effectiveDeduct",effective==null?raw.get("initialDeduct"):effective.get("recordDeduct"));
                record.put("priorVerdict",effective);
                record.put("ruleJson",recordRule);
                if(com.ca.report.it.util.QcScoreComponents.isV3(recordRule))
                {
                    record.put("initialComponentDetailJson",com.ca.report.it.util.QcInitialScoring.evaluate(recordRule,workflow.getFullScoreSnapshot(),JSON.parseObject(String.valueOf(raw.get("valuesJson"))),true).detailJson());
                    record.put("effectiveComponentDetailJson",effective==null?null:effective.get("componentDetailJson"));
                }
                List<Map<String,Object>> recordFiles=new ArrayList<>();
                for (var a:attachments.selectAttachmentsByBiz("submission",subId))
                {
                    String url="/qc/review/task/"+review.getReviewTaskId()+"/freeze/"+frozen.getFreezeId()+"/att/"+a.getAttId();
                    Map<String,Object> file=new HashMap<>();file.put("attId",a.getAttId());file.put("fieldKey",a.getFieldKey());
                    file.put("fileName",a.getFileName());file.put("url",url);
                    file.put("previewUrl",QcAttachmentPreview.supportsName(a.getFileName())?url+"/preview":null);
                    recordFiles.add(file);
                }
                record.put("attachments",recordFiles);recordViews.add(record);
            }
            data.put("annualRecords",recordViews);
            data.put("annualCollection",annualMaterials.selectCollection(workflow.getCollectionTaskId()));
            data.put("annualResult",annualResults.resolve(frozen,workflow));
        }
        var previous=historical?List.<Map<String,Object>>of():verdicts.selectHistory(currentTask.getOrgId(),currentTask.getItemId(),currentWindow.getFinalEndAt());
        for(var row:previous)row.put("periodLabel",QcPeriodLabels.label(Objects.toString(row.get("periodKey"),"")));
        data.put("history",previous);
        data.put("verdicts",historical?List.of():verdicts.selectVerdicts(review.getReviewTaskId()));
        return data;
    }

    public QcAttachment resolveAttachment(Long reviewTaskId,Long freezeId,Long attId)
    {
        QcSampleReviewTask review=owned(reviewTaskId,false);
        QcTaskFreeze frozen=allowedFreeze(review,freezeId);
        var workflow=workflows.selectWorkflow(frozen.getTaskId());
        if (workflow!=null && "ANNUAL_COUNT".equals(workflow.getScoringMode()))
        {
            for (var record:annualMaterials.selectSnapshotRecords(frozen.getFreezeId()))
            {
                for (var attachment:attachments.selectAttachmentsByBiz("submission",number(record.get("subId"))))
                {
                    if (Objects.equals(attachment.getAttId(),attId) && Objects.equals(attachment.getTaskId(),workflow.getCollectionTaskId()))
                    {
                        attachment.setFilePath(com.ruoyi.common.utils.file.QcPrivateFiles.resolve(attachment.getFilePath()));
                        return attachment;
                    }
                }
            }
            throw new UnauthorizedException("附件不属于本次年度材料快照");
        }
        QcAttachment attachment=attachments.selectAttachmentsByBiz("submission",frozen.getFrozenSubId()).stream()
                .filter(a->Objects.equals(a.getAttId(),attId) && Objects.equals(a.getTaskId(),frozen.getTaskId()))
                .findFirst().orElseThrow(()->new UnauthorizedException("附件不属于获授权的冻结材料"));
        attachment.setFilePath(com.ruoyi.common.utils.file.QcPrivateFiles.resolve(attachment.getFilePath()));
        return attachment;
    }

    public QcAttachmentService.Preview previewAttachment(Long reviewTaskId,Long freezeId,Long attId)
    {
        QcAttachment attachment=resolveAttachment(reviewTaskId,freezeId,attId);
        return new QcAttachmentService.Preview(attachment,QcAttachmentPreview.contentType(attachment.getFilePath(),attachment.getFileName()));
    }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void decide(Long reviewTaskId,String conclusion,BigDecimal deductAmount,String deductReason,String comment,
                       String correctionReason,Long rowRevision,String requestKey)
    { decideComponents(reviewTaskId,conclusion,deductAmount,deductReason,comment,correctionReason,rowRevision,requestKey,null); }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void decideComponents(Long reviewTaskId,String conclusion,BigDecimal deductAmount,String deductReason,String comment,
                       String correctionReason,Long rowRevision,String requestKey,JSONArray componentFacts)
    {
        QcSampleReviewTask found=owned(reviewTaskId,false);
        QcTaskFreeze frozen=requiredFreeze(found.getFreezeId());
        QcWorkflowTask config=workflows.selectWorkflow(frozen.getTaskId());
        if(config==null)throw new ServiceException("复核任务配置缺失");
        if ("ANNUAL_COUNT".equals(config.getScoringMode()))
        { throw new ServiceException("年度累计材料须逐条裁定，不得覆盖已复核记录的结论"); }
        // Lock order: assessment year -> review task. All future year sealing must use this fence.
        verdicts.ensureYear(config.getAssessmentYear());
        Map<String,Object> year=verdicts.lockYear(config.getAssessmentYear());
        QcSampleReviewTask review=owned(reviewTaskId,true);
        if(!Objects.equals(review.getFreezeId(),frozen.getFreezeId()))throw new ServiceException("复核材料已变更，请刷新");
        if(!Set.of("通过","扣分").contains(Objects.toString(conclusion,"")))throw new ServiceException("复核结论无效");
        if(requestKey==null || !requestKey.matches("[A-Za-z0-9_-]{16,64}"))throw new ServiceException("复核请求标识无效，请刷新页面");
        if(rowRevision==null || rowRevision<0)throw new ServiceException("复核版本无效，请刷新页面");
        deductReason=text(deductReason,"扣分理由",1000);comment=text(comment,"备注",1000);
        correctionReason=text(correctionReason,"更正原因",1000);
        BigDecimal total="通过".equals(conclusion)?frozen.getInitialDeduct():deductAmount;
        String componentDetail=null;
        boolean components=com.ca.report.it.util.QcScoreComponents.isV3(frozen.getRuleSnapshotJson());
        QcTask sourceTask = tasks.selectTaskById(frozen.getTaskId());
        JSONObject submitted = JSON.parseObject(frozen.getValuesSnapshotJson());
        if ("F_V3_2026_NBDB2".equals(sourceTask.getFormId()) && submitted != null
                && Boolean.TRUE.equals(submitted.getBoolean("conducted")))
            checkNbdbVerdict(conclusion, componentFacts);
        if(components)
        {
            if("通过".equals(conclusion))
            {
                if(componentFacts!=null)throw new ServiceException("通过保留初判分项，请勿同时提交替换明细");
                componentDetail=frozen.getInitialDetailJson();
            }
            else
            {
                var calculated=com.ca.report.it.util.QcScoreComponents.normalizeDecision(frozen.getRuleSnapshotJson(),config.getFullScoreSnapshot(),componentFacts);
                if(deductAmount==null || calculated.deductAmount().compareTo(deductAmount)!=0)throw new ServiceException("最终总扣分与完整分项明细不一致");
                total=calculated.deductAmount();componentDetail=calculated.detailJson();
            }
        }
        else if(componentFacts!=null)throw new ServiceException("旧版材料不能混用新版分项裁定");
        if(total==null || total.signum()<0 || total.stripTrailingZeros().scale()>2
                || total.compareTo(config.getFullScoreSnapshot())>0)
        { throw new ServiceException("最终总扣分须在0与该事项满分之间，最多两位小数"); }
        if("扣分".equals(conclusion) && (deductReason==null || deductReason.isBlank()))
        { throw new ServiceException("调整最终总扣分必须填写理由"); }
        if(total.compareTo(frozen.getInitialDeduct())<0 && correctionReason==null)
        { throw new ServiceException("降低初判扣分必须填写更正原因"); }
        String requestHash=hash(JSONArray.of(reviewTaskId,conclusion,total.stripTrailingZeros().toPlainString(),
                deductReason,comment,correctionReason).toJSONString());
        if(components)requestHash=hash(JSONArray.of(requestHash,JSON.parseObject(componentDetail)).toJSONString());
        var replay=verdicts.selectRequest(reviewTaskId,requestKey);
        if(replay!=null)
        {
            if(ShiroUtils.getUserId().equals(((Number)replay.get("reviewerId")).longValue()) && requestHash.equals(replay.get("requestHash")))return;
            throw new ServiceException("该复核请求已用于其他内容，请刷新后重新提交");
        }
        if(year==null || year.get("scoreFrozenAt")!=null)throw new ServiceException("本年度分数已冻结，不能修改裁定");
        if(!rowRevision.equals(review.getRowRevision()))throw new ServiceException("裁定结果已变化，请刷新后操作");
        if(!Set.of("PENDING","COMPLETED").contains(review.getStatus()))throw new ServiceException("任务尚未分派，不能裁定");
        if(yearService.isDynamicTaskCancelled(frozen.getTaskId()))throw new ServiceException("该整改义务已因源裁定更正撤销，不能继续裁定");
        if("COMPLETED".equals(review.getStatus()) && correctionReason==null)throw new ServiceException("修改已完成的裁定必须填写更正原因");
        Map<String,Object> verdict=new HashMap<>();verdict.put("reviewTaskId",reviewTaskId);verdict.put("reviewerId",ShiroUtils.getUserId());
        verdict.put("rowRevision",rowRevision);verdict.put("nextRevision",Math.addExact(rowRevision,1L));
        verdict.put("conclusion",conclusion);verdict.put("totalDeduct",total);verdict.put("deductReason",deductReason);
        verdict.put("comment",comment);verdict.put("correctionReason",correctionReason);verdict.put("requestKey",requestKey);
        verdict.put("requestHash",requestHash);verdict.put("previousVerdictId",review.getEffectiveVerdictId());
        verdict.put("createdAt",Date.from(clock.instant()));
        verdict.put("componentDetailJson",componentDetail);
        if(verdicts.insertVerdict(verdict)!=1 || verdicts.applyVerdict(verdict)!=1)
        { throw new ServiceException("裁定保存失败，请刷新后重试"); }
        if (!"ZGZL".equals(config.getSourceKind()))
        {
            yearService.beginSource(config.getAssessmentYear(), frozen.getTaskId(), "VERDICT", number(verdict.get("verdictId")));
            if(yearService.sourceAutomationEnabled(config.getAssessmentYear()))corrective.processSource(config.getAssessmentYear(),frozen.getTaskId(),"VERDICT",number(verdict.get("verdictId")));
        }
        // The freeze and legacy annual score remain immutable. New annual aggregation consumes this effective total.
    }

    private static void checkNbdbVerdict(String conclusion, JSONArray facts)
    {
        Set<Integer> seen = new HashSet<>();
        if (!"扣分".equals(conclusion) || facts == null)
            throw new ServiceException("请逐项核定内部审计报告的九项覆盖情况");
        for (Object raw : facts)
        {
            var fact = (JSONObject) raw;
            if (!"coverage".equals(fact.getString("componentId"))) continue;
            String id = fact.getString("factCode");
            BigDecimal points = fact.getBigDecimal("points");
            if (id == null || !id.matches("coverage:[1-9]") || !seen.add(id.charAt(9) - '0')
                    || points == null || !(points.signum() == 0 || points.compareTo(new BigDecimal("0.25")) == 0))
                throw new ServiceException("内部审计覆盖裁定须逐项核定，每缺一项扣0.25分");
        }
        if (seen.size() != 9) throw new ServiceException("请完成内部审计报告九项覆盖裁定");
    }

    /** New annual decisions address real record IDs; inherited material cannot be re-adjudicated here. */
    private static void checkAccountCaseFacts(JSONArray facts)
    {
        Map<String, BigDecimal> maximum = Map.of(
            "case_links", new BigDecimal("0.80"), "oral_changes", new BigDecimal("0.50"),
            "missing_cases", BigDecimal.ZERO);
        Set<String> seen = new HashSet<>();
        if (facts == null || facts.size() != maximum.size()) throw new ServiceException("请逐条确认缺环和无OA口头变更");
        for (Object raw : facts)
        {
            if (!(raw instanceof JSONObject fact)) throw new ServiceException("案例裁定格式无效");
            String component = fact.getString("componentId");
            BigDecimal points;
            try { points = new BigDecimal(String.valueOf(fact.get("points"))); }
            catch (NumberFormatException e) { throw new ServiceException("案例扣分格式无效"); }
            if (component == null || !maximum.containsKey(component) || !seen.add(component)
                || (points.signum() != 0 && points.compareTo(maximum.get(component)) != 0))
                throw new ServiceException("缺环和无OA口头变更须分别按每例固定分值裁定");
        }
    }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void decideAnnual(Long reviewTaskId,List<Map<String,Object>> recordDecisions,String comment,
                             String correctionReason,Long rowRevision,String requestKey)
    {
        QcSampleReviewTask found=owned(reviewTaskId,false);
        QcTaskFreeze frozen=requiredFreeze(found.getFreezeId());
        QcWorkflowTask config=workflows.selectWorkflow(frozen.getTaskId());
        if(config==null || !"ANNUAL_COUNT".equals(config.getScoringMode()))
        { throw new ServiceException("该任务不是年度累计复核"); }
        var frozenRule=JSON.parseObject(frozen.getRuleSnapshotJson());
        if(frozenRule==null || frozenRule.getInteger("requiredCount")==null || frozenRule.getBigDecimal("missingPerRecord")==null
                || frozenRule.getBigDecimal("fullScore")==null || !Set.of("STAGE","FINAL").contains(frozenRule.getString("phase")))
        { throw new ServiceException("年度计分规则快照不完整"); }
        BigDecimal frozenFullScore=frozenRule.getBigDecimal("fullScore");
        if(requestKey==null || !requestKey.matches("[A-Za-z0-9_-]{16,64}") || rowRevision==null || rowRevision<0)
        { throw new ServiceException("复核请求或版本参数无效，请刷新后重试"); }
        comment=text(comment,"备注",1000);correctionReason=text(correctionReason,"更正原因",1000);
        if(recordDecisions==null)throw new ServiceException("请提供本轮需复核记录的裁定");
        TreeMap<Long,Map<String,Object>> requested=new TreeMap<>();
        for(var raw:recordDecisions)
        {
            if(raw==null)throw new ServiceException("记录裁定不能为空");
            Long recordId=number(raw.get("recordId")),subId=number(raw.get("subId"));
            if(recordId<=0 || subId<=0 || requested.containsKey(recordId))throw new ServiceException("记录裁定编号无效或重复");
            String conclusion=Objects.toString(raw.get("conclusion"),"扣分");
            if(!Set.of("通过","扣分").contains(conclusion))throw new ServiceException("记录复核结论无效");
            BigDecimal amount=null;
            if(!"通过".equals(conclusion))
            {
                try { amount=new BigDecimal(String.valueOf(raw.get("totalDeduct"))); }
                catch(RuntimeException e){throw new ServiceException("记录最终扣分格式无效");}
                if(amount.signum()<0 || amount.stripTrailingZeros().scale()>2 || amount.compareTo(frozenFullScore)>0)
                { throw new ServiceException("每条记录扣分须在0与事项满分之间，最多两位小数"); }
            }
            String reason=text(raw.get("deductReason")==null?null:String.valueOf(raw.get("deductReason")),"记录裁定理由",1000);
            if("扣分".equals(conclusion) && reason==null)throw new ServiceException("调整记录扣分必须说明理由");
            Map<String,Object> normalized=new LinkedHashMap<>();normalized.put("recordId",recordId);normalized.put("subId",subId);
            normalized.put("conclusion",conclusion);normalized.put("totalDeduct",amount==null?null:amount.stripTrailingZeros().toPlainString());
            normalized.put("deductReason",reason);requested.put(recordId,normalized);
            if(raw.get("componentFacts")!=null)normalized.put("componentFacts",JSON.parseArray(JSON.toJSONString(raw.get("componentFacts"))));
        }
        String requestHash=hash(JSONArray.of(reviewTaskId,new ArrayList<>(requested.values()),comment,correctionReason).toJSONString());
        // Same year fence as batch verdicts, followed by collection before review and record locks.
        verdicts.ensureYear(config.getAssessmentYear());var year=verdicts.lockYear(config.getAssessmentYear());
        tasks.selectTaskForUpdate(config.getCollectionTaskId());
        QcSampleReviewTask review=owned(reviewTaskId,true);
        if(!Objects.equals(found.getFreezeId(),review.getFreezeId()))throw new ServiceException("复核材料已变化，请刷新");
        var replay=verdicts.selectRequest(reviewTaskId,requestKey);
        if(replay!=null)
        {
            if(ShiroUtils.getUserId().equals(((Number)replay.get("reviewerId")).longValue()) && requestHash.equals(replay.get("requestHash")))return;
            throw new ServiceException("该复核请求标识已用于其他内容，请刷新后操作");
        }
        if(year==null || year.get("scoreFrozenAt")!=null)throw new ServiceException("本年度分数已冻结，不能更改裁定");
        if(!rowRevision.equals(review.getRowRevision()))throw new ServiceException("裁定结果已变化，请刷新后操作");
        if(!Set.of("PENDING","COMPLETED").contains(review.getStatus()))throw new ServiceException("该复核任务尚未分派");
        if("COMPLETED".equals(review.getStatus()) && correctionReason==null)throw new ServiceException("修改已完成的裁定须填写更正原因");
        var rows=annualMaterials.selectSnapshotRecords(frozen.getFreezeId());
        Set<Long> expected=new HashSet<>();List<Map<String,Object>> lines=new ArrayList<>();
        String annualRule=frozenRule.getJSONObject("recordRule").toJSONString();
        boolean componentAnnual=com.ca.report.it.util.QcScoreComponents.isV3(annualRule);
        boolean fixedAccountCaseReview = "F_V3_2026_ZHLC2".equals(tasks.selectTaskById(frozen.getTaskId()).getFormId());
        var contributions=new ArrayList<com.ca.report.it.util.QcScoreComponents.Contribution>();
        BigDecimal quality=BigDecimal.ZERO;
        for(var snapshot:rows)
        {
            Long recordId=number(snapshot.get("recordId")),subId=number(snapshot.get("subId"));
            var record=annualMaterials.selectRecordForUpdate(recordId);
            if(record==null || !Objects.equals(record.getCollectionTaskId(),config.getCollectionTaskId()))
            { throw new ServiceException("年度记录关联不完整"); }
            var prior=annualVerdicts.selectEffectiveRecordForUpdate(recordId,subId);
            if(prior!=null && !reviewTaskId.equals(number(prior.get("reviewTaskId"))))
            {
                quality=quality.add(new BigDecimal(String.valueOf(prior.get("recordDeduct"))));
                if(componentAnnual)
                {
                    if(prior.get("componentDetailJson")==null)throw new ServiceException("继承记录缺少有效分项裁定");
                    contributions.add(new com.ca.report.it.util.QcScoreComponents.Contribution("RECORD:"+recordId+":"+subId,String.valueOf(prior.get("componentDetailJson"))));
                }
                continue;
            }
            var sourceReview=annualMaterials.selectRecordReviewSourceForUpdate(recordId,subId);
            if(prior==null && sourceReview!=null && !reviewTaskId.equals(number(sourceReview.get("reviewTaskId"))))
            {
                // The earliest selected snapshot owns this exact version even while awaiting assignment/review.
                // A later task can review its new records without taking over or duplicating the earlier decision.
                quality=quality.add(new BigDecimal(String.valueOf(snapshot.get("initialDeduct"))));
                if(componentAnnual)contributions.add(new com.ca.report.it.util.QcScoreComponents.Contribution("RECORD:"+recordId+":"+subId,
                    com.ca.report.it.util.QcInitialScoring.evaluate(annualRule,frozenFullScore,JSON.parseObject(String.valueOf(snapshot.get("valuesJson"))),true).detailJson()));
                continue;
            }
            expected.add(recordId);var decision=requested.get(recordId);
            if(decision==null || !subId.equals(number(decision.get("subId"))))
            { throw new ServiceException("请逐条裁定本轮新增或未复核记录，不得改动继承的旧记录"); }
            if(!Objects.equals(record.getLatestSubId(),subId) || Boolean.TRUE.equals(record.getWithdrawn()))
            { throw new ServiceException("记录已有不同有效版本，不能裁定旧材料"); }
            if(record.getLockedReviewTaskId()!=null && !record.getLockedReviewTaskId().equals(reviewTaskId))
            { throw new ServiceException("该记录已经由其他复核任务定档，不能重复裁定"); }
            BigDecimal initial=new BigDecimal(String.valueOf(snapshot.get("initialDeduct")));
            BigDecimal amount="通过".equals(decision.get("conclusion"))?initial:new BigDecimal(String.valueOf(decision.get("totalDeduct")));
            String componentDetail=null;
            String recordRule=frozenRule.getJSONObject("recordRule").toJSONString();
            if(com.ca.report.it.util.QcScoreComponents.isV3(recordRule))
            {
                if("通过".equals(decision.get("conclusion")))
                {
                    if(decision.get("componentFacts")!=null)throw new ServiceException("通过记录不能同时替换分项");
                    componentDetail=com.ca.report.it.util.QcInitialScoring.evaluate(recordRule,frozenFullScore,JSON.parseObject(String.valueOf(snapshot.get("valuesJson"))),true).detailJson();
                }
                else
                {
                    var facts=(JSONArray)decision.get("componentFacts");
                    if (fixedAccountCaseReview) checkAccountCaseFacts(facts);
                    var calculated=com.ca.report.it.util.QcScoreComponents.normalizeDecision(recordRule,frozenFullScore,facts);
                    if(calculated.deductAmount().compareTo(amount)!=0)throw new ServiceException("记录总扣分与完整分项明细不一致");
                    componentDetail=calculated.detailJson();
                }
            }
            else if(decision.get("componentFacts")!=null)throw new ServiceException("旧记录不能混用新分项明细");
            if(amount.compareTo(initial)<0 && correctionReason==null)throw new ServiceException("降低记录初判扣分必须说明更正原因");
            Map<String,Object> line=new HashMap<>();line.put("recordId",recordId);line.put("subId",subId);
            line.put("recordDeduct",amount);line.put("reason",decision.get("deductReason"));lines.add(line);quality=quality.add(amount);
            line.put("componentDetailJson",componentDetail);
            if(componentAnnual)contributions.add(new com.ca.report.it.util.QcScoreComponents.Contribution("RECORD:"+recordId+":"+subId,componentDetail));
        }
        if(!expected.equals(requested.keySet()))throw new ServiceException("不能重复裁定继承的已审记录或传入其他记录");
        BigDecimal missing="FINAL".equals(frozenRule.getString("phase"))
                ?frozenRule.getBigDecimal("missingPerRecord").multiply(BigDecimal.valueOf(Math.max(0,frozenRule.getIntValue("requiredCount")-rows.size()))):BigDecimal.ZERO;
        BigDecimal total=quality.add(missing).min(frozenFullScore);
        String annualComponentDetail=null;
        if(componentAnnual)
        {
            int count="FINAL".equals(frozenRule.getString("phase"))?Math.max(0,frozenRule.getIntValue("requiredCount")-rows.size()):0;
            contributions.add(new com.ca.report.it.util.QcScoreComponents.Contribution("ANNUAL_QUANTITY",
                com.ca.report.it.util.QcComponentFacts.missingRecords(annualRule,frozenFullScore,count,frozenRule.getBigDecimal("missingPerRecord"))));
            var calculated=com.ca.report.it.util.QcScoreComponents.aggregate(com.ca.report.it.util.QcScoreComponents.scorePolicy(annualRule,frozenFullScore),contributions);
            total=calculated.deductAmount();annualComponentDetail=calculated.detailJson();
        }
        Map<String,Object> verdict=new HashMap<>();verdict.put("reviewTaskId",reviewTaskId);verdict.put("reviewerId",ShiroUtils.getUserId());
        verdict.put("rowRevision",rowRevision);verdict.put("nextRevision",Math.addExact(rowRevision,1L));
        verdict.put("conclusion","逐条复核");verdict.put("totalDeduct",total);verdict.put("deductReason","逐条材料裁定；已审结论继承，缺量按收口计算");
        verdict.put("comment",comment);verdict.put("correctionReason",correctionReason);verdict.put("requestKey",requestKey);
        verdict.put("requestHash",requestHash);verdict.put("previousVerdictId",review.getEffectiveVerdictId());
        Date now=Date.from(clock.instant());verdict.put("createdAt",now);
        verdict.put("componentDetailJson",annualComponentDetail);
        if(verdicts.insertVerdict(verdict)!=1)throw new ServiceException("年度裁定保存失败");
        for(var line:lines)
        {
            line.put("verdictId",verdict.get("verdictId"));
            if(annualVerdicts.insertLine(line)!=1)throw new ServiceException("记录裁定保存失败");
            var record=annualMaterials.selectRecordForUpdate(number(line.get("recordId")));
            if(record.getLockedReviewTaskId()==null && annualMaterials.lockRecord(record.getRecordId(),number(line.get("subId")),reviewTaskId,now)!=1)
            { throw new ServiceException("记录定档失败，请刷新后重试"); }
        }
        if(verdicts.applyVerdict(verdict)!=1)throw new ServiceException("年度裁定状态已变化，请刷新");
        yearService.beginSource(config.getAssessmentYear(), frozen.getTaskId(), "VERDICT", number(verdict.get("verdictId")));
        if(yearService.sourceAutomationEnabled(config.getAssessmentYear()))corrective.processSource(config.getAssessmentYear(),frozen.getTaskId(),"VERDICT",number(verdict.get("verdictId")));
    }

    private static String text(String value,String name,int max)
    {
        if(value==null || value.isBlank())return null;
        value=value.trim();if(value.length()>max)throw new ServiceException(name+"不能超过"+max+"字");return value;
    }
    private static Long number(Object value)
    {
        try { return new BigDecimal(String.valueOf(value)).longValueExact(); }
        catch (RuntimeException e) { throw new ServiceException("年度记录或版本编号无效"); }
    }
    private static String hash(String value)
    {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
