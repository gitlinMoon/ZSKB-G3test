package com.ca.report.it.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcSubmission;

/**
 * 提交记录 qc_it_submission Mapper
 */
public interface QcSubmissionMapper
{
    public QcSubmission selectSubmissionByTaskId(Long taskId);

    public QcSubmission selectSubmissionById(Long subId);

    public int insertSubmission(QcSubmission submission);

    public List<QcSubmission> selectSubmissionHistory(Long taskId);
    public QcSubmission selectSubmissionForUpdate(Long subId);
    public QcSubmission selectLatestForUpdate(Long taskId);
    public QcSubmission selectByRequest(@Param("taskId") Long taskId, @Param("requestKey") String requestKey);
    public int withdrawSubmission(@Param("subId") Long subId, @Param("actor") Long actor);
    public int withdrawSubmissionAt(@Param("subId") Long subId, @Param("actor") Long actor, @Param("acceptedAt") java.util.Date acceptedAt);

    public int updateSubmissionStatus(QcSubmission submission);

    /** 年度内（period_key 前缀匹配）该机构该事项所有提交的 values_json */
    public List<String> selectYearSubValues(@Param("orgId") Long orgId, @Param("itemId") Long itemId, @Param("prefix") String prefix);

    /** 年度内按批次统计已提交任务数：[{batch, cnt}] */
    public List<Map<String, Object>> countYearBatches(@Param("orgId") Long orgId, @Param("itemId") Long itemId, @Param("prefix") String prefix);
}
