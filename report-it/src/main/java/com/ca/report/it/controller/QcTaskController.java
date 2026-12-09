package com.ca.report.it.controller;

import java.io.OutputStream;
import java.util.List;
import java.util.Map;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
import com.ruoyi.common.utils.file.FileUtils;
import com.ca.report.it.domain.QcAttachment;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.service.IQcSubmissionService;
import com.ca.report.it.service.IQcTaskService;
import com.ca.report.it.service.QcAttachmentService;

/**
 * 质控填报任务
 */
@Controller
@RequestMapping("/qc/task")
public class QcTaskController extends BaseController
{
    private String prefix = "qc/task";

    @Autowired
    private IQcTaskService taskService;

    @Autowired
    private IQcSubmissionService submissionService;

    @Autowired
    private QcAttachmentService attachmentService;

    @Autowired
    private com.ca.report.it.service.QcScopeService scopeService;

    @Autowired
    private com.ca.report.it.mapper.QcOrgMapper orgMapper;

    @Autowired
    private com.ca.report.it.mapper.QcTaskMapper taskMapper;

    @Autowired
    private com.ca.report.it.mapper.QcItemMapper itemMapper;
    @Autowired private com.ca.report.it.service.QcAnnualMaterialService annualMaterials;
    @Autowired private com.ca.report.it.service.QcWorkflowService workflows;

    @GetMapping
    public String task(org.springframework.ui.ModelMap model)
    {
        scopeService.checkNonReviewAccess();
        model.addAttribute("items", itemMapper.selectEnabledItems());
        if (!scopeService.isGroupAdmin() && scopeService.hasRole(com.ca.report.it.service.QcScopeService.ROLE_LEADER))
        { model.addAttribute("orgs",scopeService.managedOrgs()); }
        // 机构/期间过滤下拉仅集团管理员可见；机构用户服务端已锁定本机构
        if (scopeService.isGroupAdmin())
        {
            model.addAttribute("orgs", orgMapper.selectEnabledOrgs());
            List<String> years = taskMapper.selectTaskYears();
            // 数据里还没有的当年与次年也补进选项，任务未生成年份前可预选
            int businessYear = workflows.today().getYear();
            String cur = String.valueOf(businessYear);
            String next = String.valueOf(businessYear + 1);
            if (!years.contains(cur)) { years.add(cur); }
            if (!years.contains(next)) { years.add(next); }
            years.sort(java.util.Collections.reverseOrder());
            model.addAttribute("years", years);
        }
        return prefix + "/task";
    }

    @PostMapping("/list")
    @ResponseBody
    public TableDataInfo list(QcTask query)
    {
        List<QcTask> list = taskService.selectTaskPage(query);
        return getDataTable(list);
    }

    /** 填报页（已提交则回显只读差异由前端判断） */
    @GetMapping("/fill/{taskId}")
    public String fill(@PathVariable Long taskId, ModelMap model)
    {
        var requested=taskMapper.selectTaskById(taskId);
        if(requested!=null && "F_V3_2026_RB2".equals(requested.getFormId())){scopeService.checkTaskAccess(requested);return "redirect:/qc/rb/task/"+taskId;}
        var window=workflows.window(taskId);
        if(window!=null && "MAIL".equals(window.getSourceKind())){scopeService.checkTaskAccess(taskMapper.selectTaskById(taskId));return "redirect:/qc/bf/task/"+taskId;}
        if(window!=null && "EVENT".equals(window.getSourceKind())){scopeService.checkTaskAccess(taskMapper.selectTaskById(taskId));return "redirect:/qc/sjxh/check/"+taskId;}
        Long annualAnchor=annualMaterials.selectAnchorTaskId(taskId);
        if(annualAnchor!=null)
        {
            // Check access to the requested task as well as the collection entry.
            scopeService.checkTaskAccess(taskMapper.selectTaskById(taskId));
            if (taskId.equals(annualAnchor)) annualMaterials.checkFinalOpening(annualAnchor);
            return "redirect:/qc/annual/collection/"+annualAnchor;
        }
        Map<String, Object> data = submissionService.getFillData(taskId);
        model.addAttribute("data", data);
        return fillTemplate(data);
    }

    /** 只读查看（复核抽验用） */
    @GetMapping("/view/{taskId}")
    public String view(@PathVariable Long taskId, @RequestParam(required = false) Long subId, ModelMap model)
    {
        var requested=taskMapper.selectTaskById(taskId);
        if(requested!=null && "F_V3_2026_RB2".equals(requested.getFormId())){scopeService.checkTaskAccess(requested);return "redirect:/qc/rb/task/"+taskId+"?readOnly=true"+(subId==null?"":"&subId="+subId);}
        var window=workflows.window(taskId);
        if(window!=null && "MAIL".equals(window.getSourceKind())){scopeService.checkTaskAccess(taskMapper.selectTaskById(taskId));return "redirect:/qc/bf/task/"+taskId;}
        if(window!=null && "EVENT".equals(window.getSourceKind())){scopeService.checkTaskAccess(taskMapper.selectTaskById(taskId));return "redirect:/qc/sjxh/check/"+taskId;}
        Long annualAnchor=annualMaterials.selectAnchorTaskId(taskId);
        if(annualAnchor!=null)
        {
            scopeService.checkTaskAccess(taskMapper.selectTaskById(taskId));
            if(workflows.frozen(taskId)!=null)return "redirect:/qc/annual/snapshot/"+taskId;
            if (taskId.equals(annualAnchor)) annualMaterials.checkFinalOpening(annualAnchor);
            return "redirect:/qc/annual/collection/"+annualAnchor;
        }
        Map<String, Object> data = submissionService.getFillData(taskId, subId, false);
        data.put("forceReadOnly", true);
        model.addAttribute("data", data);
        return fillTemplate(data);
    }

    private String fillTemplate(Map<String,Object> data)
    {
        var schema=com.alibaba.fastjson2.JSON.parseObject(String.valueOf(data.get("formJson")));
        return schema!=null && "V3".equals(schema.getString("validationProfile")) ? prefix+"/fill-v3" : prefix+"/fill";
    }

    @Log(title = "质控填报", businessType = BusinessType.UPDATE)
    @PostMapping("/submit")
    @ResponseBody
    public AjaxResult submit(@RequestBody Map<String, Object> body)
    {
        Long taskId;
        try
        {
            taskId = new java.math.BigDecimal(String.valueOf(body == null ? null : body.get("taskId"))).longValueExact();
            if (taskId <= 0) { throw new NumberFormatException(); }
        }
        catch (ArithmeticException | NumberFormatException e)
        {
            throw new com.ruoyi.common.exception.ServiceException("请选择有效的填报任务");
        }
        if (!(body.get("valuesJson") instanceof String) || ((String) body.get("valuesJson")).isBlank())
        { throw new com.ruoyi.common.exception.ServiceException("请填写有效的表单数据"); }
        String valuesJson = (String) body.get("valuesJson");
        Long revision = requiredNumber(body, "rowRevision", true);
        String requestKey = body.get("requestKey") instanceof String ? (String) body.get("requestKey") : null;
        return AjaxResult.success(submissionService.submit(taskId, valuesJson, requestKey, revision));
    }

    @GetMapping("/history/{taskId}")
    public String history(@PathVariable Long taskId, ModelMap model)
    {
        model.addAttribute("taskId", taskId);
        model.addAttribute("versions", submissionService.history(taskId));
        return prefix + "/history";
    }

    @Log(title = "质控材料撤回", businessType = BusinessType.UPDATE)
    @PostMapping("/withdraw")
    @ResponseBody
    public AjaxResult withdraw(@RequestBody Map<String, Object> body)
    {
        submissionService.withdraw(requiredNumber(body,"taskId",false), requiredNumber(body,"subId",false), requiredNumber(body,"rowRevision",true));
        return AjaxResult.success("已撤回，原材料保留在提交历史中");
    }

    private Long requiredNumber(Map<String,Object> body, String key, boolean allowZero)
    {
        try
        {
            long value = new java.math.BigDecimal(String.valueOf(body == null ? null : body.get(key))).longValueExact();
            if (value < 0 || (!allowZero && value == 0)) { throw new NumberFormatException(); }
            return value;
        }
        catch (ArithmeticException | NumberFormatException e)
        { throw new com.ruoyi.common.exception.ServiceException("任务或版本参数无效，请刷新后重试"); }
    }

    @Log(title = "质控附件上传", businessType = BusinessType.IMPORT)
    @PostMapping("/upload")
    @ResponseBody
    public AjaxResult upload(@RequestParam("file") org.springframework.web.multipart.MultipartFile file,
                             @RequestParam(value = "fieldKey", required = false) String fieldKey,
                             @RequestParam("taskId") Long taskId) throws Exception
    {
        QcAttachment att = attachmentService.upload(file, fieldKey, taskId);
        return AjaxResult.success().put("attId", att.getAttId()).put("url", "/qc/task/att/" + att.getAttId())
                .put("fileName", att.getFileName())
                .put("previewUrl", com.ca.report.it.util.QcAttachmentPreview.supportsName(att.getFileName())
                        ? "/qc/task/att/" + att.getAttId() + "/preview" : null);
    }

    @GetMapping("/att/{attId}/preview")
    public void preview(@PathVariable Long attId, HttpServletResponse response) throws Exception
    {
        var preview = attachmentService.resolveForPreview(attId);
        var attachment = preview.attachment();
        response.setContentType(preview.contentType());
        String name = FileUtils.percentEncode(attachment.getFileName());
        response.setHeader("Content-Disposition", "inline; filename=\"" + name + "\"; filename*=utf-8''" + name);
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Cache-Control", "private, no-store, max-age=0");
        response.setHeader("Pragma", "no-cache");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Frame-Options", "SAMEORIGIN");
        try (OutputStream stream = response.getOutputStream())
        { FileUtils.writeBytes(attachment.getFilePath(), stream); }
    }

    @GetMapping("/att/{attId}")
    public void download(@PathVariable Long attId, HttpServletResponse response) throws Exception
    {
        QcAttachment att = attachmentService.resolveForDownload(attId);
        if (att == null)
        {
            response.setStatus(404);
            return;
        }
        response.setContentType("application/octet-stream");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Cache-Control", "private, no-store, max-age=0");
        response.setHeader("Pragma", "no-cache");
        response.setHeader("Referrer-Policy", "no-referrer");
        FileUtils.setAttachmentResponseHeader(response, att.getFileName());
        try (OutputStream os = response.getOutputStream())
        {
            FileUtils.writeBytes(att.getFilePath(), os);
        }
    }
}
