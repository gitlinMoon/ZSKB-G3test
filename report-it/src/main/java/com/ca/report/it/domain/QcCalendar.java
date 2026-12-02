package com.ca.report.it.domain;

import java.io.Serializable;

/**
 * 上报日历 qc_it_calendar
 */
public class QcCalendar implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long calId;
    /** 事项代码或包代码 P1-P5 */
    private String code;
    private String batch;
    /** 需上报月份，如 1,4,7,10 */
    private String months;
    private Integer remindDay;
    private String remindNote;
    private Integer deadlineDay;
    /** 1=截止日跨月 */
    private String deadlineNextMonth;
    private String enabled;
    private String targetLabel;
    private String validationMessage;
    public String getTargetLabel() { return targetLabel; }
    public void setTargetLabel(String value) { targetLabel=value; }
    public String getValidationMessage() { return validationMessage; }
    public void setValidationMessage(String value) { validationMessage=value; }

    public Long getCalId() { return calId; }
    public void setCalId(Long calId) { this.calId = calId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getBatch() { return batch; }
    public void setBatch(String batch) { this.batch = batch; }
    public String getMonths() { return months; }
    public void setMonths(String months) { this.months = months; }
    public Integer getRemindDay() { return remindDay; }
    public void setRemindDay(Integer remindDay) { this.remindDay = remindDay; }
    public String getRemindNote() { return remindNote; }
    public void setRemindNote(String remindNote) { this.remindNote = remindNote; }
    public Integer getDeadlineDay() { return deadlineDay; }
    public void setDeadlineDay(Integer deadlineDay) { this.deadlineDay = deadlineDay; }
    public String getDeadlineNextMonth() { return deadlineNextMonth; }
    public void setDeadlineNextMonth(String deadlineNextMonth) { this.deadlineNextMonth = deadlineNextMonth; }
    public String getEnabled() { return enabled; }
    public void setEnabled(String enabled) { this.enabled = enabled; }
}
