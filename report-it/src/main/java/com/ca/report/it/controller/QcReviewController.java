package com.ca.report.it.controller;

import java.io.OutputStream;
import java.math.BigDecimal;
import java.util.Map;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.file.FileUtils;
import com.ca.report.it.service.QcSampleReviewService;

/** Dedicated reviewer inbox. Material identifiers always include the assigned review task. */
@Controller
@RequestMapping("/qc/review")
public class QcReviewController extends BaseController
{
    @Autowired private QcSampleReviewService reviews;

    @GetMapping
    public String review(ModelMap model)
    { model.addAllAttributes(reviews.pageData());return "qc/review/review"; }

    @PostMapping("/list") @ResponseBody
    public TableDataInfo list(@RequestParam Map<String,String> params)
    { return getDataTable(reviews.page(new java.util.HashMap<>(params))); }

    @GetMapping("/task/{reviewTaskId}")
    public String material(@PathVariable Long reviewTaskId,ModelMap model)
    { model.addAttribute("data",reviews.material(reviewTaskId));return "qc/review/material"; }

    @GetMapping("/task/{reviewTaskId}/history/{freezeId}")
    public String history(@PathVariable Long reviewTaskId,@PathVariable Long freezeId,ModelMap model)
    { model.addAttribute("data",reviews.history(reviewTaskId,freezeId));return "qc/review/material"; }

    @Log(title="抽样复核裁定",businessType=BusinessType.UPDATE)
    @PostMapping("/decide") @ResponseBody
    public AjaxResult decide(@RequestBody Map<String,Object> body)
    {
        if(Boolean.TRUE.equals(body.get("returnForCorrection")))throw new ServiceException("新流程不允许打回材料");
        BigDecimal amount=null;
        if(body.get("deductAmount")!=null && !String.valueOf(body.get("deductAmount")).isBlank())
        {
            try{amount=new BigDecimal(String.valueOf(body.get("deductAmount")));}
            catch(NumberFormatException e){throw new ServiceException("最终总扣分格式无效");}
        }
        Object facts=body.get("componentFacts");
        if(facts!=null && !(facts instanceof java.util.List<?>))throw new ServiceException("分项裁定须为完整列表");
        reviews.decideComponents(number(body,"reviewTaskId",false),text(body,"conclusion"),amount,text(body,"deductReason"),
                text(body,"comment"),text(body,"correctionReason"),number(body,"rowRevision",true),text(body,"requestKey"),
                facts==null?null:com.alibaba.fastjson2.JSON.parseArray(com.alibaba.fastjson2.JSON.toJSONString(facts)));
        return AjaxResult.success("裁定已保存，历史结果保留");
    }

    @Log(title="年度累计逐条复核",businessType=BusinessType.UPDATE)
    @PostMapping("/decideAnnual") @ResponseBody
    public AjaxResult decideAnnual(@RequestBody Map<String,Object> body)
    {
        if(Boolean.TRUE.equals(body.get("returnForCorrection")))throw new ServiceException("年度累计材料不允许打回");
        Object raw=body.get("records");
        if(!(raw instanceof java.util.List<?> values))throw new ServiceException("请提供逐条裁定列表");
        var records=new java.util.ArrayList<Map<String,Object>>();
        for(Object value:values)
        {
            if(!(value instanceof Map<?,?> map))throw new ServiceException("记录裁定格式错误");
            var copy=new java.util.HashMap<String,Object>();
            for(var entry:map.entrySet())if(entry.getKey() instanceof String key)copy.put(key,entry.getValue());
            records.add(copy);
        }
        reviews.decideAnnual(number(body,"reviewTaskId",false),records,text(body,"comment"),text(body,"correctionReason"),
                number(body,"rowRevision",true),text(body,"requestKey"));
        return AjaxResult.success("已逐条裁定，材料定档并保留历史");
    }

    @GetMapping("/material/{subId}")
    public String legacyMaterial(@PathVariable Long subId)
    { throw new ServiceException("旧材料复核入口已停用，请从本人抽样复核任务进入"); }

    @PostMapping({"/confirm","/correct"}) @ResponseBody
    public AjaxResult legacyDecision()
    { throw new ServiceException("旧复核入口已停用，请刷新页面后处理本人抽样复核任务"); }

    @GetMapping("/task/{reviewTaskId}/freeze/{freezeId}/att/{attId}")
    public void download(@PathVariable Long reviewTaskId,@PathVariable Long freezeId,@PathVariable Long attId,
                         HttpServletResponse response)throws Exception
    {
        var attachment=reviews.resolveAttachment(reviewTaskId,freezeId,attId);
        privateResponse(response);
        response.setContentType("application/octet-stream");
        FileUtils.setAttachmentResponseHeader(response,attachment.getFileName());
        try(OutputStream stream=response.getOutputStream()){FileUtils.writeBytes(attachment.getFilePath(),stream);}
    }

    @GetMapping("/task/{reviewTaskId}/freeze/{freezeId}/att/{attId}/preview")
    public void preview(@PathVariable Long reviewTaskId,@PathVariable Long freezeId,@PathVariable Long attId,
                        HttpServletResponse response)throws Exception
    {
        var preview=reviews.previewAttachment(reviewTaskId,freezeId,attId);
        privateResponse(response);response.setContentType(preview.contentType());
        String name=FileUtils.percentEncode(preview.attachment().getFileName());
        response.setHeader("Content-Disposition","inline; filename=\""+name+"\"; filename*=utf-8''"+name);
        response.setHeader("X-Frame-Options","SAMEORIGIN");
        try(OutputStream stream=response.getOutputStream()){FileUtils.writeBytes(preview.attachment().getFilePath(),stream);}
    }

    private static void privateResponse(HttpServletResponse response)
    {
        response.setHeader("Cache-Control","private, no-store, max-age=0");response.setHeader("Pragma","no-cache");
        response.setHeader("X-Content-Type-Options","nosniff");response.setHeader("Referrer-Policy","no-referrer");
    }
    private static String text(Map<String,Object> body,String key)
    { return body.get(key)==null?null:String.valueOf(body.get(key)); }
    private static Long number(Map<String,Object> body,String key,boolean zero)
    {
        try{long value=new BigDecimal(String.valueOf(body.get(key))).longValueExact();
            if(value<0 || (!zero && value==0))throw new NumberFormatException();return value;}
        catch(ArithmeticException|NumberFormatException e){throw new ServiceException("复核任务或版本参数无效，请刷新页面");}
    }
}
