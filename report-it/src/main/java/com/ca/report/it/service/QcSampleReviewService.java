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
    @Autowired private QcWorkflowMapper workflows;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcAttachmentMapper attachments;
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
        Map<String,Map<String,Object>> orgs=new LinkedHashMap<>(),items=new LinkedHashMap<>();
        for(var row:mine)
        {
            String org=String.valueOf(row.get("orgCode")),item=String.valueOf(row.get("itemCode"));
            orgs.putIfAbsent(org,Map.of("orgCode",org,"orgName",Objects.toString(row.get("orgName"),"")));
            items.putIfAbsent(item,Map.of("code",item,"name",Objects.toString(row.get("itemName"),"")));
        }
        return Map.of("orgs",new ArrayList<>(orgs.values()),"items",new ArrayList<>(items.values()));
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
        data.put("formJson",frozen.getFormSnapshotJson());
        data.put("valuesJson",frozen.getValuesSnapshotJson()==null?"{}":frozen.getValuesSnapshotJson());
        data.put("initialDetailJson",frozen.getInitialDetailJson());
        data.put("periodLabel",QcPeriodLabels.label(task.getPeriodKey()));
        data.put("historical",historical);data.put("scoreFrozen",scoreFrozen);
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
        QcAttachment attachment=attachments.selectAttachmentsByBiz("submission",frozen.getFrozenSubId()).stream()
                .filter(a->Objects.equals(a.getAttId(),attId) && Objects.equals(a.getTaskId(),frozen.getTaskId()))
                .findFirst().orElseThrow(()->new UnauthorizedException("附件不属于获授权的冻结材料"));
        attachment.setFilePath(StringUtils.replaceOnce(attachment.getFilePath(),Constants.RESOURCE_PREFIX,RuoYiConfig.getProfile()));
        return attachment;
    }

    public QcAttachmentService.Preview previewAttachment(Long reviewTaskId,Long freezeId,Long attId)
    {
        QcAttachment attachment=resolveAttachment(reviewTaskId,freezeId,attId);
        return new QcAttachmentService.Preview(attachment,QcAttachmentPreview.contentType(attachment.getFilePath(),attachment.getFileName()));
    }

    @Transactional
    public void decide(Long reviewTaskId,String conclusion,BigDecimal deductAmount,String deductReason,String comment,
                       String correctionReason,Long rowRevision,String requestKey)
    {
        QcSampleReviewTask found=owned(reviewTaskId,false);
        QcTaskFreeze frozen=requiredFreeze(found.getFreezeId());
        QcWorkflowTask config=workflows.selectWorkflow(frozen.getTaskId());
        if(config==null)throw new ServiceException("复核任务配置缺失");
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
        if(total==null || total.signum()<0 || total.stripTrailingZeros().scale()>2
                || total.compareTo(config.getFullScoreSnapshot())>0)
        { throw new ServiceException("最终总扣分须在0与该事项满分之间，最多两位小数"); }
        if("扣分".equals(conclusion) && (deductReason==null || deductReason.isBlank()))
        { throw new ServiceException("调整最终总扣分必须填写理由"); }
        if(total.compareTo(frozen.getInitialDeduct())<0 && correctionReason==null)
        { throw new ServiceException("降低初判扣分必须填写更正原因"); }
        String requestHash=hash(JSONArray.of(reviewTaskId,conclusion,total.stripTrailingZeros().toPlainString(),
                deductReason,comment,correctionReason).toJSONString());
        var replay=verdicts.selectRequest(reviewTaskId,requestKey);
        if(replay!=null)
        {
            if(ShiroUtils.getUserId().equals(((Number)replay.get("reviewerId")).longValue()) && requestHash.equals(replay.get("requestHash")))return;
            throw new ServiceException("该复核请求已用于其他内容，请刷新后重新提交");
        }
        if(year==null || year.get("scoreFrozenAt")!=null)throw new ServiceException("本年度分数已冻结，不能修改裁定");
        if(!rowRevision.equals(review.getRowRevision()))throw new ServiceException("裁定结果已变化，请刷新后操作");
        if(!Set.of("PENDING","COMPLETED").contains(review.getStatus()))throw new ServiceException("任务尚未分派，不能裁定");
        if("COMPLETED".equals(review.getStatus()) && correctionReason==null)throw new ServiceException("修改已完成的裁定必须填写更正原因");
        Map<String,Object> verdict=new HashMap<>();verdict.put("reviewTaskId",reviewTaskId);verdict.put("reviewerId",ShiroUtils.getUserId());
        verdict.put("rowRevision",rowRevision);verdict.put("nextRevision",Math.addExact(rowRevision,1L));
        verdict.put("conclusion",conclusion);verdict.put("totalDeduct",total);verdict.put("deductReason",deductReason);
        verdict.put("comment",comment);verdict.put("correctionReason",correctionReason);verdict.put("requestKey",requestKey);
        verdict.put("requestHash",requestHash);verdict.put("previousVerdictId",review.getEffectiveVerdictId());
        verdict.put("createdAt",Date.from(clock.instant()));
        if(verdicts.insertVerdict(verdict)!=1 || verdicts.applyVerdict(verdict)!=1)
        { throw new ServiceException("裁定保存失败，请刷新后重试"); }
        // The freeze and legacy annual score remain immutable. New annual aggregation consumes this effective total.
    }

    private static String text(String value,String name,int max)
    {
        if(value==null || value.isBlank())return null;
        value=value.trim();if(value.length()>max)throw new ServiceException(name+"不能超过"+max+"字");return value;
    }
    private static String hash(String value)
    {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
