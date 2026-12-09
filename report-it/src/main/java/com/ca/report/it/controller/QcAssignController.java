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
import com.ruoyi.common.enums.BusinessType;
import com.ca.report.it.service.QcAssignmentService;

/**
 * 质控事项分配（机构×事项→填写人）
 */
@Controller
@RequestMapping("/qc/assign")
public class QcAssignController extends BaseController
{
    private String prefix = "qc/assign";

    @Autowired
    private QcAssignmentService assignmentService;

    @GetMapping
    public String assign(@RequestParam(value = "orgId", required = false) Long orgId, ModelMap model)
    {
        List<com.ca.report.it.domain.QcOrg> orgs = assignmentService.selectableOrgs();
        if (orgId == null && !orgs.isEmpty())
        {
            orgId = orgs.get(0).getOrgId();
        }
        model.addAttribute("orgs", orgs);
        model.addAttribute("orgId", orgId);
        if (orgId != null)
        {
            model.addAttribute("data", assignmentService.pageData(orgId));
        }
        return prefix + "/assign";
    }

    @Log(title = "质控事项分配", businessType = BusinessType.UPDATE)
    @PostMapping("/save")
    @ResponseBody
    public AjaxResult save(@RequestBody Map<String, Object> body)
    {
        if (body == null || body.get("orgId") == null)
        {
            throw new com.ruoyi.common.exception.ServiceException("请选择有效机构");
        }
        Long orgId;
        try
        {
            orgId = new java.math.BigDecimal(String.valueOf(body.get("orgId"))).longValueExact();
            if (orgId <= 0) { throw new NumberFormatException(); }
        }
        catch (ArithmeticException | NumberFormatException e)
        {
            throw new com.ruoyi.common.exception.ServiceException("机构编号无效");
        }
        Object rawRows = body.get("rows");
        if (!(rawRows instanceof List<?>))
        {
            throw new com.ruoyi.common.exception.ServiceException("分配明细格式无效");
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) rawRows;
        int saved = assignmentService.save(orgId, rows);
        return AjaxResult.success("已保存 " + saved + " 条分配并同步任务");
    }
}
