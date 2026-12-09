package com.ca.report.it.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;

/**
 * 得分汇总与一键导出
 */
@Controller
@RequestMapping("/qc/score")
public class QcScoreController extends BaseController
{
    private String prefix = "qc/score";

    @Autowired private com.ca.report.it.service.QcScopeService scope;
    @Autowired private com.ca.report.it.service.QcYearService years;
    @Autowired private com.ca.report.it.service.QcProgressScoreService progress;
    @Autowired private com.ca.report.it.service.QcProgressExportService progressExport;
    @Autowired private com.ca.report.it.service.QcWorkflowService workflows;

    private int defaultYear(Integer year)
    {
        return year == null ? workflows.today().getYear() : year;
    }

    @GetMapping("/workflow")
    public String workflowScore(@RequestParam(required=false) Integer year,@RequestParam(required=false) Long orgId,ModelMap model)
    {
        model.addAttribute("data",years.summary(defaultYear(year),orgId));
        return prefix+"/workflow";
    }

    @GetMapping("/workflow/summary") @ResponseBody
    public AjaxResult workflowSummary(@RequestParam(required=false) Integer year,@RequestParam(required=false) Long orgId)
    { return AjaxResult.success(years.summary(defaultYear(year),orgId)); }

    @GetMapping
    public String score(@RequestParam(value = "year", required = false) Integer year,
                        @RequestParam(value = "orgId", required = false) Long orgId, ModelMap model)
    {
        scope.checkNonReviewAccess();
        int targetYear = defaultYear(year);
        model.addAttribute("selectedOrgId", orgId);
        model.addAttribute("data",progress.summary(targetYear,orgId));
        return prefix + "/progress";
    }

    @GetMapping("/progress")
    public String progress(@RequestParam(required=false) Integer year,@RequestParam(required=false) Long orgId,ModelMap model)
    {
        model.addAttribute("selectedOrgId", orgId);
        model.addAttribute("data",progress.summary(defaultYear(year),orgId));
        return prefix+"/progress";
    }

    @GetMapping("/progress/item")
    public String progressItem(@RequestParam Integer year,@RequestParam Long orgId,@RequestParam String code,ModelMap model)
    {
        model.addAttribute("year", year);
        model.addAttribute("orgId", orgId);
        model.addAttribute("data",progress.item(year,orgId,code));
        return prefix+"/progress-item";
    }

    @GetMapping("/progress/data") @ResponseBody
    public AjaxResult progressData(@RequestParam(required=false) Integer year,@RequestParam(required=false) Long orgId)
    {return AjaxResult.success(progress.summary(defaultYear(year),orgId));}

    @GetMapping("/progress/export")
    @Log(title="质控得分进度导出",businessType=BusinessType.EXPORT)
    public void progressExport(@RequestParam Integer year,@RequestParam(required=false) Long orgId,HttpServletResponse response)
    {progressExport.export(year,orgId,response);}

}
