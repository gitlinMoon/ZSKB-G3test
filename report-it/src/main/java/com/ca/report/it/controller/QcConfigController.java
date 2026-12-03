package com.ca.report.it.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ca.report.it.domain.QcCalendar;
import com.ca.report.it.domain.QcItem;
import com.ca.report.it.domain.QcOrg;

/**
 * 质控配置维护：上报日历 / 机构 / 事项（基础字段）
 */
@Controller
@RequestMapping("/qc/config")
public class QcConfigController extends BaseController
{
    private String prefix = "qc/config";

    @Autowired
    private com.ruoyi.system.service.ISysDeptService deptService;

    @Autowired private com.ca.report.it.service.QcConfigService configService;

    @Autowired private com.ca.report.it.service.QcCalendarService calendarService;

    // ============ 上报日历 ============

    @GetMapping("/calendar")
    public String calendar(ModelMap model)
    {
        model.addAttribute("targets",calendarService.targets());
        return prefix + "/calendar";
    }
    @PostMapping("/calendar/list") @ResponseBody
    public TableDataInfo calendarList(QcCalendar query)
    { return getDataTable(calendarService.page(query)); }
    @PostMapping("/calendar/get/{calId}") @ResponseBody
    public AjaxResult calendarGet(@PathVariable Long calId)
    { return AjaxResult.success(calendarService.get(calId)); }
    @PostMapping("/calendar/save") @ResponseBody
    public AjaxResult calendarSave(QcCalendar cal)
    { calendarService.save(cal); return AjaxResult.success("排程已保存；已有任务和历史裁定不自动改写"); }
    @PostMapping("/calendar/remove/{calId}") @ResponseBody
    public AjaxResult calendarRemove(@PathVariable Long calId)
    { calendarService.remove(calId); return AjaxResult.success("已删除排程，已有任务保留"); }

    // ============ 机构 ============

    @GetMapping("/org")
    public String org(ModelMap model)
    {
        configService.checkAdmin();
        com.ruoyi.common.core.domain.entity.SysDept query = new com.ruoyi.common.core.domain.entity.SysDept();
        query.setStatus("0");
        model.addAttribute("depts", deptService.selectDeptList(query));
        model.addAttribute("leaders", configService.leaderCandidates());
        return prefix + "/org";
    }

    @PostMapping("/org/list")
    @ResponseBody
    public TableDataInfo orgList(QcOrg query)
    {
        return getDataTable(configService.orgPage(query));
    }

    @PostMapping("/org/save")
    @ResponseBody
    public AjaxResult orgSave(QcOrg org)
    {
        configService.saveOrg(org);
        return AjaxResult.success("已保存");
    }

    @PostMapping("/org/get/{orgId}")
    @ResponseBody
    public AjaxResult orgGet(@PathVariable Long orgId)
    { return AjaxResult.success(configService.org(orgId)); }

    @PostMapping("/org/status")
    @ResponseBody
    public AjaxResult orgStatus(Long orgId, String status)
    {
        configService.changeOrgStatus(orgId,status);
        return AjaxResult.success("0".equals(status) ? "机构已启用" : "机构已停用");
    }

    // ============ 事项 ============

    @GetMapping("/item")
    public String item()
    {
        configService.checkAdmin();
        return prefix + "/item";
    }

    @PostMapping("/item/list")
    @ResponseBody
    public TableDataInfo itemList(QcItem query)
    {
        return getDataTable(configService.itemPage(query));
    }

    @PostMapping("/item/get/{itemId}")
    @ResponseBody
    public AjaxResult itemGet(@PathVariable Long itemId)
    {
        return AjaxResult.success(configService.item(itemId));
    }

    @PostMapping("/item/save")
    @ResponseBody
    public AjaxResult itemSave(QcItem item)
    {
        configService.saveItem(item);
        return AjaxResult.success("已保存，历史提交和已裁定结果保持不变");
    }

    @PostMapping("/item/rule/{itemId}")
    @ResponseBody
    public AjaxResult itemRule(@PathVariable Long itemId)
    { return AjaxResult.success(configService.rule(itemId)); }
}
