package com.ca.report.it.service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.apache.shiro.authz.UnauthorizedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcPeriodLabels;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;
import static com.ca.report.it.service.QcDashboardSupport.*;

@Service
public class QcDashboardService
{
    @Autowired private QcScopeService scope;
    @Autowired private QcWorkflowService workflows;
    @Autowired private QcDashboardMapper dashboard;
    @Autowired private QcScheduleService schedules;
    @Autowired private QcDashboardGroupProjection groupProjection;
    @Autowired private QcDashboardOrgProjection orgProjection;
    @Autowired private QcDashboardReviewerProjection reviewerProjection;

    public boolean canAccessDashboard()
    {
        return scope.isReviewer() || scope.isSystemAdmin()
            || scope.hasRole(QcScopeService.ROLE_LEADER)
            || scope.hasRole(QcScopeService.ROLE_FILLER);
    }

    public Map<String, Object> roleUiMeta()
    {
        var meta = new LinkedHashMap<String, Object>();
        if (scope.isReviewer())
        {
            meta.put("isOps", false);
            meta.put("roleIconClass", "fa-eye");
            meta.put("roleAvatarBg", "#4F46E5");
            meta.put("roleBadgeTitle", "专职复核员");
        }
        else if (scope.isSystemAdmin())
        {
            meta.put("isOps", true);
            meta.put("roleIconClass", "fa-cog");
            meta.put("roleAvatarBg", "#2B6CB0");
            meta.put("roleBadgeTitle", "系统运维");
        }
        else if (scope.hasRole(QcScopeService.ROLE_LEADER))
        {
            meta.put("isOps", false);
            meta.put("roleIconClass", "fa-building-o");
            meta.put("roleAvatarBg", "#0A7C93");
            meta.put("roleBadgeTitle", "机构负责人");
        }
        else if (scope.hasRole(QcScopeService.ROLE_FILLER))
        {
            meta.put("isOps", false);
            meta.put("roleIconClass", "fa-pencil-square-o");
            meta.put("roleAvatarBg", "#0E9E6E");
            meta.put("roleBadgeTitle", "填报人");
        }
        else
        {
            meta.put("isOps", false);
            meta.put("roleIconClass", "fa-user");
            meta.put("roleAvatarBg", "#64748B");
            meta.put("roleBadgeTitle", "系统用户");
        }
        return meta;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> headerReminders()
    {
        LocalDate businessDate = workflows.today();
        int year = businessDate.getYear();
        var out = new LinkedHashMap<String, Object>();

        if (scope.isReviewer())
        {
            scope.checkReviewRole();
            Long reviewerId = ShiroUtils.getUserId();
            if (reviewerId == null || dashboard.selectActiveReviewerReadOnly(reviewerId) == null)
            {
                throw new UnauthorizedException("复核账号已停用或不再具有复核角色");
            }
            List<Map<String, Object>> rows = dashboard.selectReviewerTasks(year, reviewerId);
            LocalDate yearCloseWarnDate = LocalDate.of(year, 11, 12);
            List<Map<String, Object>> pending = new ArrayList<>();
            for (Map<String, Object> row : rows)
            {
                if (!"PENDING".equals(row.get("reviewStatus"))) { continue; }
                String phase = String.valueOf(row.get("assessmentPhase"));
                boolean isStage = "STAGE".equals(phase);
                LocalDate frozenDate = toLocalDate(row.get("frozenAt"));
                LocalDate assignedDate = toLocalDate(row.get("assignedAt"));
                boolean stageOverdue = isStage && frozenDate != null && ChronoUnit.DAYS.between(frozenDate, businessDate) > 10;
                boolean normalOverdue = !isStage && assignedDate != null && ChronoUnit.DAYS.between(assignedDate, businessDate) > 7;
                boolean nearYearSeal = !businessDate.isBefore(yearCloseWarnDate);
                boolean urgent = stageOverdue || normalOverdue || nearYearSeal;
                String urgentReason = stageOverdue ? "阶段超10日" : nearYearSeal ? "临近年度收口" : normalOverdue ? "分派超7日" : "";

                var item = new LinkedHashMap<String, Object>();
                item.put("urgent", urgent);
                item.put("sortTime", epochMillis(row.get("assignedAt")));
                item.put("tag", urgent ? urgentReason : "待复核");
                item.put("tagTone", urgent ? "danger" : "warn");
                item.put("title", objStr(row.get("orgCode"), "") + " · " + objStr(row.get("itemCode"), "") + " " + objStr(row.get("itemName"), ""));
                item.put("subtitle", QcPeriodLabels.label(objStr(row.get("periodKey"), "")) + " · 初判扣 " + dec(row.get("initialDeduct")));
                item.put("date", formatDateOnly(row.get("assignedAt")));
                item.put("url", "/qc/review/task/" + row.get("reviewTaskId"));
                item.put("tabTitle", "抽样复核");
                pending.add(item);
            }
            pending.sort(Comparator.comparing((Map<String, Object> m) -> !Boolean.TRUE.equals(m.get("urgent")))
                .thenComparingLong(m -> (Long) m.get("sortTime")));
            List<Map<String, Object>> top = pending.stream().limit(30).map(m -> {
                var copy = new LinkedHashMap<>(m);
                copy.remove("urgent");
                copy.remove("sortTime");
                return (Map<String, Object>) copy;
            }).toList();
            out.put("title", "待复核提醒");
            out.put("totalCount", pending.size());
            out.put("moreTitle", "复核抽验");
            out.put("moreUrl", "/qc/review?q=pending");
            out.put("items", top);
            return out;
        }

        if (!canAccessDashboard())
        {
            out.put("title", "提醒事项");
            out.put("totalCount", 0);
            out.put("moreTitle", "");
            out.put("moreUrl", "");
            out.put("items", List.of());
            return out;
        }

        List<Map<String, Object>> allReminders = schedules.reminders();
        List<Map<String, Object>> actionable = new ArrayList<>();
        for (Map<String, Object> r : allReminders)
        {
            String st = objStr(r.get("taskStatus"), "待填报");
            if (!"待填报".equals(st) && !"补交期未交".equals(st)) { continue; }
            String due = objStr(r.get("normalDue"), objStr(r.get("remindDate"), ""));
            String period = objStr(r.get("periodLabel"), "");
            String itemCode = objStr(r.get("itemCode"), "");
            String itemName = objStr(r.get("itemName"), "");
            String orgCode = objStr(r.get("orgCode"), objStr(r.get("orgName"), ""));
            boolean isDanger = "补交期未交".equals(st) || "ZGZL".equals(itemCode);
            Long taskId = r.get("taskId") instanceof Number n ? n.longValue() : null;

            var item = new LinkedHashMap<String, Object>();
            item.put("tag", st);
            item.put("tagTone", isDanger ? "danger" : "warn");
            item.put("title", (orgCode.isEmpty() ? "" : orgCode + " · ") + itemCode + (itemName.isEmpty() ? "" : " " + itemName));
            item.put("subtitle", (period.isEmpty() ? "待填报提醒" : period) + (due.isEmpty() ? "" : " · 截止 " + due));
            item.put("date", due);
            item.put("url", taskId != null && taskId > 0 ? "/qc/task/fill/" + taskId : "/qc/schedule/reminders");
            item.put("tabTitle", taskId != null && taskId > 0 ? "质控填报" : "提醒事项");
            actionable.add(item);
        }
        out.put("title", "提醒事项");
        out.put("totalCount", actionable.size());
        out.put("moreTitle", "提醒事项");
        out.put("moreUrl", "/qc/schedule/reminders");
        out.put("items", actionable.size() > 30 ? actionable.subList(0, 30) : actionable);
        return out;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> load(Integer yearParam, Long selectedOrgId)
    {
        LocalDate businessDate = workflows.today();
        int year = yearParam == null ? businessDate.getYear() : yearParam;
        if (year < 2000 || year > 9999) { throw new ServiceException("请选择有效年度"); }

        if (scope.isReviewer())
        {
            if (selectedOrgId != null) { throw new UnauthorizedException("复核管理员仅可查看本人分派复核看板"); }
            return reviewerProjection.reviewerDashboard(year, businessDate);
        }
        boolean isOps = scope.isSystemAdmin();
        boolean isLeader = !isOps && scope.hasRole(QcScopeService.ROLE_LEADER);
        boolean isFiller = !isOps && !isLeader && scope.hasRole(QcScopeService.ROLE_FILLER);
        if (!isOps && !isLeader && !isFiller)
        {
            throw new UnauthorizedException("当前账号暂无质控看板权限");
        }

        if (isOps)
        {
            List<QcOrg> orgs = scope.managedOrgs();
            if (selectedOrgId == null)
            {
                return groupProjection.groupDashboard(year, businessDate, orgs);
            }
            if (!scope.canReadOrg(selectedOrgId)) { throw new ServiceException("无权查看该机构看板"); }
            return orgProjection.orgDashboard(year, businessDate, "OPS", selectedOrgId, orgs, null);
        }
        if (isLeader)
        {
            List<QcOrg> managed = scope.managedOrgs();
            if (managed.isEmpty())
            {
                return emptyOrgDashboard(year, businessDate, "LEADER", "当前负责人账号暂未绑定任何启用机构");
            }
            Long targetOrg = selectedOrgId == null ? managed.get(0).getOrgId() : selectedOrgId;
            if (!scope.canManageOrg(targetOrg)) { throw new ServiceException("无权查看该机构看板"); }
            return orgProjection.orgDashboard(year, businessDate, "LEADER", targetOrg, managed, null);
        }
        // Filler: strictly restricted to own org and assigned items only.
        QcOrg own = scope.currentOrg();
        if (own == null)
        {
            return emptyOrgDashboard(year, businessDate, "FILLER", "当前填写人账号未关联启用机构");
        }
        if (selectedOrgId != null && !own.getOrgId().equals(selectedOrgId))
        {
            throw new ServiceException("无权查看其他机构看板");
        }
        Set<String> assigned = new HashSet<>(dashboard.selectFillerAssignedItemCodes(year, own.getOrgId(), ShiroUtils.getUserId()));
        return orgProjection.orgDashboard(year, businessDate, "FILLER", own.getOrgId(), List.of(own), assigned);
    }

    static Map<String, Object> emptyOrgDashboard(int year, LocalDate businessDate, String role, String message)
    {
        var out = new LinkedHashMap<String, Object>();
        out.put("role", role);
        out.put("viewMode", "EMPTY");
        out.put("year", year);
        out.put("businessDate", businessDate.toString());
        out.put("message", message);
        out.put("orgs", List.of());
        out.put("categories", categoryMeta());
        return out;
    }
}
