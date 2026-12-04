package com.ca.report.it.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.ca.report.it.domain.QcReview;
import com.ca.report.it.domain.QcSubmission;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.mapper.QcTaskMapper;
import com.ca.report.it.mapper.QcTaskMessageMapper;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.PageUtils;
import com.ruoyi.common.utils.ShiroUtils;

/** Station messages are immutable return events; reading one never completes a task. */
@Service
public class QcTaskMessageService
{
    @Autowired private QcTaskMessageMapper mapper;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcScopeService scope;
    @Autowired private QcSubmissionPolicy policy;

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordReturn(QcTask task, QcSubmission sub, QcReview review)
    {
        Map<String, Object> message = new HashMap<>();
        message.put("taskId",task.getTaskId()); message.put("subId",sub.getSubId());
        message.put("reviewId",review.getReviewId()); message.put("recipientAtIssue",task.getAssigneeId());
        message.put("createdBy",ShiroUtils.getUserId());
        mapper.insertMessage(message);
    }

    public List<Map<String,Object>> selectMessages(boolean unread, boolean paged)
    { return selectMessages(unread,paged,null); }

    public List<Map<String,Object>> selectMessages(boolean unread, boolean paged, Long orgId)
    {
        scope.checkNonReviewAccess();
        Map<String,Object> query = new HashMap<>();
        query.put("userId",ShiroUtils.getUserId()); query.put("unread",unread);
        query.put("orgId",orgId);
        if (!scope.isGroupAdmin())
        {
            if(scope.hasRole(QcScopeService.ROLE_LEADER)) { query.put("managedOrgIds",scope.managedOrgIds()); }
            else {
            var org = scope.currentOrg();
            query.put("orgId",org == null ? -1L : org.getOrgId());
            if (!scope.hasRole(QcScopeService.ROLE_LEADER))
            {
                query.put("assigneeId",ShiroUtils.getUserId());
                if (!scope.hasRole(QcScopeService.ROLE_FILLER)) { query.put("orgId",-1L); }
            }
            }
        }
        // Start pagination after scope lookups, not before them.
        if (paged) { PageUtils.startPage(); }
        var rows = mapper.selectMessages(query);
        rows.forEach(this::decorate);
        return rows;
    }

    @Transactional
    public void markRead(Long messageId)
    {
        var message = mapper.selectMessage(messageId,ShiroUtils.getUserId());
        if (message == null) { throw new ServiceException("提醒不存在"); }
        // Serialize with reassignment; an old assignee cannot read after reassignment.
        var task = tasks.selectTaskForUpdate(((Number)message.get("taskId")).longValue());
        scope.checkTaskAccess(task);
        mapper.markRead(messageId,ShiroUtils.getUserId());
    }

    private void decorate(Map<String,Object> message)
    {
        message.put("periodLabel",com.ca.report.it.util.QcPeriodLabels.label((String)message.get("periodKey")));
        long source = ((Number)message.get("sourceVersion")).longValue();
        long latest = ((Number)message.get("latestVersion")).longValue();
        String status = String.valueOf(message.get("latestStatus"));
        String progress;
        if (latest == source && java.util.Set.of("复核通过","复核扣分","自动计分").contains(status)) { progress="本轮结果已更正，补正要求已取消"; }
        else if (latest > source && ("已提交".equals(status) || "待复核".equals(status))) { progress="已重报待复核"; }
        else if (latest > source && "已撤回".equals(status)) { progress="重报已撤回，待重新提交"; }
        else if (latest > source && "已打回".equals(status)) { progress="新一轮已打回，请查看最新要求"; }
        else if (latest > source) { progress="新一轮已裁定"; }
        else { progress="待补正重报"; }
        var task = tasks.selectTaskById(((Number)message.get("taskId")).longValue());
        boolean canSubmit = false;
        try
        {
            var sub = new QcSubmission(); sub.setStatus(status);
            policy.checkSubmit(task,sub); canSubmit=true;
        }
        catch (ServiceException e)
        {
            if ((latest == source && "已打回".equals(status)) || "已撤回".equals(status)) { progress="已截止，保留本轮裁定"; }
        }
        // A settled old reminder must not suggest that correction is still required.
        boolean needsCorrection = (latest == source && "已打回".equals(status)) || "已撤回".equals(status);
        message.put("progress",progress); message.put("canSubmit",canSubmit && needsCorrection);
    }
}
