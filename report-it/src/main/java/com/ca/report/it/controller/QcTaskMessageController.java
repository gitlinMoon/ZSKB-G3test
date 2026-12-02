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

    @GetMapping
    public String index() { return "qc/task/message"; }

    @PostMapping("/list") @ResponseBody
    public TableDataInfo list(@RequestParam(defaultValue="false") boolean unread)
    { return getDataTable(service.selectMessages(unread,true)); }

    @PostMapping("/read/{messageId}") @ResponseBody
    public AjaxResult read(@PathVariable Long messageId)
    { service.markRead(messageId); return AjaxResult.success(); }
}
