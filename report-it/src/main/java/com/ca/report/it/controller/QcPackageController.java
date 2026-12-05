package com.ca.report.it.controller;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.service.QcPackageService;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.exception.ServiceException;

/** Package membership and write authority are resolved by the service, never by the submitted list. */
@Controller
@RequestMapping("/qc/package")
public class QcPackageController {
    @Autowired private QcPackageService packages;

    @GetMapping("/fill/{anchorTaskId}")
    public String fill(@PathVariable Long anchorTaskId,ModelMap model) {
        model.addAttribute("data",packages.open(anchorTaskId));return "qc/package/fill";
    }

    @PostMapping("/submit") @ResponseBody
    @Log(title="质控合并填报",businessType=BusinessType.UPDATE)
    public AjaxResult submit(@RequestBody Map<String,Object> body) {
        return AjaxResult.success(packages.submit(number(body,"anchorTaskId",false),requestKey(body),members(body,false)));
    }

    @PostMapping("/withdraw") @ResponseBody
    @Log(title="质控合并材料撤回",businessType=BusinessType.UPDATE)
    public AjaxResult withdraw(@RequestBody Map<String,Object> body) {
        return AjaxResult.success(packages.withdraw(number(body,"anchorTaskId",false),requestKey(body),members(body,true)));
    }

    private static List<Map<String,Object>> members(Map<String,Object> body,boolean withdraw) {
        if(body==null || !(body.get("members") instanceof List<?> rows) || rows.isEmpty() || rows.size()>50)
            throw new ServiceException("请刷新后提交完整的合并填报内容");
        List<Map<String,Object>> result=new ArrayList<>();
        for(Object raw:rows) {
            if(!(raw instanceof Map<?,?> source))throw new ServiceException("合并填报内容格式无效");
            Map<String,Object> member=new LinkedHashMap<>();
            member.put("taskId",number(source,"taskId",false));member.put("rowRevision",number(source,"rowRevision",true));
            if(withdraw)member.put("subId",number(source,"subId",false));
            else {
                if(!(source.get("valuesJson") instanceof String value) || value.isBlank())throw new ServiceException("请填写每个事项的有效内容");
                member.put("valuesJson",value);
            }
            result.add(member);
        }
        return result;
    }
    private static String requestKey(Map<String,Object> body) {
        if(body==null || !(body.get("requestKey") instanceof String key) || !key.matches("[A-Za-z0-9_-]{16,64}"))
            throw new ServiceException("提交标识无效，请刷新后重试");
        return key;
    }
    private static Long number(Map<?,?> body,String key,boolean zero) {
        try {
            if(body==null || !(body.get(key) instanceof Number))throw new NumberFormatException();
            long value=new BigDecimal(body.get(key).toString()).longValueExact();
            if(value<0 || (!zero && value==0))throw new NumberFormatException();return value;
        }catch(NumberFormatException|ArithmeticException e){throw new ServiceException("合并任务或版本参数无效，请刷新页面");}
    }
}
