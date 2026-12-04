package com.ca.report.it.domain;

import java.io.Serializable;
import java.util.Date;

/** Global final-cutoff cohort. OPEN membership is guarded by the batch lock; SEALED never redraws. */
public class QcSampleBatch implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long batchId;
    private String policyVersion;
    private Date finalEndAt;
    private String status;
    private Integer registeredSize;
    private Integer populationSize;
    private Integer sampleSize;
    private Long seed;
    private String algorithm;
    private String populationHash;
    private Date createdAt;
    private Date sealedAt;

    public Long getBatchId() { return batchId; }
    public void setBatchId(Long value) { batchId = value; }
    public String getPolicyVersion() { return policyVersion; }
    public void setPolicyVersion(String value) { policyVersion = value; }
    public Date getFinalEndAt() { return finalEndAt; }
    public void setFinalEndAt(Date value) { finalEndAt = value; }
    public String getStatus() { return status; }
    public void setStatus(String value) { status = value; }
    public Integer getRegisteredSize() { return registeredSize; }
    public void setRegisteredSize(Integer value) { registeredSize = value; }
    public Integer getPopulationSize() { return populationSize; }
    public void setPopulationSize(Integer value) { populationSize = value; }
    public Integer getSampleSize() { return sampleSize; }
    public void setSampleSize(Integer value) { sampleSize = value; }
    public Long getSeed() { return seed; }
    public void setSeed(Long value) { seed = value; }
    public String getAlgorithm() { return algorithm; }
    public void setAlgorithm(String value) { algorithm = value; }
    public String getPopulationHash() { return populationHash; }
    public void setPopulationHash(String value) { populationHash = value; }
    public Date getCreatedAt() { return createdAt; }
    public void setCreatedAt(Date value) { createdAt = value; }
    public Date getSealedAt() { return sealedAt; }
    public void setSealedAt(Date value) { sealedAt = value; }
}
