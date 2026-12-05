package com.ca.report.it.domain;
import java.io.Serializable;
import java.math.BigDecimal;
/** Annual business-record quota and explicit per-record scoring snapshot. */
public class QcAnnualCollection implements Serializable {
    private static final long serialVersionUID=1L;
    private Long collectionTaskId,orgId,itemId;
    private Integer assessmentYear,requiredCount;
    private BigDecimal missingPerRecord;
    private String recordRuleJson,eventDateField,declarationJson;
    public Long getCollectionTaskId(){return collectionTaskId;} public void setCollectionTaskId(Long v){collectionTaskId=v;}
    public Long getOrgId(){return orgId;} public void setOrgId(Long v){orgId=v;}
    public Long getItemId(){return itemId;} public void setItemId(Long v){itemId=v;}
    public Integer getAssessmentYear(){return assessmentYear;} public void setAssessmentYear(Integer v){assessmentYear=v;}
    public Integer getRequiredCount(){return requiredCount;} public void setRequiredCount(Integer v){requiredCount=v;}
    public BigDecimal getMissingPerRecord(){return missingPerRecord;} public void setMissingPerRecord(BigDecimal v){missingPerRecord=v;}
    public String getRecordRuleJson(){return recordRuleJson;} public void setRecordRuleJson(String v){recordRuleJson=v;}
    public String getEventDateField(){return eventDateField;} public void setEventDateField(String v){eventDateField=v;}
    public String getDeclarationJson(){return declarationJson;} public void setDeclarationJson(String v){declarationJson=v;}
}
