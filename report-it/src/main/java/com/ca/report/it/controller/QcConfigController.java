package com.ca.report.it.controller;

import org.springframework.beans.factory.annotation.Autowired;import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;
import com.ca.report.it.domain.QcCalendar;
import com.ca.report.it.domain.QcItem;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.mapper.QcCalendarMapper;
import com.ca.report.it.mapper.QcItemMapper;
import com.ca.report.it.mapper.QcOrgMapper;

/**
 * 质控配置维护：上报日历 / 机构 / 事项（基础字段）
 */
@Controller
@RequestMapping("/qc/config")
public class QcConfigController extends BaseController
{
    private String prefix = "qc/config";

    @Autowired
    private QcCalendarMapper calendarMapper;

    @Autowired
    private QcOrgMapper orgMapper;

    @Autowired
    private QcItemMapper itemMapper;

    @Autowired
    private com.ruoyi.system.service.ISysDeptService deptService;

    private void checkAdmin()
    {
        if (!ShiroUtils.getSysUser().isAdmin() && !ShiroUtils.getSubject().hasRole("qc_admin"))
        {
            throw new ServiceException("仅集团管理员可维护质控配置");
        }
    }

    // ============ 上报日历 ============

    @GetMapping("/calendar")
    public String calendar()
    {
        return prefix + "/calendar";
    }

    @PostMapping("/calendar/list")
    @ResponseBody
    public TableDataInfo calendarList(QcCalendar query)
    {
        startPage();
        return getDataTable(calendarMapper.selectCalendarList(query));
    }

    @PostMapping("/calendar/save")
    @ResponseBody
    public AjaxResult calendarSave(QcCalendar cal)
    {
        checkAdmin();
        if (cal.getCode() == null || cal.getCode().trim().isEmpty()
                || cal.getBatch() == null || cal.getBatch().trim().isEmpty()
                || cal.getMonths() == null || cal.getMonths().trim().isEmpty())
        {
            throw new ServiceException("批次代码、批次、上报月份必填");
        }
        for (String s : cal.getMonths().split(","))
        {
            try
            {
                int m = Integer.parseInt(s.trim());
                if (m < 1 || m > 12)
                {
                    throw new NumberFormatException();
                }
            }
            catch (Exception e)
            {
                throw new ServiceException("上报月份格式错误，应为 1-12 逗号分隔，如 1,4,7,10");
            }
        }
        if (cal.getCalId() == null)
        {
            if (calendarMapper.selectByCodeBatch(cal) != null)
            {
                throw new ServiceException("该批次代码+批次已存在，请直接编辑");
            }
            calendarMapper.insertCalendar(cal);
            return AjaxResult.success("新增成功");
        }
        calendarMapper.updateCalendar(cal);
        return AjaxResult.success("已保存");
    }

    @PostMapping("/calendar/remove/{calId}")
    @ResponseBody
    public AjaxResult calendarRemove(@PathVariable Long calId)
    {
        checkAdmin();
        calendarMapper.deleteCalendarById(calId);
        return AjaxResult.success("已删除");
    }

    // ============ 机构 ============

    @GetMapping("/org")
    public String org(ModelMap model)
    {
        com.ruoyi.common.core.domain.entity.SysDept query = new com.ruoyi.common.core.domain.entity.SysDept();
        query.setStatus("0");
        model.addAttribute("depts", deptService.selectDeptList(query));
        return prefix + "/org";
    }

    @PostMapping("/org/list")
    @ResponseBody
    public TableDataInfo orgList(QcOrg query)
    {
        startPage();
        return getDataTable(orgMapper.selectOrgList(query));
    }

    @PostMapping("/org/save")
    @ResponseBody
    public AjaxResult orgSave(QcOrg org)
    {
        checkAdmin();
        boolean statusOnly = org.getOrgId() != null
                && (org.getOrgCode() == null || org.getOrgCode().trim().isEmpty())
                && (org.getOrgName() == null || org.getOrgName().trim().isEmpty())
                && org.getDeptId() == null;
        if (!statusOnly && (org.getOrgCode() == null || org.getOrgCode().trim().isEmpty()
                || org.getOrgName() == null || org.getOrgName().trim().isEmpty()
                || org.getDeptId() == null))
        {
            throw new ServiceException("机构编号、名称、绑定部门必填");
        }
        if (org.getOrgId() == null)
        {
            if (orgMapper.selectOrgByDeptId(org.getDeptId()) != null)
            {
                throw new ServiceException("该部门已绑定其他机构");
            }
            if (org.getStatus() == null)
            {
                org.setStatus("0");
            }
            orgMapper.insertOrg(org);
            return AjaxResult.success("新增成功");
        }
        orgMapper.updateOrg(org);
        return AjaxResult.success("已保存");
    }

    // ============ 事项 ============

    @GetMapping("/item")
    public String item()
    {
        return prefix + "/item";
    }

    @PostMapping("/item/list")
    @ResponseBody
    public TableDataInfo itemList(QcItem query)
    {
        startPage();
        return getDataTable(itemMapper.selectItemList(query));
    }

    @PostMapping("/item/get/{itemId}")
    @ResponseBody
    public AjaxResult itemGet(@PathVariable Long itemId)
    {
        return AjaxResult.success(itemMapper.selectItemById(itemId));
    }

    @PostMapping("/item/save")
    @ResponseBody
    public AjaxResult itemSave(QcItem item)
    {
        checkAdmin();
        if (item.getItemId() == null)
        {
            throw new ServiceException("事项新增请走初始化脚本（需配置 rule_json）");
        }
        itemMapper.updateItem(item);
        return AjaxResult.success("已保存");
    }
}
