package com.ca.report.it.domain;

import java.io.Serializable;
import java.util.Date;

/**
 * 附件 qc_it_attachment（submission 提交照片/文件 与 zgzl 整改证据共用）
 */
public class QcAttachment implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long attId;
    private Long orgId;
    private Long uploadedBy;
    private Long taskId;
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public Long getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(Long uploadedBy) { this.uploadedBy = uploadedBy; }
    /** submission/zgzl */
    private String bizType;
    private Long bizId;
    private String fieldKey;
    private String fileName;
    private String filePath;
    private Long fileSize;
    private String mime;
    private String sha1;
    private Date uploadTime;

    public Long getAttId() { return attId; }
    public void setAttId(Long attId) { this.attId = attId; }
    public String getBizType() { return bizType; }
    public void setBizType(String bizType) { this.bizType = bizType; }
    public Long getBizId() { return bizId; }
    public void setBizId(Long bizId) { this.bizId = bizId; }
    public String getFieldKey() { return fieldKey; }
    public void setFieldKey(String fieldKey) { this.fieldKey = fieldKey; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public String getFilePath() { return filePath; }
    public void setFilePath(String filePath) { this.filePath = filePath; }
    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }
    public String getMime() { return mime; }
    public void setMime(String mime) { this.mime = mime; }
    public String getSha1() { return sha1; }
    public void setSha1(String sha1) { this.sha1 = sha1; }
    public Date getUploadTime() { return uploadTime; }
    public void setUploadTime(Date uploadTime) { this.uploadTime = uploadTime; }
}
