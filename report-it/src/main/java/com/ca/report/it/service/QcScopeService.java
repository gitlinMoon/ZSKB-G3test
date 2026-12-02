package com.ca.report.it.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.ruoyi.common.utils.ShiroUtils;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.domain.QcZgzl;
import com.ca.report.it.mapper.QcOrgMapper;
import com.ruoyi.common.exception.ServiceException;

/**
 * 质控数据权限：集团管理员看全部；机构角色按登录人所在部门（qc_it_org.dept_id）限定本机构。
 */
@Service("qcScopeService")
public class QcScopeService
{
    public static final String ROLE_ADMIN = "qc_admin";
    public static final String ROLE_LEADER = "qc_leader";
    public static final String ROLE_FILLER = "qc_filler";

    @Autowired
    private QcOrgMapper orgMapper;

    public boolean isGroupAdmin()
    {
        SysUser user = ShiroUtils.getSysUser();
        return user != null && (user.isAdmin() || ShiroUtils.getSubject().hasRole(ROLE_ADMIN));
    }

    public boolean hasRole(String roleKey)
    {
        return ShiroUtils.getSubject().hasRole(roleKey);
    }

    /** 登录人所在机构；集团侧部门（无映射）返回 null */
    public QcOrg currentOrg()
    {
        SysUser user = ShiroUtils.getSysUser();
        if (user == null || user.getDeptId() == null)
        {
            return null;
        }
        return orgMapper.selectOrgByDeptId(user.getDeptId());
    }

    /** 机构负责人可代办本机构全部任务；填写人仅可访问本人授派任务。 */
    public void checkTaskAccess(QcTask task)
    {
        if (task == null) { throw new ServiceException("任务不存在"); }
        if (isGroupAdmin()) { return; }
        QcOrg org = currentOrg();
        if (org == null || !org.getOrgId().equals(task.getOrgId()))
        { throw new ServiceException("无权访问该填报任务"); }
        if (hasRole(ROLE_LEADER)) { return; }
        if (!hasRole(ROLE_FILLER) || !ShiroUtils.getUserId().equals(task.getAssigneeId()))
        { throw new ServiceException("仅可访问分配给自己的填报任务"); }
    }

    /** 台账与其证据使用同一读取边界。维护、审核权限另由业务入口检查。 */
    public void checkLedgerAccess(QcZgzl ledger)
    {
        if (ledger == null) { throw new ServiceException("整改条目不存在"); }
        if (isGroupAdmin()) { return; }
        QcOrg org = currentOrg();
        if (org == null || !org.getOrgId().equals(ledger.getOrgId()))
        { throw new ServiceException("无权访问该整改条目"); }
        if (hasRole(ROLE_LEADER)) { return; }
        if (!hasRole(ROLE_FILLER) || !ShiroUtils.getUserId().equals(ledger.getOwnerId()))
        { throw new ServiceException("仅可访问分配给自己的整改条目"); }
    }
}
