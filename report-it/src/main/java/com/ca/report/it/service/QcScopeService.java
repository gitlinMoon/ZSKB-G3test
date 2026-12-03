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
 * 集团看全部；负责人按机构leader_id授权多家机构；填写人按部门及授派任务授权。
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

    /** Managed institutions are explicitly assigned, never inferred from a leader's department. */
    public java.util.List<QcOrg> managedOrgs()
    {
        if (isGroupAdmin()) { return orgMapper.selectEnabledOrgs(); }
        if (!hasRole(ROLE_LEADER)) { return java.util.Collections.emptyList(); }
        return orgMapper.selectManagedOrgs(ShiroUtils.getUserId());
    }

    public boolean canManageOrg(Long orgId)
    { return orgId != null && (isGroupAdmin() || managedOrgs().stream().anyMatch(o -> orgId.equals(o.getOrgId()))); }

    public boolean canReadOrg(Long orgId)
    {
        if (isGroupAdmin()) { return true; }
        if (hasRole(ROLE_LEADER)) { return canManageOrg(orgId); }
        QcOrg own=currentOrg();
        return hasRole(ROLE_FILLER) && own!=null && own.getOrgId().equals(orgId);
    }

    public java.util.List<Long> managedOrgIds()
    {
        var ids=managedOrgs().stream().map(QcOrg::getOrgId).collect(java.util.stream.Collectors.toList());
        return ids.isEmpty() ? java.util.List.of(-1L) : ids;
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
        if (hasRole(ROLE_LEADER))
        {
            if(canManageOrg(task.getOrgId())) { return; }
            throw new ServiceException("无权访问该填报任务");
        }
        QcOrg org = currentOrg();
        if (org == null || !org.getOrgId().equals(task.getOrgId()))
        { throw new ServiceException("无权访问该填报任务"); }
        if (!hasRole(ROLE_FILLER) || !ShiroUtils.getUserId().equals(task.getAssigneeId()))
        { throw new ServiceException("仅可访问分配给自己的填报任务"); }
    }

    /** 台账与其证据使用同一读取边界。维护、审核权限另由业务入口检查。 */
    public void checkLedgerAccess(QcZgzl ledger)
    {
        if (ledger == null) { throw new ServiceException("整改条目不存在"); }
        if (isGroupAdmin()) { return; }
        if (hasRole(ROLE_LEADER))
        {
            if(canManageOrg(ledger.getOrgId())) { return; }
            throw new ServiceException("无权访问该整改条目");
        }
        QcOrg org = currentOrg();
        if (org == null || !org.getOrgId().equals(ledger.getOrgId()))
        { throw new ServiceException("无权访问该整改条目"); }
        if (!hasRole(ROLE_FILLER) || !ShiroUtils.getUserId().equals(ledger.getOwnerId()))
        { throw new ServiceException("仅可访问分配给自己的整改条目"); }
    }
}
