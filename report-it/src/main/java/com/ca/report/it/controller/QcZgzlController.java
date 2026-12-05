package com.ca.report.it.controller;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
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
import com.ca.report.it.domain.QcZgzl;
import com.ca.report.it.service.QcZgzlService;

/**
 * 整改台账（在线维护）
 */
@Controller
@RequestMapping("/qc/zgzl")
public class QcZgzlController extends BaseController
{
    private String prefix = "qc/zgzl";

    @Autowired
    private QcZgzlService zgzlService;
    @Autowired private com.ca.report.it.service.QcScopeService scope;

    @GetMapping
    public String zgzl(ModelMap model)
    {
        scope.checkNonReviewAccess();
        return "redirect:/qc/corrective";
    }

    @GetMapping("/legacy")
    public String legacy(ModelMap model)
    {
        model.addAttribute("orgs", zgzlService.manageableOrgs());
        model.addAttribute("canManage", false);
        return prefix + "/zgzl";
    }

    @PostMapping("/list")
    @ResponseBody
    public TableDataInfo list(QcZgzl query)
    {
        List<QcZgzl> list = zgzlService.selectZgzlPage(query);
        return getDataTable(list);
    }

    @GetMapping("/owners")
    @ResponseBody
    public AjaxResult owners(@RequestParam("orgId") Long orgId)
    {
        return AjaxResult.success().put("data", zgzlService.owners(orgId));
    }

    @Log(title = "整改台账新增", businessType = BusinessType.INSERT)
    @PostMapping("/add")
    @ResponseBody
    public AjaxResult add(@RequestBody Map<String, Object> body)
    {
        return AjaxResult.success("已新增整改条目", zgzlService.add(body));
    }

    @Log(title = "整改台账编辑", businessType = BusinessType.UPDATE)
    @PostMapping("/edit")
    @ResponseBody
    public AjaxResult edit(@RequestBody Map<String, Object> body)
    {
        zgzlService.edit(body);
        return AjaxResult.success();
    }

    @Log(title = "整改台账闭环", businessType = BusinessType.UPDATE)
    @PostMapping("/close")
    @ResponseBody
    public AjaxResult close(@RequestBody Map<String, Object> body)
    {
        zgzlService.close(body);
        return AjaxResult.success();
    }
}
