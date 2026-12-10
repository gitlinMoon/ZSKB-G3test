package com.ca.report.it.controller;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.service.QcChannelPlanService;
import com.ruoyi.common.core.domain.AjaxResult;
@Controller
@RequestMapping("/qc/channels")
public class QcChannelPlanController {
    @Autowired private QcChannelPlanService channels;

    @GetMapping public String page(){
        return "redirect:/qc/schedule";
    }

    @PostMapping("/activate") @ResponseBody public AjaxResult activate(){
        return AjaxResult.success(channels.activate());
    }
}
