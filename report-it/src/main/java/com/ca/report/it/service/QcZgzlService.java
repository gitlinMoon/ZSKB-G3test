package com.ca.report.it.service;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.ruoyi.common.exception.ServiceException;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.domain.QcZgzl;
import com.ca.report.it.mapper.QcAssignmentMapper;
import com.ca.report.it.mapper.QcOrgMapper;
import com.ca.report.it.mapper.QcZgzlMapper;

/**
 * 整改台账：在线维护，实时批次不生成填报任务（M2-6 汇总时按 ledger 规则计分）。
 * 集团管理员与机构负责人可维护本权限范围内台账；填写人只读。
 */
@Service
public class QcZgzlService
{
    @Autowired
    private QcZgzlMapper zgzlMapper;

    @Autowired
    private QcOrgMapper orgMapper;

    @Autowired
    private QcAssignmentMapper assignmentMapper;

    @Autowired
    private QcScopeService scopeService;
    @Autowired private QcYearService yearService;
    @Autowired(required=false) private java.time.Clock clock=java.time.Clock.systemUTC();

    public List<QcZgzl> selectZgzlList(QcZgzl query)
    {
        applyScope(query);
        return zgzlMapper.selectZgzlList(query);
    }

    public List<QcZgzl> selectZgzlPage(QcZgzl query)
    {
        applyScope(query);
        com.ruoyi.common.utils.PageUtils.startPage();
        return zgzlMapper.selectZgzlList(query);
    }

    private void applyScope(QcZgzl query)
    {
        scopeService.checkNonReviewAccess();
        query.setManagedOrgIds(null);
        if (!scopeService.isGroupAdmin())
        {
            if(scopeService.hasRole(QcScopeService.ROLE_LEADER)) { query.setManagedOrgIds(scopeService.managedOrgIds()); return; }
            QcOrg org = scopeService.currentOrg();
            query.setOrgId(org == null ? -1L : org.getOrgId());
            if (!scopeService.hasRole(QcScopeService.ROLE_LEADER))
            {
                query.setOwnerId(com.ruoyi.common.utils.ShiroUtils.getUserId());
                if (!scopeService.hasRole(QcScopeService.ROLE_FILLER)) { query.setOrgId(-1L); }
            }
        }
    }

    /** 新增条目；集团侧必须指定机构，机构侧锁定本机构 */
    public Long add(Map<String, Object> body)
    {
        checkLegacyWrite();
        Long orgId = resolveOrg(body);
        QcZgzl z = new QcZgzl();
        z.setOrgId(orgId);
        z.setSource(str(body.get("source")));
        z.setProblem(str(body.get("problem")));
        z.setMeasure(str(body.get("measure")));
        z.setOwnerId(longOf(body.get("ownerId")));
        z.setDueDate(dateOf(body.get("dueDate")));
        z.setStatus("整改中");
        if (z.getProblem() == null || z.getProblem().isEmpty())
        {
            throw new ServiceException("问题描述不能为空");
        }
        zgzlMapper.insertZgzl(z);
        return z.getZgzlId();
    }

    public void edit(Map<String, Object> body)
    {
        checkLegacyWrite();
        Long zgzlId = longOf(body.get("zgzlId"));
        QcZgzl z = zgzlMapper.selectZgzlById(zgzlId);
        if (z == null)
        {
            throw new ServiceException("整改条目不存在");
        }
        checkManageScope(z.getOrgId());
        if (!"整改中".equals(z.getStatus()))
        {
            throw new ServiceException("已闭环条目不可编辑（时限改动会影响超期判定）");
        }
        QcZgzl upd = new QcZgzl();
        upd.setZgzlId(zgzlId);
        upd.setSource(str(body.get("source")));
        upd.setProblem(str(body.get("problem")));
        upd.setMeasure(str(body.get("measure")));
        upd.setOwnerId(longOf(body.get("ownerId")));
        upd.setDueDate(dateOf(body.get("dueDate")));
        zgzlMapper.updateZgzl(upd);
    }

    /** 闭环：登记验证情况与闭环日期 */
    public void close(Map<String, Object> body)
    {
        checkLegacyWrite();
        Long zgzlId = longOf(body.get("zgzlId"));
        QcZgzl z = zgzlMapper.selectZgzlById(zgzlId);
        if (z == null)
        {
            throw new ServiceException("整改条目不存在");
        }
        checkManageScope(z.getOrgId());
        if (!"整改中".equals(z.getStatus()))
        {
            throw new ServiceException("该条目已闭环，无需重复操作");
        }
        QcZgzl upd = new QcZgzl();
        upd.setZgzlId(zgzlId);
        upd.setStatus("已闭环");
        upd.setVerify(str(body.get("verify")));
        Date closedAt = dateOf(body.get("closedAt"));
        upd.setClosedAt(closedAt == null ? new Date() : closedAt);
        zgzlMapper.updateZgzl(upd);
    }

    /** 台账弹层的填写人下拉：本机构部门用户 */
    public List<Map<String, Object>> owners(Long orgId)
    {
        checkManageScope(orgId);
        QcOrg org = orgMapper.selectOrgById(orgId);
        return org.getDeptId() == null ? java.util.Collections.emptyList() : assignmentMapper.selectUsersByDept(org.getDeptId());
    }

    /** 登录人可维护的机构范围：集团→启用机构；负责人→本机构；填写人→无 */
    public List<QcOrg> manageableOrgs()
    {
        scopeService.checkNonReviewAccess();
        if (scopeService.isGroupAdmin())
        {
            return orgMapper.selectEnabledOrgs();
        }
        return scopeService.managedOrgs();
    }

    private Long resolveOrg(Map<String, Object> body)
    {
        Long orgId=longOf(body.get("orgId"));
        if(orgId==null) { throw new ServiceException("请选择所属机构"); }
        checkManageScope(orgId);
        return orgId;
    }

    private void checkManageScope(Long orgId)
    {
        scopeService.checkNonReviewAccess();
        if (scopeService.isSystemAdmin())
        { throw new ServiceException("系统管理员仅可查看整改台账，台账维护由机构负责人操作"); }
        if (!scopeService.hasRole(QcScopeService.ROLE_LEADER) || !scopeService.canManageOrg(orgId))
        {
            throw new ServiceException("无权操作其他机构的整改条目");
        }
    }

    private String str(Object v)
    {
        return v == null ? null : String.valueOf(v);
    }

    private void checkLegacyWrite()
    {
        scopeService.checkNonReviewAccess();
        int year=java.time.LocalDate.now(clock.withZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE)).getYear();
        if(yearService.hasDynamicPlan(year))
        { throw new ServiceException("本年度已启用自动整改，请从整改任务提交材料；旧台账保留历史查看，不再手动新增或确认闭环"); }
    }

    private Long longOf(Object v)
    {
        if (v == null || String.valueOf(v).isEmpty())
        {
            return null;
        }
        return Long.valueOf(String.valueOf(v));
    }

    private Date dateOf(Object v)
    {
        if (v == null || String.valueOf(v).isEmpty())
        {
            return null;
        }
        try
        {
            return new SimpleDateFormat("yyyy-MM-dd").parse(String.valueOf(v));
        }
        catch (ParseException e)
        {
            throw new ServiceException("日期格式错误，应为 yyyy-MM-dd");
        }
    }
}
