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

    private void checkReviewAccess()
    {
        if (!scopeService.isGroupAdmin())
        {
            throw new UnauthorizedException("Group quality-control administrator required");
        }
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
        return decorate(reviewMapper.selectReviewList(params));
    }

    @Override
    public List<Map<String, Object>> selectReviewPage(Map<String, Object> params)
    {
        checkReviewAccess();
        com.ruoyi.common.utils.PageUtils.startPage();
        return decorate(reviewMapper.selectReviewList(params));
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
        checkReviewAccess();
        if (subId == null || subId <= 0) { throw new ServiceException("请选择有效的提交记录"); }
        if (returnForCorrection)
        {
            returnReason = requiredText(returnReason, "打回原因", 1000);
            correctionRequirement = requiredText(correctionRequirement, "补正要求", 1000);
        }
        if (deductReason != null && deductReason.length() > 512 || comment != null && comment.length() > 512)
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
        QcSubmission latest = submissionMapper.selectLatestForUpdate(found.getTaskId());
        QcSubmission sub = submissionMapper.selectSubmissionForUpdate(subId);
        if (latest == null || !subId.equals(latest.getSubId()))
        { throw new ServiceException("该提交已不是当前版本，请刷新复核列表"); }
        if (!"已提交".equals(sub.getStatus()) && !"待复核".equals(sub.getStatus()))
        {
            throw new ServiceException("该提交已复核完成，不可重复裁定");
        }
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
