package com.ca.report.it.controller;

import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.service.*;
import com.ca.report.it.util.QcSchedulePlan;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;

/** Explicit preview and activation. Viewing a calendar never generates tasks. */
@Controller
@RequestMapping("/qc/schedule")
public class QcScheduleController
{
    @Autowired private QcScheduleService schedules;
    @Autowired private QcChannelPlanService channels;
    @Autowired private QcConfigService configuration;
    @Autowired private QcScopeService scope;
    @Autowired private QcRuleCatalogService catalog;
    @Autowired(required=false) private com.ca.report.it.config.QcAcceptanceClock acceptanceClock;
    @GetMapping
    public String page(ModelMap model)
    {
        configuration.checkAdmin();
        var plan=new QcSchedulePlan();
        var names=new HashMap<String,String>();catalog.items().forEach(item->names.put(item.getString("code"),item.getString("name")));
        model.addAttribute("batches",plan.batches().stream().map(b->JSONObject.of("key",b.key(),"code",b.code(),"name",names.get(b.code()),
            "variant",b.variant(),"phase",b.phase(),"periodLabel",b.periodLabel(),"packageCode",b.packageCode(),
            "opening",b.openDate().toString(),"normalDue",b.normalDue().toString(),"finalDue",b.finalDueInclusive().toString(),
            "reminders",String.join("、",b.remindDates().stream().map(Object::toString).toList()),"materialStart",b.materialPeriodStart().toString(),"reportThrough",b.reportThrough().toString())).toList());
        model.addAttribute("blockers",plan.blockers());
        model.addAttribute("preview",schedules.preview());
        model.addAttribute("channelPreview",channels.preview());
        model.addAttribute("acceptanceMode",acceptanceClock!=null);
        return "qc/schedule/index";
    }
    @GetMapping("/preview") @ResponseBody
    public AjaxResult preview(){return AjaxResult.success(schedules.preview());}
    @PostMapping("/activate") @ResponseBody
    @Log(title="质控年度排程启用",businessType=BusinessType.INSERT)
    public AjaxResult activate(@RequestBody Map<String,String> body)
    {
        if(body==null || body.get("configHash")==null || body.get("orgScopeHash")==null)
            throw new com.ruoyi.common.exception.ServiceException("请先打开年度排程并核对预览");
        Map<String,Object> ordinary=schedules.persist(body.get("configHash"),body.get("orgScopeHash"));
        Map<String,Object> channel=channels.activate();
        Map<String,Object> combined=new LinkedHashMap<>();
        combined.put("ordinary",ordinary);
        combined.put("channels",channel);
        return AjaxResult.success(combined);
    }
    @GetMapping("/reminders")
    public String reminders(ModelMap model)
    {
        scope.checkNonReviewAccess();model.addAttribute("reminders",schedules.reminders());return "qc/schedule/reminders";
    }
}
