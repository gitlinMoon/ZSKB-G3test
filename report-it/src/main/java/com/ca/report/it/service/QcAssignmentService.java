package com.ca.report.it.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Date;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;
import com.ca.report.it.domain.QcAssignment;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.mapper.QcAssignmentMapper;
import com.ca.report.it.mapper.QcItemMapper;
import com.ca.report.it.mapper.QcOrgMapper;
import com.ca.report.it.mapper.QcTaskMapper;

/**
 * 事项分配：机构×事项→填写人。机构负责人仅可分配绑定给自己的机构；
 * 保存同步普通未结任务，并将尚未截止/冻结的真实SJXH月任务移交给新填写人。
 */
@Service
public class QcAssignmentService
{
    @Autowired
    private QcAssignmentMapper assignmentMapper;

    @Autowired
    private QcOrgMapper orgMapper;

    @Autowired
    private QcItemMapper itemMapper;

    @Autowired
    private QcTaskMapper taskMapper;

    @Autowired
    private QcScopeService scopeService;
    @Autowired
    private com.ruoyi.system.service.ISysUserService userService;
    @Autowired
    private com.ruoyi.system.service.ISysRoleService roleService;
    @Autowired private QcYearService years;
    @Autowired(required=false) private Clock clock=Clock.systemUTC();

    /** 登录人可管理的机构列表（负责人→仅本机构） */
    public List<QcOrg> selectableOrgs()
    {
        checkAssignmentRole();
        return scopeService.managedOrgs();
    }

    /** 分配页数据：可填事项、现有分配、本机构可选填写人 */
    public Map<String, Object> pageData(Long orgId)
    {
        checkOrgScope(orgId);
        QcOrg org = orgMapper.selectOrgById(orgId);
        Map<String, Object> data = new HashMap<>();
        data.put("org", org);
        data.put("items", itemMapper.selectEnabledItems());
        List<QcAssignment> assignments = assignmentMapper.selectByOrg(orgId);
        data.put("assignments", assignments);
        Map<Long, Long> assignMap = new HashMap<>();
        for (QcAssignment a : assignments)
        {
            assignMap.put(a.getItemId(), a.getAssigneeId());
        }
        data.put("assignMap", assignMap);
        data.put("users", org.getDeptId() == null ? new ArrayList<>() : assignmentMapper.selectUsersByDept(org.getDeptId()));
        return data;
    }

    /** 保存分配并同步未结任务 */
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public int save(Long orgId, List<Map<String, Object>> rows)
    {
        checkOrgScope(orgId);
        if (rows == null) { throw new ServiceException("分配数据不能为空"); }
        int eventYear=QcSjxhService.assessmentYear(LocalDate.now(clock.withZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE)));
        // Entire-institution replacement can clear SJXH even if the caller omits its row.
        // Use the same first lock and RC contract as month creation/freeze before writing assignments.
        years.lockForEventRegistration(eventYear);
        checkOrgScope(orgId);
        QcOrg targetOrg = orgMapper.selectOrgById(orgId);
        if (targetOrg == null || !"0".equals(targetOrg.getStatus())) { throw new ServiceException("机构不存在或已停用"); }
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (Map<String, Object> row : rows)
        {
            if (row == null) { throw new ServiceException("分配数据格式错误"); }
            Long itemId;
            try { itemId = Long.valueOf(String.valueOf(row.get("itemId"))); }
            catch (Exception e) { throw new ServiceException("事项编号格式错误"); }
            var item = itemMapper.selectItemById(itemId);
            if (item == null || !"0".equals(item.getStatus()) || !seen.add(itemId))
            { throw new ServiceException("事项不存在、已停用或重复"); }
            Object raw = row.get("assigneeId");
            if (raw == null || String.valueOf(raw).isEmpty()) { continue; }
            Long personId;
            try { personId = Long.valueOf(String.valueOf(raw)); }
            catch (Exception e) { throw new ServiceException("填写人编号格式错误"); }
            var person = userService.selectUserById(personId);
            var roles = person == null ? java.util.Set.<String>of() : roleService.selectRoleKeys(personId);
            if (person == null || person.isAdmin() || !"0".equals(person.getStatus()) || !"0".equals(person.getDelFlag())
                    || targetOrg.getDeptId()==null || !targetOrg.getDeptId().equals(person.getDeptId())
                    || roles.contains(QcScopeService.ROLE_REVIEWER) || roles.contains(QcScopeService.ROLE_OPS)
                    || java.util.Collections.disjoint(roles,java.util.Set.of(QcScopeService.ROLE_FILLER,QcScopeService.ROLE_LEADER)))
            { throw new ServiceException("填写人必须为本机构有效负责人或填写人"); }
        }
        Date accepted=Date.from(clock.instant());
        if(eventYear!=QcSjxhService.assessmentYear(accepted.toInstant().atZone(com.ca.report.it.util.QcWorkflowWindow.BUSINESS_ZONE).toLocalDate()))
            throw new ServiceException("已跨年度收口，请刷新后重新保存分配");
        Long assignerId = ShiroUtils.getUserId();
        assignmentMapper.deleteByOrg(orgId);
        int saved = 0;
        for (Map<String, Object> row : rows)
        {
            Long itemId = Long.valueOf(String.valueOf(row.get("itemId")));
            Object v = row.get("assigneeId");
            Long assigneeId = (v == null || String.valueOf(v).isEmpty()) ? null : Long.valueOf(String.valueOf(v));
            if (assigneeId == null)
            {
                continue;
            }
            QcAssignment a = new QcAssignment();
            a.setOrgId(orgId);
            a.setItemId(itemId);
            a.setAssigneeId(assigneeId);
            a.setAssignerId(assignerId);
            assignmentMapper.insertAssignment(a);
            saved++;
        }
        // 同步未结任务：未分配的事项一并清除填写人
        Map<Long, Long> assignMap = new HashMap<>();
        for (QcAssignment a : assignmentMapper.selectByOrg(orgId))
        {
            assignMap.put(a.getItemId(), a.getAssigneeId());
        }
        for (com.ca.report.it.domain.QcItem item : itemMapper.selectEnabledItems())
        {
            taskMapper.updateAssignee(orgId, item.getItemId(), assignMap.get(item.getItemId()));
            if("SJXH".equals(item.getCode()))taskMapper.updateOpenEventAssignee(orgId,item.getItemId(),assignMap.get(item.getItemId()),eventYear,accepted);
        }
        return saved;
    }

    private void checkAssignmentRole()
    {
        scopeService.checkNonReviewAccess();
        if (scopeService.isSystemAdmin() || !scopeService.hasRole(QcScopeService.ROLE_LEADER))
        { throw new ServiceException("事项分配由机构负责人操作，请使用机构负责人账号"); }
    }

    private void checkOrgScope(Long orgId)
    {
        checkAssignmentRole();
        if (!scopeService.canManageOrg(orgId))
        {
            throw new ServiceException("无权分配该机构事项");
        }
    }
}
