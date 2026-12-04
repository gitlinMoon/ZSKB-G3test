package com.ca.report.it.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.service.QcTaskMessageService;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;

@Controller
@RequestMapping("/qc/message")
public class QcTaskMessageController extends BaseController
{
    @Autowired private QcTaskMessageService service;
    @Autowired private com.ca.report.it.service.QcScopeService scope;

    @GetMapping
    public String index(org.springframework.ui.ModelMap model) { scope.checkNonReviewAccess(); model.addAttribute("orgs",scope.managedOrgs()); return "qc/task/message"; }

    @PostMapping("/list") @ResponseBody
    public TableDataInfo list(@RequestParam(defaultValue="false") boolean unread, @RequestParam(required=false) Long orgId)
    { return getDataTable(service.selectMessages(unread,true,orgId)); }

    public TableDataInfo list(boolean unread) { return list(unread,null); }

    @PostMapping("/read/{messageId}") @ResponseBody
    public AjaxResult read(@PathVariable Long messageId)
    { service.markRead(messageId); return AjaxResult.success(); }
}
