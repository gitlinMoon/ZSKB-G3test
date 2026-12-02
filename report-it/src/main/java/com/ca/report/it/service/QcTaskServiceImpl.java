package com.ca.report.it.service;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.mapper.QcTaskMapper;

/**
 * 填报任务 Service 实现
 */
@Service
public class QcTaskServiceImpl implements IQcTaskService
{
    @Autowired
    private QcTaskMapper taskMapper;

    @Autowired
    private QcScopeService scopeService;

    @Override
    public List<QcTask> selectTaskList(QcTask query)
    {
        applyScope(query);
        return taskMapper.selectTaskList(query);
    }

    @Override
    public QcTask selectTaskById(Long taskId)
    {
        QcTask task = taskMapper.selectTaskById(taskId);
        scopeService.checkTaskAccess(task);
        return task;
    }

    /** 按登录人身份收敛查询范围 */
    private void applyScope(QcTask query)
    {
        if (!scopeService.isGroupAdmin())
        {
            com.ca.report.it.domain.QcOrg org = scopeService.currentOrg();
            if (org == null)
            {
                query.setOrgId(-1L);
            }
            else
            {
                query.setOrgId(org.getOrgId());
            }
            if (!scopeService.hasRole(QcScopeService.ROLE_LEADER))
            {
                query.setAssigneeId(com.ruoyi.common.utils.ShiroUtils.getUserId());
                if (!scopeService.hasRole(QcScopeService.ROLE_FILLER)) { query.setOrgId(-1L); }
            }
        }
    }
}
