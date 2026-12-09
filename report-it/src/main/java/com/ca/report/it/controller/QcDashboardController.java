package com.ca.report.it.controller;

import org.apache.shiro.authz.UnauthorizedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import com.ca.report.it.service.QcDashboardService;
import com.ca.report.it.service.QcWorkflowService;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;

/**
 * 质控实时看板（作为各角色默认首页并支持快捷跳转）
 */
@Controller
@RequestMapping("/qc/dashboard")
public class QcDashboardController extends BaseController
{
    @Autowired
    private QcDashboardService dashboardService;

    @Autowired
    private QcWorkflowService workflows;

    @GetMapping
    public String index(@RequestParam(value = "year", required = false) Integer year,
                        @RequestParam(value = "orgId", required = false) Long orgId,
                        ModelMap model)
    {
        if (!dashboardService.canAccessDashboard())
        {
            throw new UnauthorizedException("当前账号暂无质控看板权限");
        }
        int targetYear = year == null ? workflows.today().getYear() : year;
        model.addAttribute("defaultYear", targetYear);
        model.addAttribute("selectedOrgId", orgId);
        return "qc/dashboard/index";
    }

    @GetMapping("/data")
    @ResponseBody
    public AjaxResult data(@RequestParam(value = "year", required = false) Integer year,
                           @RequestParam(value = "orgId", required = false) Long orgId)
    {
        return AjaxResult.success(dashboardService.load(year, orgId));
    }

    @GetMapping("/reminders/top")
    @ResponseBody
    public AjaxResult headerReminders()
    {
        return AjaxResult.success(dashboardService.headerReminders());
    }
}
