package com.ca.report.it.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.ruoyi.common.utils.ShiroUtils;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.mapper.QcOrgMapper;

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
}
