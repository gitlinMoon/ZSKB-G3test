package com.ca.report.it.mapper;

import java.util.Date;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** Read-only dashboard projections sourced strictly from existing QC workflow and channel tables. */
public interface QcDashboardMapper
{
    List<Map<String, Object>> selectOrgTaskSnapshots(@Param("year") int year, @Param("orgId") Long orgId);

    List<Map<String, Object>> selectSubmissionAttachmentCounts(@Param("subIds") List<Long> subIds);

    List<String> selectFillerAssignedItemCodes(@Param("year") int year, @Param("orgId") Long orgId, @Param("userId") Long userId);

    List<Map<String, Object>> selectOrgBfStatus(@Param("year") int year, @Param("orgId") Long orgId);

    int countOrgSjxhActiveEvents(@Param("year") int year, @Param("orgId") Long orgId,
                                 @Param("startAt") Date startAt, @Param("endAt") Date endAt);

    List<Map<String, Object>> selectOrgSjxhMonthlyTasks(@Param("year") int year, @Param("orgId") Long orgId);

    List<Map<String, Object>> selectReviewerTasks(@Param("year") int year, @Param("reviewerId") Long reviewerId);

    Long selectActiveReviewerReadOnly(@Param("userId") Long userId);
}
