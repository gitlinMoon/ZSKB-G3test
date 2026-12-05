package com.ca.report.it.controller;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.service.QcAnnualPackageService;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.exception.ServiceException;

/** Saves new or explicitly edited cases; immutable annual records never become batch submissions. */
@Controller
@RequestMapping("/qc/annual-package")
public class QcAnnualPackageController {
    @Autowired private QcAnnualPackageService packages;

    @GetMapping("/fill/{anchorTaskId}")
    public String fill(@PathVariable Long anchorTaskId,ModelMap model) {
        model.addAttribute("data",packages.open(anchorTaskId));return "qc/package/annual";
    }

    @PostMapping("/save") @ResponseBody
    @Log(title="年度合并材料保存",businessType=BusinessType.UPDATE)
    public AjaxResult save(@RequestBody Map<String,Object> body) {
        if(body==null || !(body.get("members") instanceof List<?> rows) || rows.isEmpty() || rows.size()>10)
            throw new ServiceException("请刷新后保存完整的年度合并事项");
        List<Map<String,Object>> members=new ArrayList<>();int changes=0;
        for(Object raw:rows) {
            if(!(raw instanceof Map<?,?> source) || !(source.get("records") instanceof List<?> records) || records.size()>100)
                throw new ServiceException("年度材料记录格式无效");
            Map<String,Object> member=new LinkedHashMap<>();
            member.put("collectionTaskId",number(source,"collectionTaskId",false));member.put("rowRevision",number(source,"rowRevision",true));
            List<Map<String,Object>> parsed=new ArrayList<>();
            for(Object value:records) {
                if(!(value instanceof Map<?,?> record) || !(record.get("valuesJson") instanceof String json) || json.isBlank())
                    throw new ServiceException("请填写每条案例的有效内容");
                Map<String,Object> row=new LinkedHashMap<>();
                boolean fresh=record.get("recordId")==null;
                if(fresh && record.get("recordRevision")!=null)throw new ServiceException("新增案例不应指定旧版本");
                row.put("recordId",fresh?null:number(record,"recordId",false));
                row.put("recordRevision",fresh?null:number(record,"recordRevision",true));
                row.put("valuesJson",json);row.put("operationKey",key(record,"operationKey"));parsed.add(row);changes++;
            }
            member.put("records",parsed);members.add(member);
        }
        if(changes==0)throw new ServiceException("请先新增或编辑至少一条案例");
        return AjaxResult.success(packages.save(number(body,"anchorTaskId",false),key(body,"requestKey"),members));
    }
    private static String key(Map<?,?> source,String name) {
        if(!(source.get(name) instanceof String value)||!value.matches("[A-Za-z0-9_-]{16,64}"))
            throw new ServiceException("保存标识无效，请刷新后重试");return value;
    }
    private static Long number(Map<?,?> source,String name,boolean zero) {
        try {
            if(!(source.get(name) instanceof Number))throw new NumberFormatException();
            long value=new BigDecimal(source.get(name).toString()).longValueExact();
            if(value<0 || (!zero&&value==0))throw new NumberFormatException();return value;
        }catch(NumberFormatException|ArithmeticException e){throw new ServiceException("年度任务或案例版本无效，请刷新页面");}
    }
}
