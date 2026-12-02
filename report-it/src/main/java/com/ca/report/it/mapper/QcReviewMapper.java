package com.ca.report.it.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcReview;

/**
 * 集团抽验复核 数据层
 */
public interface QcReviewMapper
{
    public int insertReview(QcReview review);
    public List<Map<String, Object>> selectSubmissionReviews(Long subId);
    public Map<String,Object> selectCorrectionRequest(@Param("subId") Long subId,@Param("requestKey") String requestKey);

    public List<Map<String, Object>> selectReviewList(Map<String, Object> params);
}
