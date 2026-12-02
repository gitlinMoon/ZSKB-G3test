package com.ca.report.it.controller;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.exception.ServiceException;
import com.ca.report.it.service.IQcReviewService;

/**
 * 集团抽验复核
 */
@Controller
@RequestMapping("/qc/review")
public class QcReviewController extends BaseController
{
    private String prefix = "qc/review";

    @Autowired
    private IQcReviewService reviewService;

    @GetMapping
    public String review(org.springframework.ui.ModelMap model)
    {
        var data = reviewService.getReviewPageData();
        model.addAttribute("orgs", data.getOrgs());
        model.addAttribute("items", data.getItems());
        return prefix + "/review";
    }

    @PostMapping("/list")
    @ResponseBody
    public TableDataInfo list(@RequestParam(value = "q", required = false) String q,
                              @RequestParam(value = "orgCode", required = false) String orgCode,
                              @RequestParam(value = "itemCode", required = false) String itemCode,
                              @RequestParam(value = "autoLevel", required = false) String autoLevel)
    {
        Map<String, Object> query = new HashMap<>();
        query.put("q", q);
        query.put("orgCode", orgCode);
        query.put("itemCode", itemCode);
        query.put("autoLevel", autoLevel);
        List<Map<String, Object>> list = reviewService.selectReviewPage(query);
        return getDataTable(list);
    }

    @GetMapping("/material/{subId}")
    public String material(@org.springframework.web.bind.annotation.PathVariable Long subId,org.springframework.ui.ModelMap model)
    {
        model.addAttribute("data",reviewService.getReviewMaterial(subId));
        model.addAttribute("reviewMode",true);
        return "qc/task/fill";
    }

    @Log(title = "质控复核裁定", businessType = BusinessType.UPDATE)
    @PostMapping("/confirm")
    @ResponseBody
    public AjaxResult confirm(@RequestBody Map<String, Object> body)
    {
        return adjudicate(body,false);
    }

    @Log(title="质控结果更正",businessType=BusinessType.UPDATE)
    @PostMapping("/correct") @ResponseBody
    public AjaxResult correct(@RequestBody Map<String,Object> body)
    { return adjudicate(body,true); }

    private AjaxResult adjudicate(Map<String,Object> body,boolean correction)
    {
        Long subId;
        try
        {
            subId = new BigDecimal(String.valueOf(body.get("subId"))).longValueExact();
            if (subId <= 0) { throw new NumberFormatException(); }
        }
        catch (Exception e) { throw new ServiceException("请选择有效的提交记录"); }
        String conclusion = String.valueOf(body.get("conclusion"));
        BigDecimal deductAmount = null;
        if (body.get("deductAmount") != null && !String.valueOf(body.get("deductAmount")).isEmpty())
        {
            try
            {
                deductAmount = new BigDecimal(String.valueOf(body.get("deductAmount")));
            }
            catch (Exception e)
            {
                throw new ServiceException("扣分值格式错误");
            }
        }
        String deductReason = body.get("deductReason") == null ? null : String.valueOf(body.get("deductReason"));
        String comment = body.get("comment") == null ? null : String.valueOf(body.get("comment"));
        Object returnFlag = body.get("returnForCorrection");
        if (returnFlag != null && !(returnFlag instanceof Boolean))
        { throw new ServiceException("打回标记格式错误"); }
        if(correction)
        {
            Long revision;
            try { revision=new BigDecimal(String.valueOf(body.get("rowRevision"))).longValueExact();if(revision<0)throw new ArithmeticException(); }
            catch(RuntimeException e){throw new ServiceException("更正版本无效，请刷新材料页面");}
            reviewService.correct(subId,conclusion,deductAmount,deductReason,comment,Boolean.TRUE.equals(returnFlag),
                body.get("returnReason")==null?null:String.valueOf(body.get("returnReason")),
                body.get("correctionRequirement")==null?null:String.valueOf(body.get("correctionRequirement")),
                body.get("correctionReason")==null?null:String.valueOf(body.get("correctionReason")),revision,
                body.get("requestKey")==null?null:String.valueOf(body.get("requestKey")));
        }
        else reviewService.confirm(subId, conclusion, deductAmount, deductReason, comment,
            Boolean.TRUE.equals(returnFlag),
            body.get("returnReason") == null ? null : String.valueOf(body.get("returnReason")),
            body.get("correctionRequirement") == null ? null : String.valueOf(body.get("correctionRequirement")));
        return AjaxResult.success();
    }
}
