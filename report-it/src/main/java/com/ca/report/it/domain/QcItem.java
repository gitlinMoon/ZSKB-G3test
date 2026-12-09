package com.ca.report.it.domain;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 质控检查项 qc_it_item
 */
public class QcItem implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long itemId;
    private Integer no;
    private String code;
    private String name;
    private String category;
    private String channel; // 填报渠道
    /** A全自动判分/B自动记录+抽验/C现场 */
    private String autoLevel;
    private BigDecimal score;
    private String formId;
    private String ruleJson;
    /** 0启用 1停用 */
    private String status;

    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public Integer getNo() { return no; }
    public void setNo(Integer no) { this.no = no; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }
    public String getAutoLevel() { return autoLevel; }
    public void setAutoLevel(String autoLevel) { this.autoLevel = autoLevel; }
    public BigDecimal getScore() { return score; }
    public void setScore(BigDecimal score) { this.score = score; }
    public String getFormId() { return formId; }
    public void setFormId(String formId) { this.formId = formId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getRuleJson() { return ruleJson; }
    public void setRuleJson(String ruleJson) { this.ruleJson = ruleJson; }
}
