package com.ca.report.it.controller;
import java.math.BigDecimal;
import java.util.*;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.ca.report.it.service.QcSjxhService;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.file.FileUtils;

@Controller
@RequestMapping("/qc/sjxh")
public class QcSjxhController {
 @Autowired private QcSjxhService service;
 @GetMapping public String page(@RequestParam(required=false) Long orgId,ModelMap model) {
  var orgs=service.selectableOrgs();if(orgId==null && !orgs.isEmpty())orgId=orgs.get(0).getOrgId();
  model.addAttribute("orgs",orgs);model.addAttribute("data",orgId==null?null:service.data(orgId));return "qc/sjxh/index";
 }
 @GetMapping("/check/{taskId}") public String check(@PathVariable Long taskId,@RequestParam(required=false) Long reviewTaskId,ModelMap model) {
  model.addAttribute("records",service.material(taskId,reviewTaskId));model.addAttribute("taskId",taskId);return "qc/sjxh/check";
 }
 @GetMapping("/history/{eventId}") public String history(@PathVariable Long eventId,ModelMap model){model.addAttribute("records",service.history(eventId));return "qc/sjxh/history";}
 @PostMapping("/event") @ResponseBody @Log(title="销毁事件材料",businessType=BusinessType.UPDATE)
 public AjaxResult save(@RequestBody Map<String,Object> body) {
  if(body==null || !(body.get("valuesJson") instanceof String values) || !(body.get("requestKey") instanceof String key))throw new ServiceException("事件提交内容不完整");
  return AjaxResult.success(service.save(id(body,"orgId",false),body.get("eventId")==null?null:id(body,"eventId",false),values,key,body.get("rowRevision")==null?null:id(body,"rowRevision",true)));
 }
 @PostMapping("/withdraw") @ResponseBody @Log(title="撤回销毁事件",businessType=BusinessType.UPDATE)
 public AjaxResult withdraw(@RequestBody Map<String,Object> body) {
  if(body==null || !(body.get("requestKey") instanceof String key))throw new ServiceException("事件撤回参数不完整");
  return AjaxResult.success(service.withdraw(id(body,"orgId",false),id(body,"eventId",false),id(body,"rowRevision",true),key));
 }
 @PostMapping("/upload") @ResponseBody @Log(title="销毁事件证明上传",businessType=BusinessType.IMPORT)
 public AjaxResult upload(@RequestParam Long orgId,@RequestParam MultipartFile file)throws Exception{return AjaxResult.success(service.upload(orgId,file));}
 @GetMapping("/attachment/{versionId}/{attachmentId}")
 public void download(@PathVariable Long versionId,@PathVariable Long attachmentId,@RequestParam(required=false) Long taskId,@RequestParam(required=false) Long reviewTaskId,HttpServletResponse response)throws Exception {
  var file=service.resolveAttachment(versionId,attachmentId,taskId,reviewTaskId);response.setContentType("application/octet-stream");
  response.setHeader("X-Content-Type-Options","nosniff");response.setHeader("Cache-Control","private, no-store, max-age=0");response.setHeader("Referrer-Policy","no-referrer");
  FileUtils.setAttachmentResponseHeader(response,String.valueOf(file.get("fileName")));try(var output=response.getOutputStream()){FileUtils.writeBytes(String.valueOf(file.get("absolutePath")),output);}
 }
 private static Long id(Map<String,Object> body,String key,boolean zero){try{long v=new BigDecimal(String.valueOf(body.get(key))).longValueExact();if(v<0 || !zero&&v==0)throw new NumberFormatException();return v;}catch(RuntimeException e){throw new ServiceException("事件或版本参数无效，请刷新后重试");}}
}
