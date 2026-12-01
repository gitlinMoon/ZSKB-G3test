package com.ca.report.it.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;
import com.ca.report.it.domain.QcFormDef;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.domain.QcSubmission;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.mapper.QcAttachmentMapper;
import com.ca.report.it.mapper.QcFormDefMapper;
import com.ca.report.it.mapper.QcSubmissionMapper;
import com.ca.report.it.mapper.QcTaskMapper;
import com.ca.report.it.util.QcFormUtils;

/**
 * 填报与提交 Service 实现
 */
@Service
public class QcSubmissionServiceImpl implements IQcSubmissionService
{
    @Autowired
    private QcTaskMapper taskMapper;

    @Autowired
    private QcFormDefMapper formMapper;

    @Autowired
    private QcSubmissionMapper submissionMapper;

    @Autowired
    private QcAttachmentMapper attachmentMapper;
    @Autowired
    private QcAttachmentService attachmentService;

    @Autowired
    private QcScopeService scopeService;

    @Autowired
    private IQcScoringService scoringService;

    @Autowired
    private com.ruoyi.system.service.ISysConfigService configService;

    /** 逾期提交开关：参数 qc.overdue.allowSubmit，缺省视为允许 */
    private boolean overdueSubmitAllowed()
    {
        String v = configService.selectConfigByKey("qc.overdue.allowSubmit");
        return !"false".equalsIgnoreCase(v);
    }

    @Override
    public Map<String, Object> getFillData(Long taskId)
    {
        QcTask task = checkReadable(taskId);
        QcFormDef form = formMapper.selectFormById(task.getFormId());
        if (form == null)
        {
            throw new ServiceException("表单定义不存在：" + task.getFormId());
        }
        QcSubmission submission = submissionMapper.selectSubmissionByTaskId(taskId);
        Map<String, Object> taskInfo = new HashMap<>();
        taskInfo.put("orgCode", task.getOrgCode());
        taskInfo.put("itemName", task.getItemName());
        taskInfo.put("itemCode", task.getItemCode());
        taskInfo.put("periodKey", task.getPeriodKey());
        taskInfo.put("dueDate", task.getDueDate() == null ? "" : com.ruoyi.common.utils.DateUtils.parseDateToStr("yyyy-MM-dd", task.getDueDate()));
        taskInfo.put("status", task.getStatus());
        Map<String, Object> data = new HashMap<>();
        data.put("taskInfo", taskInfo);
        data.put("task", task);
        data.put("formId", form.getFormId());        data.put("formName", form.getName());
        data.put("formVersion", form.getVersion());
        // 合并包表单按当前任务事项过滤出对应节
        data.put("formJson", QcFormUtils.filterForItem(form.getFormJson(), task.getItemNo()));
        data.put("valuesJson", submission == null ? "{}" : submission.getValuesJson());
        data.put("submission", submission);
        if (submission != null)
        {
            List<Map<String, Object>> atts = new ArrayList<>();
            for (com.ca.report.it.domain.QcAttachment att : attachmentMapper.selectAttachmentsByBiz("submission", submission.getSubId()))
            {
                Map<String, Object> a = new HashMap<>();
                a.put("attId", att.getAttId());
                a.put("fieldKey", att.getFieldKey());
                a.put("fileName", att.getFileName());
                a.put("url", "/qc/task/att/" + att.getAttId());
                atts.add(a);
            }
            data.put("attachments", atts);
        }
        return data;
    }

    @Override
    @Transactional
    public Map<String, Object> submit(Long taskId, String valuesJson)
    {
        QcTask task = checkReadable(taskId);
        boolean wasOverdue = "已逾期".equals(task.getStatus());
        if (wasOverdue && !overdueSubmitAllowed())
        {
            throw new ServiceException("任务已逾期且系统配置不允许逾期提交");
        }
        if (!"待填报".equals(task.getStatus()) && !"已提交".equals(task.getStatus()) && !wasOverdue)
        {
            throw new ServiceException("任务当前状态「" + task.getStatus() + "」不允许提交");
        }
        QcFormDef form = formMapper.selectFormById(task.getFormId());
        JSONObject values;
        try
        {
            values = JSON.parseObject(valuesJson);
        }
        catch (Exception e)
        {
            throw new ServiceException("填报数据格式错误");
        }
        // 合并包表单按事项过滤，校验与附件推导只针对本节字段
        JSONObject fj = JSON.parseObject(QcFormUtils.filterForItem(form.getFormJson(), task.getItemNo()));
        validateRequired(fj, values);

        QcSubmission sub = submissionMapper.selectSubmissionByTaskId(taskId);
        for (Object fo : fj.getJSONArray("fields"))
        {
            JSONObject field = (JSONObject) fo;
            if (!"photo".equals(field.getString("type")) && !"file".equals(field.getString("type"))) { continue; }
            Object raw = values.get(field.getString("key"));
            if (raw == null) { continue; }
            if (!(raw instanceof JSONArray)) { throw new ServiceException("附件字段必须为编号数组"); }
            for (Object value : (JSONArray) raw)
            {
                if (!(value instanceof Number)) { throw new ServiceException("附件编号必须为数字"); }
                long attId;
                try { attId = new java.math.BigDecimal(String.valueOf(value)).longValueExact(); }
                catch (Exception e) { throw new ServiceException("附件编号格式错误"); }
                if (attId <= 0) { throw new ServiceException("附件编号格式错误"); }
                attachmentService.validateForSubmission(attId, task, sub == null ? null : sub.getSubId(), field.getString("key"));
            }
        }
        int rows;
        if (sub == null)
        {
            sub = new QcSubmission();
            sub.setTaskId(taskId);
            sub.setFormVersion(form.getVersion());
            sub.setValuesJson(values.toJSONString());
            sub.setStatus("已提交");
            sub.setSubmitSource("pc");
            sub.setSubmittedBy(ShiroUtils.getUserId());
            rows = submissionMapper.insertSubmission(sub);
        }
        else
        {
            sub.setFormVersion(form.getVersion());
            sub.setValuesJson(values.toJSONString());
            sub.setStatus("已提交");
            sub.setSubmitSource("pc");
            sub.setSubmittedBy(ShiroUtils.getUserId());
            rows = submissionMapper.updateSubmission(sub);
        }
        if (rows != 1)
        {
            throw new ServiceException("提交保存失败");
        }
        // photo/file 字段的值即附件ID数组，按过滤后 form_json 类型推导回填业务ID
        List<Long> attIds = new ArrayList<>();
        for (Object fo : fj.getJSONArray("fields"))
        {
            JSONObject field = (JSONObject) fo;
            if (!"photo".equals(field.getString("type")) && !"file".equals(field.getString("type")))
            {
                continue;
            }
            JSONArray arr = values.getJSONArray(field.getString("key"));
            if (arr != null)
            {
                for (int i = 0; i < arr.size(); i++)
                {
                    Object v = arr.get(i);
                    if (v instanceof Number)
                    {
                        attIds.add(((Number) v).longValue());
                    }
                }
            }
        }
        if (!attIds.isEmpty())
        {
            attachmentMapper.linkAttachments("submission", sub.getSubId(), attIds);
        }
        QcTask upd = new QcTask();
        upd.setTaskId(taskId);
        upd.setStatus("已提交");
        taskMapper.updateTaskStatus(upd);
        // 逾期补交：冲销该期间此前记的缺口扣分
        if (wasOverdue)
        {
            scoringService.removePeriodDeduct(task.getOrgId(), task.getItemId(), task.getPeriodKey(), "period");
        }
        // A 级按规则自动判分，无规则或需人工认定转待复核
        String finalStatus = scoringService.scoreOnSubmit(task, sub);
        if (!"已提交".equals(finalStatus))
        {
            upd.setStatus(finalStatus);
            taskMapper.updateTaskStatus(upd);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("subId", sub.getSubId());
        result.put("taskStatus", finalStatus);
        return result;
    }

    private QcTask checkReadable(Long taskId)
    {
        QcTask task = taskMapper.selectTaskById(taskId);
        if (task == null)
        {
            throw new ServiceException("任务不存在");
        }
        if (!scopeService.isGroupAdmin())
        {
            QcOrg org = scopeService.currentOrg();
            if (org == null || !org.getOrgId().equals(task.getOrgId()))
            {
                throw new ServiceException("无权访问其他机构任务");
            }
        }
        return task;
    }

    /** 服务端必填校验：required=true 的字段值非空（photo/file 为非空数组） */
    private void validateRequired(JSONObject fj, JSONObject values)
    {
        List<String> missing = new ArrayList<>();
        for (Object fo : fj.getJSONArray("fields"))
        {
            JSONObject field = (JSONObject) fo;
            if (!Boolean.TRUE.equals(field.getBoolean("required")))
            {
                continue;
            }
            Object v = values.get(field.getString("key"));
            boolean empty = (v == null) || (v instanceof JSONArray && ((JSONArray) v).isEmpty())
                    || (v instanceof String && ((String) v).isEmpty());
            if (empty)
            {
                missing.add(field.getString("label"));
            }
        }
        if (!missing.isEmpty())
        {
            throw new ServiceException("必填项未填：" + String.join("、", missing));
        }
    }
}
