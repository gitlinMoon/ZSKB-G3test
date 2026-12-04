package com.ca.report.it.domain;
import java.io.Serializable;
import java.util.Date;
/** One real training session/case; a new upload version does not create another business record. */
public class QcAnnualRecord implements Serializable {
    private static final long serialVersionUID=1L;
    private Long recordId,collectionTaskId,latestSubId,recordRevision,lockedSubId,lockedReviewTaskId;
    private Boolean withdrawn;
    private Date lockedAt;
    public Long getRecordId(){return recordId;} public void setRecordId(Long v){recordId=v;}
    public Long getCollectionTaskId(){return collectionTaskId;} public void setCollectionTaskId(Long v){collectionTaskId=v;}
    public Long getLatestSubId(){return latestSubId;} public void setLatestSubId(Long v){latestSubId=v;}
    public Long getRecordRevision(){return recordRevision;} public void setRecordRevision(Long v){recordRevision=v;}
    public Long getLockedSubId(){return lockedSubId;} public void setLockedSubId(Long v){lockedSubId=v;}
    public Long getLockedReviewTaskId(){return lockedReviewTaskId;} public void setLockedReviewTaskId(Long v){lockedReviewTaskId=v;}
    public Boolean getWithdrawn(){return withdrawn;} public void setWithdrawn(Boolean v){withdrawn=v;}
    public Date getLockedAt(){return lockedAt;} public void setLockedAt(Date v){lockedAt=v;}
}
