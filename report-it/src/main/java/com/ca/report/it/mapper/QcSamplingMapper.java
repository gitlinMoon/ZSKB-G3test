package com.ca.report.it.mapper;

import java.util.Date;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcSampleBatch;
import com.ca.report.it.domain.QcSampleMember;
import com.ca.report.it.domain.QcSampleReviewTask;

/** Cohort locks and immutable sampling membership; write callers must use a transaction. */
public interface QcSamplingMapper
{
    int insertOpenBatch(QcSampleBatch batch);
    QcSampleBatch selectBatch(@Param("batchId") Long batchId);
    QcSampleBatch selectBatchByKeyForUpdate(@Param("policyVersion") String policyVersion, @Param("finalEndAt") Date finalEndAt);
    int sealBatch(QcSampleBatch batch);
    List<Map<String,Object>> selectCohortForUpdate(@Param("policyVersion") String policyVersion, @Param("finalEndAt") Date finalEndAt);
    Long selectCancelledObligationForUpdate(@Param("obligationId") Long obligationId);
    int countUnsealedPriorAnnualCohorts(@Param("policyVersion") String policyVersion,@Param("finalEndAt") Date finalEndAt);
    int insertMember(QcSampleMember member);
    List<QcSampleMember> selectMembers(@Param("batchId") Long batchId);
    List<QcSampleMember> selectMembersForUpdate(@Param("batchId") Long batchId);
    int completeMember(QcSampleMember member);
    int insertReviewTask(QcSampleReviewTask task);
    QcSampleReviewTask selectReviewTask(@Param("reviewTaskId") Long reviewTaskId);
    QcSampleReviewTask selectReviewTaskForUpdate(@Param("reviewTaskId") Long reviewTaskId);
    /** Empty reviewerId never means an unrestricted queue. */
    List<Map<String,Object>> selectReviewList(Map<String,Object> params);
    List<Long> selectActiveReviewerIdsForUpdate();
    List<Long> selectPendingReviewerIdsForUpdate(@Param("reviewerIds") List<Long> reviewerIds);
    List<QcSampleReviewTask> selectUnassignedForUpdate();
    int assignReviewTask(@Param("reviewTaskId") Long reviewTaskId, @Param("reviewerId") Long reviewerId, @Param("now") Date now);
    List<QcSampleBatch> selectReadyBatches(@Param("now") Date now, @Param("limit") int limit);
}
