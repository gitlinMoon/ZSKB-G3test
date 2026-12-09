package com.ca.report.it.mapper;

import java.util.Date;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcTaskFreeze;

/** Dedicated sampled-review reads and append-only verdicts; no legacy annual score writes. */
public interface QcSampleVerdictMapper
{
    Long selectActiveReviewer(Long userId);
    Long selectActiveReviewerWithoutLock(Long userId);
    QcTaskFreeze selectFreezeById(Long freezeId);
    List<Map<String,Object>> selectHistory(@Param("orgId") Long orgId,@Param("itemId") Long itemId,
            @Param("beforeEndAt") Date beforeEndAt);
    List<Map<String,Object>> selectVerdicts(Long reviewTaskId);
    Map<String,Object> selectRequest(@Param("reviewTaskId") Long reviewTaskId,@Param("requestKey") String requestKey);
    int insertVerdict(Map<String,Object> verdict);
    int applyVerdict(Map<String,Object> verdict);
    int ensureYear(Integer year);
    Map<String,Object> lockYear(Integer year);
    Map<String,Object> selectYear(Integer year);
}
