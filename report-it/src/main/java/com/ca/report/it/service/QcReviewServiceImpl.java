package com.ca.report.it.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.apache.shiro.authz.UnauthorizedException;
import com.ca.report.it.domain.QcReviewPageData;
import com.ca.report.it.mapper.QcOrgMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;
import com.ca.report.it.domain.QcSubmission;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.mapper.QcItemMapper;
import com.ca.report.it.mapper.QcSubmissionMapper;
import com.ca.report.it.mapper.QcTaskMapper;
import com.ca.report.it.domain.QcReview;
import com.ca.report.it.mapper.QcReviewMapper;

/**
 * 集团抽验复核：仅集团管理员可裁定，扣分进入年度得分明细
 */
@Service
public class QcReviewServiceImpl implements IQcReviewService
{
    @Autowired
    private QcReviewMapper reviewMapper;

    @Autowired
    private QcSubmissionMapper submissionMapper;

    @Autowired
    private QcTaskMapper taskMapper;

    @Autowired
    private QcItemMapper itemMapper;

    @Autowired
    private QcOrgMapper orgMapper;

    @Autowired
    private QcScopeService scopeService;

    @Autowired
    private IQcScoringService scoringService;
    @Autowired private QcSubmissionPolicy policy;
    @Autowired private QcTaskMessageService messageService;
    @Autowired private IQcSubmissionService materialService;
    @Autowired private com.ca.report.it.mapper.QcScoreDetailMapper scoreMapper;
    @Autowired private QcWorkflowService workflowService;

    private void checkReviewAccess()
    {
        // Legacy submission-wide review must not bypass dedicated system assignments.
        throw new UnauthorizedException("旧复核入口已停用，请从本人系统分派的抽样任务进入");
    }

    @Override
    public QcReviewPageData getReviewPageData()
    {
        checkReviewAccess();
        return new QcReviewPageData(orgMapper.selectEnabledOrgs(), itemMapper.selectEnabledItems());
    }

    @Override
    public List<Map<String, Object>> selectReviewList(Map<String, Object> params)
    {
        checkReviewAccess();
        validateFilters(params);
        return decorate(reviewMapper.selectReviewList(params));
    }

    @Override
    public List<Map<String, Object>> selectReviewPage(Map<String, Object> params)
    {
        checkReviewAccess();
        validateFilters(params);
        com.ruoyi.common.utils.PageUtils.startPage();
        return decorate(reviewMapper.selectReviewList(params));
    }

    private void validateFilters(Map<String,Object> params)
    {
        Object q=params.get("q"),level=params.get("autoLevel");
        if(q!=null&&!java.util.Set.of("","all","scored","pending","resubmit","submitted","sampled","done","automatic").contains(String.valueOf(q)))
        { throw new ServiceException("复核范围无效"); }
        if(level!=null&&!java.util.Set.of("","A","B").contains(String.valueOf(level)))
        { throw new ServiceException("事项级别无效"); }
    }

    @Override
    public Map<String,Object> getReviewMaterial(Long subId)
    {
        checkReviewAccess();
        var sub=submissionMapper.selectSubmissionById(subId);
        if(sub==null)throw new ServiceException("提交记录不存在");
        if (workflowService.window(sub.getTaskId()) != null)
        { throw new ServiceException("新流程材料只能从系统分派的抽样复核任务查看和裁定"); }
        var data=materialService.getFillData(sub.getTaskId(),subId,false);
        var task=(QcTask)data.get("task");
        var latest=submissionMapper.selectSubmissionByTaskId(sub.getTaskId());
        boolean canReview=latest!=null&&subId.equals(latest.getSubId())&&QcSubmissionPolicy.pending(sub);
        boolean canCorrect=latest!=null&&subId.equals(latest.getSubId())&&java.util.Set.of("自动计分","复核通过","复核扣分","已打回").contains(sub.getStatus());
        boolean canReturn=canReview||canCorrect;String reason="";
        if(!canReview&&!canCorrect)reason="本轮为历史记录或已撤回，仅供查看；请处理当前轮材料。";
        else try { policy.checkReturn(task); }
        catch(ServiceException e){canReturn=false;reason=e.getMessage();}
        data.put("canCorrect",canCorrect);data.put("correctionRequestKey",java.util.UUID.randomUUID().toString());
        data.put("canReview",canReview);data.put("canReturn",canReturn);data.put("reviewUnavailableReason",reason);
        return data;
    }

    private List<Map<String,Object>> decorate(List<Map<String,Object>> rows)
    {
        for (var row : rows)
        {
            row.put("periodLabel",com.ca.report.it.util.QcPeriodLabels.label((String)row.get("periodKey")));
            QcTask task = new QcTask();
            task.setPeriodKey(String.valueOf(row.get("periodKey")));
            task.setDueDate((java.util.Date)row.get("dueDate"));
            boolean allowed = "已提交".equals(row.get("subStatus")) || "待复核".equals(row.get("subStatus"));
            try { policy.checkReturn(task); }
            catch (ServiceException e) { allowed=false; }
            row.put("canReturn",allowed);
        }
        return rows;
    }

    @Override
    @Transactional
    public void confirm(Long subId, String conclusion, BigDecimal deductAmount, String deductReason, String comment)
    {
        confirm(subId, conclusion, deductAmount, deductReason, comment, false, null, null);
    }

    @Override
    @Transactional
    public void confirm(Long subId, String conclusion, BigDecimal deductAmount, String deductReason, String comment,
                        boolean returnForCorrection, String returnReason, String correctionRequirement)
    {
        adjudicate(subId,conclusion,deductAmount,deductReason,comment,returnForCorrection,returnReason,correctionRequirement,null,null,null);
    }

    @Override
    @Transactional
    public void correct(Long subId,String conclusion,BigDecimal deductAmount,String deductReason,String comment,
                        boolean returnForCorrection,String returnReason,String correctionRequirement,
                        String correctionReason,Long rowRevision,String requestKey)
    {
        checkReviewAccess();
        correctionReason=requiredText(correctionReason,"更正原因",1000);
        if(rowRevision==null||rowRevision<0)throw new ServiceException("更正版本无效，请刷新材料页面");
        if(requestKey==null||!requestKey.matches("[A-Za-z0-9_-]{16,64}"))throw new ServiceException("更正请求标识无效，请刷新页面");
        adjudicate(subId,conclusion,deductAmount,deductReason,comment,returnForCorrection,returnReason,correctionRequirement,correctionReason,rowRevision,requestKey);
    }

    private void adjudicate(Long subId,String conclusion,BigDecimal deductAmount,String deductReason,String comment,
                            boolean returnForCorrection,String returnReason,String correctionRequirement,
                            String correctionReason,Long rowRevision,String requestKey)
    {
        checkReviewAccess();
        boolean correction=correctionReason!=null;
        if (subId == null || subId <= 0) { throw new ServiceException("请选择有效的提交记录"); }
        if (returnForCorrection)
        {
            returnReason = requiredText(returnReason, "打回原因", 1000);
            correctionRequirement = requiredText(correctionRequirement, "补正要求", 1000);
        }
        if ((deductReason != null && deductReason.length() > 512) || (comment != null && comment.length() > 512))
        { throw new ServiceException("扣分理由及备注各不能超过512字"); }
        if (!"通过".equals(conclusion) && !"扣分".equals(conclusion))
        {
            throw new ServiceException("复核结论非法");
        }
        QcSubmission found = submissionMapper.selectSubmissionById(subId);
        if (found == null)
        {
            throw new ServiceException("提交记录不存在");
        }
        // Same task lock as submit/withdraw; then perform a current read of the version.
        QcTask task = taskMapper.selectTaskForUpdate(found.getTaskId());
        if (workflowService.lockedWindow(task.getTaskId()) != null)
        { throw new ServiceException("新流程材料不能通过旧复核入口裁定"); }
        String requestHash=null;
        if(correction)
        {
            var content=com.alibaba.fastjson2.JSONArray.of(subId,conclusion,
                deductAmount==null?null:deductAmount.stripTrailingZeros().toPlainString(),deductReason,comment,
                returnForCorrection,returnReason,correctionRequirement,correctionReason);
            try { requestHash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(content.toJSONString().getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
            catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
            var replay=reviewMapper.selectCorrectionRequest(subId,requestKey);
            if(replay!=null)
            {
                if(((Number)replay.get("reviewerId")).longValue()==ShiroUtils.getUserId()&&requestHash.equals(replay.get("requestHash")))return;
                throw new ServiceException("该更正请求已用于其他内容，请刷新后重新操作");
            }
            if(!rowRevision.equals(task.getRowRevision()))throw new ServiceException("材料状态或结果已变化，请刷新后再更正");
        }
        QcSubmission latest = submissionMapper.selectLatestForUpdate(found.getTaskId());
        QcSubmission sub = submissionMapper.selectSubmissionForUpdate(subId);
        if (latest == null || !subId.equals(latest.getSubId()))
        { throw new ServiceException("该提交已不是当前版本，请刷新复核列表"); }
        if(correction)
        {
            if(!java.util.Set.of("自动计分","复核通过","复核扣分","已打回").contains(sub.getStatus()))
            { throw new ServiceException("仅当前已判分材料可更正；待审材料请正常复核"); }
        }
        else if (!QcSubmissionPolicy.pending(sub))
        { throw new ServiceException("该提交已复核完成，不可重复裁定；如需修改请使用结果更正"); }
        if (returnForCorrection) { policy.checkReturn(task); }
        if ("扣分".equals(conclusion))
        {
            if (deductAmount == null || deductAmount.compareTo(BigDecimal.ZERO) <= 0)
            {
                throw new ServiceException("扣分结论必须填写大于0的扣分值");
            }
            if (deductAmount.stripTrailingZeros().scale() > 2)
            { throw new ServiceException("扣分值最多保留两位小数"); }
            if (deductReason == null || deductReason.isBlank())
            {
                throw new ServiceException("扣分结论必须填写扣分理由");
            }
        }
        var item = itemMapper.selectItemForUpdate(task.getItemId());
        if (sub.getRuleSnapshotJson() != null)
        { item = com.alibaba.fastjson2.JSON.parseObject(sub.getRuleSnapshotJson(), com.ca.report.it.domain.QcItem.class); }
        if (deductAmount != null && deductAmount.compareTo(item.getScore()) > 0)
        { throw new ServiceException("扣分不能超过该事项满分"); }

        QcReview r = new QcReview();
        if(correction)
        {
            var before=new com.alibaba.fastjson2.JSONObject();
            before.put("submissionStatus",sub.getStatus());before.put("rowRevision",task.getRowRevision());
            before.put("itemFullScore",item.getScore());before.put("periodKey",task.getPeriodKey());
            var score=scoreMapper.selectByOrgItemYear(task.getOrgId(),task.getItemId(),Integer.valueOf(task.getPeriodKey().substring(0,4)));
            before.put("annualScore",score==null?null:score.getFinalScore());
            var entries=new com.alibaba.fastjson2.JSONArray();
            if(score!=null&&score.getDeductJson()!=null)for(Object raw:com.alibaba.fastjson2.JSON.parseArray(score.getDeductJson()))
            {
                var entry=(com.alibaba.fastjson2.JSONObject)raw;
                if(task.getPeriodKey().equals(entry.getString("period")))entries.add(entry);
            }
            before.put("periodDeductions",entries);
            r.setActionType("correction");r.setCorrectionReason(correctionReason);r.setRequestKey(requestKey);r.setRequestHash(requestHash);
            // Prior review history is already immutable in its own rows, keep IDs instead of recursively copying snapshots.
            before.put("reviewIds",reviewMapper.selectSubmissionReviews(subId).stream().map(v->v.get("reviewId")).toList());
            r.setBeforeResultJson(before.toJSONString());
        }
        r.setSubId(subId);
        r.setReviewerId(ShiroUtils.getUserId());
        r.setConclusion(conclusion);
        r.setDeductAmount("扣分".equals(conclusion) ? deductAmount : BigDecimal.ZERO);
        r.setDeductReason(deductReason);
        r.setComment(comment);
        r.setReturnForCorrection(returnForCorrection);
        r.setReturnReason(returnForCorrection ? returnReason : null);
        r.setCorrectionRequirement(returnForCorrection ? correctionRequirement : null);
        reviewMapper.insertReview(r);

        QcSubmission us = new QcSubmission();
        us.setSubId(subId);
        us.setStatus(returnForCorrection ? "已打回" : ("扣分".equals(conclusion) ? "复核扣分" : "复核通过"));
        submissionMapper.updateSubmissionStatus(us);

        QcTask tu = new QcTask();
        tu.setTaskId(task.getTaskId());
        tu.setStatus(returnForCorrection ? "待重报" : "已计分");
        taskMapper.updateTaskStatus(tu);

        scoringService.scoreOnReview(task, sub, "扣分".equals(conclusion) ? deductAmount : BigDecimal.ZERO, deductReason);
        if (returnForCorrection) { messageService.recordReturn(task, sub, r); }
    }

    private String requiredText(String value, String name, int max)
    {
        if (value == null || value.isBlank()) { throw new ServiceException("请填写" + name); }
        if (value.trim().length() > max) { throw new ServiceException(name + "不能超过" + max + "字"); }
        return value.trim();
    }
}
