package com.ca.report.it.service;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.PageUtils;
import com.ruoyi.system.service.ISysDeptService;

/** QC configuration editing is separate from system super-administration. */
@Service
public class QcConfigService
{
    @Autowired private QcScopeService scope;
    @Autowired private QcOrgMapper orgs;
    @Autowired private QcItemMapper items;
    @Autowired private QcFormDefMapper forms;
    @Autowired private ISysDeptService depts;

    public void checkAdmin()
    { if (!scope.isGroupAdmin()) { throw new ServiceException("仅集团质控管理员可维护质控配置"); } }

    public List<QcOrg> orgPage(QcOrg query)
    { checkAdmin(); PageUtils.startPage(); return orgs.selectOrgList(query); }
    public List<QcItem> itemPage(QcItem query)
    { checkAdmin(); PageUtils.startPage(); return items.selectItemList(query); }
    public QcOrg org(Long id)
    { checkAdmin(); var org=orgs.selectOrgById(id); if(org==null)throw new ServiceException("机构不存在，请刷新列表"); return org; }
    public QcItem item(Long id)
    { checkAdmin(); var item=items.selectItemById(id); if(item==null)throw new ServiceException("事项不存在，请刷新列表"); return item; }

    public List<Map<String,Object>> leaderCandidates()
    { checkAdmin(); return orgs.selectLeaderCandidates(); }

    @Transactional
    public void saveOrg(QcOrg org)
    {
        checkAdmin();
        if (!java.util.Set.of("0","1").contains(org.getStatus()==null?"":org.getStatus()))
        { throw new ServiceException("请选择有效的机构状态"); }
        if(org.getOrgId()!=null) { org(org.getOrgId()); }
        text(org.getOrgCode(),"机构编号",16); text(org.getOrgName(),"机构名称",64);
        if(org.getDeptId()==null || depts.selectDeptById(org.getDeptId())==null)
        { throw new ServiceException("请选择有效的绑定部门"); }
        var bound=orgs.selectOrgByDeptId(org.getDeptId());
        if(bound!=null && !bound.getOrgId().equals(org.getOrgId()))
        { throw new ServiceException("该部门已绑定其他机构"); }
        if(org.getLeaderId()!=null && leaderCandidates().stream().noneMatch(user ->
                org.getLeaderId().equals(((Number)user.get("userId")).longValue()) &&
                org.getDeptId().equals(((Number)user.get("deptId")).longValue())))
        { throw new ServiceException("负责人须为绑定部门内启用且具备机构负责人角色的用户，请重新选择；暂不指定可留空"); }
        if(org.getOrgId()!=null)
        {
            if(!org(org.getOrgId()).getOrgCode().equals(org.getOrgCode()))
            { throw new ServiceException("已有机构编号不可修改"); }
            orgs.updateOrgDetails(org);
        }
        else { orgs.insertOrg(org); }
    }

    @Transactional
    public void changeOrgStatus(Long id,String status)
    {
        org(id);
        if(!"0".equals(status)&&!"1".equals(status)) { throw new ServiceException("机构状态无效"); }
        var update=new QcOrg(); update.setOrgId(id);update.setStatus(status);orgs.updateOrg(update);
    }

    @Transactional
    public void saveItem(QcItem item)
    {
        checkAdmin();
        if(item.getItemId()==null)throw new ServiceException("请选择要编辑的事项");
        var existing=items.selectItemForUpdate(item.getItemId());
        if(existing==null)throw new ServiceException("事项不存在，请刷新列表");
        text(item.getName(),"事项名称",64);
        if(item.getCategory()!=null && item.getCategory().length()>32)throw new ServiceException("分类不能超过32字");
        if(!java.util.Set.of("A","B","C").contains(item.getAutoLevel()==null?"":item.getAutoLevel()))throw new ServiceException("请选择有效的判分级别");
        if(!"0".equals(item.getStatus())&&!"1".equals(item.getStatus()))throw new ServiceException("请选择有效的事项状态");
        if(item.getScore()==null||item.getScore().signum()<0||item.getScore().compareTo(new java.math.BigDecimal("9999.99"))>0||item.getScore().stripTrailingZeros().scale()>2)
        { throw new ServiceException("分值必须为非负数，最多两位小数且不超过9999.99"); }
        if(item.getNo()==null||item.getNo()<0)throw new ServiceException("排序号必须为非负整数");
        if(item.getFormId()==null||forms.selectFormById(item.getFormId())==null)throw new ServiceException("所属表单不存在");
        items.updateItem(item);
    }

    public Map<String,Object> rule(Long id)
    {
        var item=item(id);var form=forms.selectFormById(item.getFormId());
        var labels=new java.util.LinkedHashMap<String,String>();
        if(form!=null && form.getFormJson()!=null)
        {
            var schema=com.alibaba.fastjson2.JSON.parseObject(form.getFormJson());
            var fields=schema.getJSONArray("fields");
            if(fields!=null)for(Object raw:fields){var field=(com.alibaba.fastjson2.JSONObject)raw;labels.put(field.getString("key"),field.getString("label"));}
        }
        return Map.of("item",item,"fieldLabels",labels);
    }

    private void text(String value,String label,int max)
    { if(value==null||value.isBlank()||value.length()>max)throw new ServiceException(label+"必填且不能超过"+max+"字"); }
}
