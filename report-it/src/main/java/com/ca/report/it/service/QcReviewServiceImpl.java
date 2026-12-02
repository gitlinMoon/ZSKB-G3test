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
import com.ruoyi.common.utils.StringUtils;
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
        return reviewMapper.selectReviewList(params);
    }

    @Override
    @Transactional
    public void confirm(Long subId, String conclusion, BigDecimal deductAmount, String deductReason, String comment)
    {
        checkReviewAccess();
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
        if ("扣分".equals(conclusion))
        {
            if (deductAmount == null || deductAmount.compareTo(BigDecimal.ZERO) <= 0)
            {
                throw new ServiceException("扣分结论必须填写大于0的扣分值");
            }
            if (StringUtils.isEmpty(deductReason))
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
        reviewMapper.insertReview(r);

        QcSubmission us = new QcSubmission();
        us.setSubId(subId);
        us.setStatus("扣分".equals(conclusion) ? "复核扣分" : "复核通过");
        submissionMapper.updateSubmissionStatus(us);

        QcTask tu = new QcTask();
        tu.setTaskId(task.getTaskId());
        tu.setStatus("已计分");
        taskMapper.updateTaskStatus(tu);

        scoringService.scoreOnReview(task, sub, "扣分".equals(conclusion) ? deductAmount : BigDecimal.ZERO, deductReason);
    }
}
