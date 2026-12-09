package com.ca.report.it.controller;

import java.util.Map;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.service.QcBfService;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.utils.file.FileUtils;

/** Read-only original evidence and explicit operator mailbox reads. No mail upload or send endpoint. */
@Controller
@RequestMapping("/qc/bf")
public class QcBfController {
    @Autowired private QcBfService bf;
    @GetMapping("/task/{taskId}")
    public String task(@PathVariable Long taskId,ModelMap model){model.addAttribute("data",bf.pageData(taskId));return "qc/bf/task";}
    @GetMapping
    public String operator(ModelMap model){model.addAttribute("status",bf.status());return "qc/bf/operator";}
    @PostMapping("/scan") @ResponseBody
    @Log(title="BF邮箱只读收报",businessType=BusinessType.IMPORT)
    public AjaxResult scan(@RequestParam(defaultValue="2000") int limit){bf.checkOps();var result=bf.scanInbox(limit);return Boolean.TRUE.equals(result.get("success"))?AjaxResult.success(result):AjaxResult.error("邮箱本轮读取未完成，已保存的原件保留，请检查读取状态后重试").put("data",result);}
    @GetMapping("/review/{reviewTaskId}/freeze/{freezeId}")
    public String review(@PathVariable Long reviewTaskId,@PathVariable Long freezeId,ModelMap model){model.addAttribute("data",bf.reviewMaterial(reviewTaskId,freezeId));return "qc/bf/review";}
    @GetMapping("/mail/{mailId}/raw")
    public void raw(@PathVariable Long mailId,@RequestParam(required=false) Long reviewTaskId,@RequestParam(required=false) Long freezeId,HttpServletResponse response)throws Exception{download(bf.resolveRaw(mailId,reviewTaskId,freezeId),response);}
    @GetMapping("/part/{partId}")
    public void part(@PathVariable Long partId,@RequestParam(required=false) Long reviewTaskId,@RequestParam(required=false) Long freezeId,HttpServletResponse response)throws Exception{download(bf.resolvePart(partId,reviewTaskId,freezeId),response);}
    private void download(Map<String,Object> file,HttpServletResponse response)throws Exception{
        byte[] bytes=(byte[])file.get("bodyBytes");response.setContentType("application/octet-stream");FileUtils.setAttachmentResponseHeader(response,String.valueOf(file.get("fileName")));
        response.setContentLengthLong(bytes.length);response.setHeader("X-Content-Type-Options","nosniff");response.setHeader("Cache-Control","private, no-store, max-age=0");response.setHeader("Content-Security-Policy","sandbox; default-src 'none'");response.setHeader("Referrer-Policy","no-referrer");response.getOutputStream().write(bytes);
    }
}
