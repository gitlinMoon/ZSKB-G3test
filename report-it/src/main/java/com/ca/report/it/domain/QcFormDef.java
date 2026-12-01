package com.ca.report.it.domain;

import java.io.Serializable;

/**
 * 表单定义 qc_it_form_def（form_json 内含 fields/sections/section_fields）
 */
public class QcFormDef implements Serializable
{
    private static final long serialVersionUID = 1L;

    private String formId;
    private String name;
    /** package合并包/standalone单项/ledger在线台账 */
    private String type;
    /** 1=常驻入口，不按日历生成任务 */
    private String alwaysOn;
    private String formJson;
    private Integer version;
    private String status;

    public String getFormId() { return formId; }
    public void setFormId(String formId) { this.formId = formId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getAlwaysOn() { return alwaysOn; }
    public void setAlwaysOn(String alwaysOn) { this.alwaysOn = alwaysOn; }
    public String getFormJson() { return formJson; }
    public void setFormJson(String formJson) { this.formJson = formJson; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
