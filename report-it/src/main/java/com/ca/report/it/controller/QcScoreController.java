package com.ca.report.it.controller;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.enums.BusinessType;
import com.ca.report.it.service.QcScoreBoardService;

/**
 * 得分汇总与一键导出
 */
@Controller
@RequestMapping("/qc/score")
public class QcScoreController extends BaseController
{
    private String prefix = "qc/score";

    @Autowired
    private QcScoreBoardService scoreBoardService;
    @Autowired private com.ca.report.it.service.QcScopeService scope;
    @Autowired private com.ca.report.it.service.QcYearService years;
    @Autowired private com.ca.report.it.service.QcProgressScoreService progress;
    @Autowired private com.ca.report.it.service.QcProgressExportService progressExport;

    @GetMapping("/workflow")
    public String workflowScore(@RequestParam(required=false) Integer year,@RequestParam(required=false) Long orgId,ModelMap model)
    {
        model.addAttribute("data",years.summary(year==null?LocalDate.now().getYear():year,orgId));
        return prefix+"/workflow";
    }

    @GetMapping("/workflow/summary") @ResponseBody
    public AjaxResult workflowSummary(@RequestParam(required=false) Integer year,@RequestParam(required=false) Long orgId)
    { return AjaxResult.success(years.summary(year==null?LocalDate.now().getYear():year,orgId)); }

    @GetMapping
    public String score(@RequestParam(value = "year", required = false) Integer year, ModelMap model)
    {
        scope.checkNonReviewAccess();
        if (year == null)
        {
            year = LocalDate.now().getYear();
        }
        model.addAttribute("year", year);
        model.addAttribute("orgs",scope.managedOrgs());
        model.addAttribute("data",progress.summary(year,null));
        return prefix + "/progress";
    }

    @GetMapping("/progress")
    public String progress(@RequestParam(defaultValue="2026") Integer year,@RequestParam(required=false) Long orgId,ModelMap model)
    {model.addAttribute("data",progress.summary(year,orgId));return prefix+"/progress";}
    @GetMapping("/progress/item")
    public String progressItem(@RequestParam Integer year,@RequestParam Long orgId,@RequestParam String code,ModelMap model)
    {model.addAttribute("data",progress.item(year,orgId,code));return prefix+"/progress-item";}
    @GetMapping("/progress/data") @ResponseBody
    public AjaxResult progressData(@RequestParam(defaultValue="2026") Integer year,@RequestParam(required=false) Long orgId)
    {return AjaxResult.success(progress.summary(year,orgId));}
    @GetMapping("/progress/export")
    @Log(title="质控得分进度导出",businessType=BusinessType.EXPORT)
    public void progressExport(@RequestParam Integer year,@RequestParam(required=false) Long orgId,HttpServletResponse response)
    {progressExport.export(year,orgId,response);}
    @GetMapping("/legacy")
    public String legacy(@RequestParam(defaultValue="2026") Integer year,ModelMap model)
    {scope.checkNonReviewAccess();model.addAttribute("year",year);model.addAttribute("orgs",scope.managedOrgs());model.addAttribute("legacyReadOnly",years.sourceAutomationEnabled(year));return prefix+"/score";}

    @PostMapping("/summary")
    @ResponseBody
    public TableDataInfo summary(@RequestParam(value = "year", required = false) Integer year,@RequestParam(value="orgId",required=false) Long orgId)
    {
        if (year == null)
        {
            year = LocalDate.now().getYear();
        }
        List<Map<String, Object>> list = scoreBoardService.summary(year, orgId);
        TableDataInfo rsp = new TableDataInfo(list, list.size());
        rsp.setCode(0);
        return rsp;
    }

    @PostMapping("/detail")
    @ResponseBody
    public TableDataInfo detail(@RequestBody Map<String, Object> body)
    {
        Integer year = yearOf(body);
        Long orgId = Long.valueOf(String.valueOf(body.get("orgId")));
        List<Map<String, Object>> list = scoreBoardService.detail(year, orgId);
        TableDataInfo rsp = new TableDataInfo(list, list.size());
        rsp.setCode(0);
        return rsp;
    }

    @Log(title = "台账重算", businessType = BusinessType.UPDATE)
    @PostMapping("/refresh")
    @ResponseBody
    public AjaxResult refresh(@RequestBody Map<String, Object> body)
    {
        int n = scoreBoardService.refreshLedger(yearOf(body));
        return AjaxResult.success("已重算 " + n + " 家机构台账得分");
    }

    @Log(title = "得分导出", businessType = BusinessType.EXPORT)
    @GetMapping("/export")
    public void export(@RequestParam("year") Integer year,
                       @RequestParam(value = "orgId", required = false) Long orgId,
                       HttpServletResponse response)
    {
        scoreBoardService.export(year, orgId, response);
    }

    private Integer yearOf(Map<String, Object> body)
    {
        Object v = body.get("year");
        return v == null || String.valueOf(v).isEmpty() ? LocalDate.now().getYear() : Integer.valueOf(String.valueOf(v));
    }
}
