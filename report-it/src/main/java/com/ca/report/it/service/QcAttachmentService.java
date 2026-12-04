package com.ca.report.it.service;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Date;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import com.ruoyi.common.config.RuoYiConfig;
import com.ruoyi.common.constant.Constants;
import com.ruoyi.common.exception.file.FileSizeLimitExceededException;
import com.ruoyi.common.exception.file.FileNameLengthLimitExceededException;
import com.ruoyi.common.exception.file.InvalidExtensionException;
import com.ruoyi.common.utils.DateUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.common.utils.file.FileUploadUtils;
import com.ruoyi.common.utils.file.MimeTypeUtils;
import com.ca.report.it.domain.QcAttachment;
import com.ca.report.it.mapper.QcAttachmentMapper;
import com.ca.report.it.mapper.QcSubmissionMapper;
import com.ca.report.it.mapper.QcTaskMapper;
import com.ca.report.it.mapper.QcZgzlMapper;
import com.ca.report.it.domain.QcTask;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.ShiroUtils;

/**
 * 附件上传与下载（先落 biz_id=0 行，提交时回填业务ID）
 */
@Service
public class QcAttachmentService
{
    /** 合规留痕场景：照片 + 常见文档 */
    private static final String[] ALLOWED = MimeTypeUtils.DEFAULT_ALLOWED_EXTENSION;

    @Autowired
    private QcAttachmentMapper attachmentMapper;
    @Autowired private QcScopeService scopeService;
    @Autowired private QcSubmissionMapper submissionMapper;
    @Autowired private QcTaskMapper taskMapper;
    @Autowired private QcZgzlMapper zgzlMapper;
    @Autowired private QcWorkflowService workflowService;
    @Autowired private QcAnnualMaterialService annualMaterials;

    /** @return {attId, url} */
    public QcAttachment upload(MultipartFile file, String fieldKey, Long taskId) throws Exception
    {
        if (file == null || file.isEmpty())
        {
            throw new com.ruoyi.common.exception.ServiceException("上传文件为空");
        }
        QcTask task = taskId == null ? null : taskMapper.selectTaskById(taskId);
        if (task == null) { throw new ServiceException("请选择有效的填报任务后上传"); }
        scopeService.checkTaskWriteAccess(task);
        var workflow = workflowService.window(taskId);
        if (workflow != null && "ANNUAL_COUNT".equals(workflow.getScoringMode()))
        { annualMaterials.checkCollectionWrite(taskId); }
        else if (workflow != null)
        {
            // Uploading a new file does not change a frozen material snapshot.
            workflowService.checkSubmit(task, submissionMapper.selectSubmissionByTaskId(taskId));
        }
        String baseDir = RuoYiConfig.getProfile() + "/qc/" + DateUtils.dateTimeNow("yyyyMM");
        String path;
        try { path = FileUploadUtils.upload(baseDir, file, ALLOWED); }
        catch (InvalidExtensionException e)
        { throw new ServiceException("不支持该文件格式，请上传以下格式：" + String.join("、", ALLOWED)); }
        catch (FileNameLengthLimitExceededException e)
        { throw new ServiceException("文件名过长，请缩短至" + FileUploadUtils.DEFAULT_FILE_NAME_LENGTH + "个字符以内后重新上传"); }
        catch (FileSizeLimitExceededException e)
        { throw new ServiceException("文件超过服务端大小限制，请压缩或拆分后上传；服务端单文件上限为" + (FileUploadUtils.DEFAULT_MAX_SIZE / 1024 / 1024) + "MB"); }
        QcAttachment att = new QcAttachment();
        att.setTaskId(taskId);
        att.setOrgId(task.getOrgId());
        att.setUploadedBy(ShiroUtils.getUserId());
        att.setBizType("submission");
        att.setBizId(0L);
        att.setFieldKey(fieldKey == null || fieldKey.isEmpty() ? "file" : fieldKey);
        att.setFileName(file.getOriginalFilename());
        att.setFilePath(path);
        att.setFileSize(file.getSize());
        att.setMime(file.getContentType());
        att.setSha1(sha1(file));
        attachmentMapper.insertAttachment(att);
        att.setFilePath(path);
        return att;
    }

    /** 输出流式下载；绝对路径 = 磁盘profile根 + 去掉 /profile 前缀 */
    public QcAttachment resolveForDownload(Long attId)
    {
        QcAttachment att = attachmentMapper.selectAttachmentById(attId);
        if (att == null)
        {
            return null;
        }
        Long orgId = linkedOrg(att);
        if (orgId == null) { throw new ServiceException("附件归属无法确认，请联系管理员核对"); }
        checkOrg(orgId);
        if (att.getBizId() != null && att.getBizId() > 0)
        {
            if ("submission".equals(att.getBizType()))
            {
                var sub = submissionMapper.selectSubmissionById(att.getBizId());
                scopeService.checkTaskAccess(sub == null ? null : taskMapper.selectTaskById(sub.getTaskId()));
            }
            else if ("zgzl".equals(att.getBizType()))
            {
                scopeService.checkLedgerAccess(zgzlMapper.selectZgzlById(att.getBizId()));
            }
        }
        if (att.getBizId() == null || att.getBizId() == 0L)
        {
            if (!ShiroUtils.getUserId().equals(att.getUploadedBy()))
            { throw new ServiceException("无权访问他人尚未提交的附件"); }
        }
        att.setFilePath(StringUtils.replaceOnce(att.getFilePath(), Constants.RESOURCE_PREFIX, RuoYiConfig.getProfile()));
        return att;
    }

    public record Preview(QcAttachment attachment, String contentType) { }

    /** Preview and download share exactly the same current task/institution authorization. */
    public Preview resolveForPreview(Long attId)
    {
        QcAttachment attachment = resolveForDownload(attId);
        if (attachment == null) { throw new ServiceException("附件不存在，请刷新材料后重试"); }
        String contentType = com.ca.report.it.util.QcAttachmentPreview.contentType(
                attachment.getFilePath(), attachment.getFileName());
        return new Preview(attachment, contentType);
    }

    private void checkOrg(Long orgId)
    {
        if (scopeService.isGroupAdmin()) { return; }
        if (!scopeService.canReadOrg(orgId))
        { throw new ServiceException("无权访问其他机构附件"); }
    }

    private Long linkedOrg(QcAttachment att)
    {
        if (att.getBizId() != null && att.getBizId() > 0)
        {
            if ("submission".equals(att.getBizType()))
            {
                var sub = submissionMapper.selectSubmissionById(att.getBizId());
                var task = sub == null ? null : taskMapper.selectTaskById(sub.getTaskId());
                return task == null ? null : task.getOrgId();
            }
            if ("zgzl".equals(att.getBizType()))
            {
                var ledger = zgzlMapper.selectZgzlById(att.getBizId());
                return ledger == null ? null : ledger.getOrgId();
            }
            return null;
        }
        return att.getOrgId();
    }

    /** 提交事务内锁定并检查附件，禁止不存在编号、跨机构和重挂他人材料。 */
    public void validateForSubmission(Long attId, QcTask task, Long subId, String fieldKey)
    {
        scopeService.checkTaskAccess(task);
        QcAttachment att = attachmentMapper.selectAttachmentForUpdate(attId);
        if (att == null) { throw new ServiceException("附件不存在：" + attId); }
        boolean linked = att.getBizId() != null && att.getBizId() > 0;
        boolean sameTask = linked && "submission".equals(att.getBizType()) && task.getTaskId().equals(att.getTaskId());
        if (linked && !sameTask) { throw new ServiceException("附件已关联其他任务，不能重复使用"); }
        if (!task.getTaskId().equals(att.getTaskId())) { throw new ServiceException("附件上传目标任务不匹配，请重新上传"); }
        Long orgId = linkedOrg(att);
        if (!task.getOrgId().equals(orgId) || !fieldKey.equals(att.getFieldKey()))
        { throw new ServiceException("附件机构或字段不匹配"); }
        if (!linked && !ShiroUtils.getUserId().equals(att.getUploadedBy()))
        { throw new ServiceException("不能提交他人上传的附件"); }
    }

    private String sha1(MultipartFile file) throws Exception
    {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        try (InputStream in = file.getInputStream())
        {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0)
            {
                md.update(buf, 0, n);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest())
        {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    public void touchUploadTime(QcAttachment att)
    {
        att.setUploadTime(new Date());
    }
}
