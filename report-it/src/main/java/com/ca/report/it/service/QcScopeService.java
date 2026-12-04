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
 * 系统运维、专职复核和机构填报分别授权；复核身份不得继承其他业务角色权限。
 */
@Service("qcScopeService")
public class QcScopeService
{
    /** Existing role key is retained for dedicated reviewers; it no longer means global administration. */
    public static final String ROLE_OPS = "qc_ops";
    public static final String ROLE_REVIEWER = "qc_admin";
    public static final String ROLE_ADMIN = ROLE_REVIEWER;
    public static final String ROLE_LEADER = "qc_leader";
    public static final String ROLE_FILLER = "qc_filler";

    @Autowired
    private QcOrgMapper orgMapper;
    @Autowired private com.ruoyi.system.service.ISysRoleService roleService;

    public boolean isSystemAdmin()
    {
        SysUser user = ShiroUtils.getSysUser();
        if (user == null) { return false; }
        if (user.isAdmin()) { return true; }
        var roles = roleService.selectRoleKeys(user.getUserId());
        return roles.contains(ROLE_OPS) && !roles.contains(ROLE_REVIEWER);
    }

    /** Compatibility name used by configuration/diagnostic reads; never grants reviewer access. */
    public boolean isGroupAdmin() { return isSystemAdmin(); }

    public boolean isReviewer()
    {
        SysUser user = ShiroUtils.getSysUser();
        // Read active role membership afresh: a stale Shiro cache must not restore mixed-role authority.
        return user != null && !user.isAdmin() && roleService.selectRoleKeys(user.getUserId()).contains(ROLE_REVIEWER);
    }

    public void checkReviewRole()
    {
        if (!isReviewer())
        { throw new org.apache.shiro.authz.UnauthorizedException("仅专职复核管理员可处理系统分派的复核任务"); }
    }

    /** Reviewer takes precedence even if an account was also assigned a leader/filler role. */
    public void checkNonReviewAccess()
    {
        if (isReviewer())
        { throw new org.apache.shiro.authz.UnauthorizedException("复核管理员仅可访问本人分派的复核任务，请从复核任务入口操作"); }
    }

    /** Operators may inspect data for maintenance but cannot submit material for institutions. */
    public void checkTaskWriteAccess(QcTask task)
    {
        checkNonReviewAccess();
        if (isSystemAdmin()) { throw new ServiceException("系统管理员不参与材料填报，请使用机构负责人或填写人账号"); }
        checkTaskAccess(task);
    }

    public boolean hasRole(String roleKey)
    {
        return ShiroUtils.getSubject().hasRole(roleKey);
    }

    /** Managed institutions are explicitly assigned, never inferred from a leader's department. */
    public java.util.List<QcOrg> managedOrgs()
    {
        if (isReviewer()) { return java.util.Collections.emptyList(); }
        if (isGroupAdmin()) { return orgMapper.selectEnabledOrgs(); }
        if (!hasRole(ROLE_LEADER)) { return java.util.Collections.emptyList(); }
        return orgMapper.selectManagedOrgs(ShiroUtils.getUserId());
    }

    public boolean canManageOrg(Long orgId)
    { return !isReviewer() && orgId != null && (isGroupAdmin() || managedOrgs().stream().anyMatch(o -> orgId.equals(o.getOrgId()))); }

    public boolean canReadOrg(Long orgId)
    {
        if (isReviewer()) { return false; }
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
        checkNonReviewAccess();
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
        checkNonReviewAccess();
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
