package com.ca.report.it.controller;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.service.QcRbService;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.exception.ServiceException;

/** Candidate baseline maintenance only. No policy, task activation, freeze or scoring endpoint. */
@Controller
@RequestMapping("/qc/rb")
public class QcRbController {
 @Autowired private QcRbService rb;
 @GetMapping("/baseline") public String baseline(@RequestParam(required=false) Long taskId,ModelMap model){model.addAttribute("data",rb.page(taskId));return "qc/rb/baseline";}
 @PostMapping("/baseline") @ResponseBody @Log(title="RB候选应报基数",businessType=BusinessType.UPDATE)
 public AjaxResult save(@RequestBody Map<String,Object> body) {
  if(body==null || !body.keySet().equals(Set.of("taskId","expectedReports","rowRevision","reason")) || !(body.get("reason") instanceof String reason))throw new ServiceException("应报基数参数不完整或包含未知字段");
  long task=number(body.get("taskId"),false),revision=number(body.get("rowRevision"),true),count=number(body.get("expectedReports"),true);if(count>Integer.MAX_VALUE)throw new ServiceException("应报数量超出有效范围");
  return AjaxResult.success(rb.saveExpected(task,(int)count,revision,reason));
 }
 private static long number(Object value,boolean zero){try{if(!(value instanceof Number))throw new NumberFormatException();long n=new BigDecimal(value.toString()).longValueExact();if(n<0 || !zero&&n==0)throw new NumberFormatException();return n;}catch(RuntimeException e){throw new ServiceException("任务、数量或版本须为有效整数");}}
}
