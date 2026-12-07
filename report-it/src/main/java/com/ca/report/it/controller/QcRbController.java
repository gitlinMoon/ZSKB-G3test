package com.ca.report.it.controller;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.service.QcRbService;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;

/** RB uses the shared material submission/upload endpoints; this controller only opens scoped pages. */
@Controller
@RequestMapping("/qc/rb")
public class QcRbController {
 @Autowired private QcRbService rb;
 @GetMapping("/task/{taskId}") public String task(@PathVariable Long taskId,@RequestParam(required=false) Long subId,@RequestParam(defaultValue="false") boolean readOnly,ModelMap model){model.addAttribute("data",rb.taskPage(taskId,subId,readOnly));return "qc/rb/task";}
 @GetMapping("/baseline") public String baseline(@RequestParam(required=false) Long taskId,ModelMap model){model.addAttribute("data",rb.page(taskId));return "qc/rb/baseline";}
 @PostMapping("/baseline") @ResponseBody @Log(title="已停用RB应报基数入口",businessType=BusinessType.UPDATE)
 public AjaxResult save(@RequestBody Map<String,Object> body) {
  return AjaxResult.success(rb.saveExpected(null,0,null,null));
 }
}
