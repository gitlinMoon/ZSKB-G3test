package com.ca.report.it.controller;

import java.time.LocalDate;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.config.QcAcceptanceClock;
import com.ca.report.it.job.QcWorkflowV2Job;
import com.ca.report.it.service.QcConfigService;
import com.ca.report.it.util.QcSchedulePlan;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.exception.ServiceException;

@Controller
@Profile("qc-acceptance")
@ConditionalOnProperty(name="qc.acceptance.enabled",havingValue="true")
@RequestMapping("/qc/acceptance")
public class QcAcceptanceController
{
    @Autowired private QcAcceptanceClock clock;
    @Autowired private QcConfigService configuration;
    @Autowired private QcWorkflowV2Job worker;
    private void guard(HttpServletRequest request)
    {
        configuration.checkAdmin();
        if(!java.util.Set.of("127.0.0.1","::1","0:0:0:0:0:0:0:1").contains(request.getRemoteAddr()))
            throw new ServiceException("验收时间仅允许本机操作");
    }
    @GetMapping
    public String page(HttpServletRequest request,ModelMap model)
    {
        guard(request);model.addAttribute("today",clock.today().toString());
        Map<String,String> labels=Map.ofEntries(Map.entry("Q1_OPEN","第一季度填报开放"),Map.entry("Q1_GRACE","第一季度补交期"),
            Map.entry("Q1_FROZEN","第一季度材料冻结"),Map.entry("ANNUAL_STAGE_OPEN","年度阶段检查开放"),
            Map.entry("ACCOUNTS_STAGE_FREEZE","账号案例阶段冻结"),Map.entry("LAST_QUARTER_OPEN","最后一季填报开放"),
            Map.entry("ANNUAL_FINAL_FROZEN","年度累计材料收口"),Map.entry("LAST_NORMAL_DUE","末批正常截止"),
            Map.entry("ALL_MATERIAL_FROZEN","全部材料冻结"));
        model.addAttribute("profiles",new QcSchedulePlan().manualProfiles().entrySet().stream()
            .map(entry->Map.of("label",labels.getOrDefault(entry.getKey(),"验收阶段"),"date",entry.getValue().toString())).toList());
        return "qc/schedule/acceptance";
    }
    @PostMapping("/advance") @ResponseBody
    @Log(title="本地验收时间推进",businessType=BusinessType.UPDATE)
    public AjaxResult advance(HttpServletRequest request,@RequestBody Map<String,String> body)
    {
        guard(request);
        try{return AjaxResult.success("验收业务日期已推进；计算机时间未改变",clock.advance(LocalDate.parse(body.get("expected")),LocalDate.parse(body.get("target"))).toString());}
        catch(java.time.DateTimeException|NullPointerException e){throw new ServiceException("请选择有效的验收日期");}
    }
    @PostMapping("/run") @ResponseBody
    @Log(title="本地验收手动作业",businessType=BusinessType.UPDATE)
    public AjaxResult run(HttpServletRequest request){guard(request);return AjaxResult.success(worker.execute());}
}
