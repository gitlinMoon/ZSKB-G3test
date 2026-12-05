package com.ca.report.it.controller;

import java.math.BigDecimal;
import java.util.*;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.service.*;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.config.RuoYiConfig;
import com.ruoyi.common.constant.Constants;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.common.utils.file.FileUtils;

/** One stable annual entry, one real session/case per record, immutable reviewed material. */
@Controller
@RequestMapping("/qc/annual")
public class QcAnnualMaterialController
{
    @Autowired private QcAnnualMaterialService materials;
    @Autowired private QcAnnualMaterialMapper annual;
    @Autowired private QcWorkflowService workflows;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcAttachmentMapper attachments;
    @Autowired private QcScopeService scope;

    @GetMapping("/collection/{taskId}")
    public String collection(@PathVariable Long taskId,ModelMap model)
    {
        model.addAttribute("data",materials.data(taskId));return "qc/annual/collection";
    }

    @GetMapping("/snapshot/{taskId}")
    public String snapshot(@PathVariable Long taskId,ModelMap model)
    {
        var task=tasks.selectTaskById(taskId);scope.checkTaskAccess(task);
        var window=workflows.window(taskId);var frozen=workflows.frozen(taskId);
        if(window==null || !"ANNUAL_COUNT".equals(window.getScoringMode()) || frozen==null)
        { throw new ServiceException("该阶段尚未形成冻结快照"); }
        var collection=annual.selectCollection(window.getCollectionTaskId());
        if(collection==null)throw new ServiceException("年度材料集合不存在");
        // A reassigned current collection must not remove the original filler's frozen-stage access.
        var data=new HashMap<String,Object>();data.put("collection",collection);data.put("task",task);data.put("workflow",window);
        data.put("formJson",frozen.getFormSnapshotJson()==null?"{}":frozen.getFormSnapshotJson());
        var rows=new ArrayList<Map<String,Object>>();
        for(var raw:annual.selectSnapshotRecords(frozen.getFreezeId()))
        {
            var row=new HashMap<String,Object>();
            for(String key:List.of("recordId","subId","formSnapshotJson","valuesJson","initialDeduct"))row.put(key,raw.get(key));
            row.put("formJson",raw.get("formSnapshotJson"));row.put("canEdit",false);
            var files=new ArrayList<Map<String,Object>>();
            for(var a:attachments.selectAttachmentsByBiz("submission",((Number)row.get("subId")).longValue()))
            {
                var file=new HashMap<String,Object>();file.put("fieldKey",a.getFieldKey());file.put("attId",a.getAttId());
                file.put("fileName",a.getFileName());file.put("url","/qc/annual/snapshot/"+taskId+"/att/"+a.getAttId());files.add(file);
            }
            row.put("attachments",files);
            rows.add(row);
        }
        data.put("records",rows);data.put("canWrite",false);data.put("frozenSnapshot",true);
        data.put("snapshot",frozen);data.put("writeUnavailableReason","阶段冻结快照仅供查看，请从年度材料入口新增记录");
        data.put("declarationSnapshot",com.alibaba.fastjson2.JSON.parseObject(frozen.getRuleSnapshotJson()).getJSONObject("declarationSnapshot"));
        model.addAttribute("data",data);return "qc/annual/collection";
    }

    @PostMapping("/declaration") @ResponseBody
    @Log(title="年度未发生类型声明",businessType=BusinessType.UPDATE)
    public AjaxResult declaration(@RequestBody Map<String,Object> body)
    {
        if(!(body.get("types") instanceof List<?> raw) || raw.stream().anyMatch(v->!(v instanceof String)))throw new ServiceException("请选择有效操作类型");
        try {
            Long id=new BigDecimal(String.valueOf(body.get("collectionTaskId"))).longValueExact();
            Long revision=new BigDecimal(String.valueOf(body.get("rowRevision"))).longValueExact();
            return AjaxResult.success(materials.saveDeclaration(id,raw.stream().map(String::valueOf).toList(),body.get("note")==null?"":String.valueOf(body.get("note")),revision));
        }catch(NumberFormatException|ArithmeticException e){throw new ServiceException("年度任务或版本参数无效");}
    }

    @GetMapping("/snapshot/{taskId}/att/{attId}")
    public void snapshotAttachment(@PathVariable Long taskId,@PathVariable Long attId,HttpServletResponse response)throws Exception
    {
        scope.checkTaskAccess(tasks.selectTaskById(taskId));
        var window=workflows.window(taskId);var frozen=workflows.frozen(taskId);
        if(window==null || frozen==null || !"ANNUAL_COUNT".equals(window.getScoringMode()))
        { throw new ServiceException("阶段快照不存在"); }
        for(var row:annual.selectSnapshotRecords(frozen.getFreezeId()))
        {
            for(var attachment:attachments.selectAttachmentsByBiz("submission",((Number)row.get("subId")).longValue()))
            {
                if(attId.equals(attachment.getAttId()) && window.getCollectionTaskId().equals(attachment.getTaskId()))
                {
                    String path=StringUtils.replaceOnce(attachment.getFilePath(),Constants.RESOURCE_PREFIX,RuoYiConfig.getProfile());
                    response.setContentType("application/octet-stream");response.setHeader("X-Content-Type-Options","nosniff");
                    response.setHeader("Cache-Control","private, no-store, max-age=0");
                    FileUtils.setAttachmentResponseHeader(response,attachment.getFileName());
                    try(var stream=response.getOutputStream()){FileUtils.writeBytes(path,stream);}return;
                }
            }
        }
        throw new org.apache.shiro.authz.UnauthorizedException("附件不属于本次阶段材料快照");
    }

    @Log(title="年度累计材料",businessType=BusinessType.UPDATE)
    @PostMapping("/record") @ResponseBody
    public AjaxResult save(@RequestBody Map<String,Object> body)
    {
        if(!(body.get("valuesJson") instanceof String values))throw new ServiceException("材料格式错误");
        return AjaxResult.success(materials.saveRecord(id(body,"collectionTaskId",false),optionalId(body,"recordId"),values,
                body.get("requestKey") instanceof String key?key:null,id(body,"collectionRevision",true),optionalRevision(body,"recordRevision")));
    }

    @Log(title="撤回年度业务记录",businessType=BusinessType.UPDATE)
    @PostMapping("/record/withdraw") @ResponseBody
    public AjaxResult withdraw(@RequestBody Map<String,Object> body)
    {
        materials.withdrawRecord(id(body,"collectionTaskId",false),id(body,"recordId",false),id(body,"recordRevision",true));
        return AjaxResult.success("已撤回该条记录，历史保留");
    }
    private static Long optionalId(Map<String,Object> body,String key){return body.get(key)==null?null:id(body,key,false);}
    private static Long optionalRevision(Map<String,Object> body,String key){return body.get(key)==null?null:id(body,key,true);}
    private static Long id(Map<String,Object> body,String key,boolean zero)
    {
        try{long value=new BigDecimal(String.valueOf(body.get(key))).longValueExact();if(value<0 || (!zero&&value==0))throw new NumberFormatException();return value;}
        catch(RuntimeException e){throw new ServiceException("年度任务或版本参数无效，请刷新后重试");}
    }
}
