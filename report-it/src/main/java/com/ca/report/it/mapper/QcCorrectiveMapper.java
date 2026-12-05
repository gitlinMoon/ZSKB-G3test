package com.ca.report.it.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Param;
public interface QcCorrectiveMapper {
    Map<String,Object> selectCurrentVerdict(@Param("taskId") Long taskId);
    Long selectFirstRecordTask(@Param("recordId") Long recordId,@Param("subId") Long subId);
    List<Map<String,Object>> selectSourceObligations(@Param("sourceTaskId") Long sourceTaskId,@Param("collectionTaskId") Long collectionTaskId);
    List<Map<String,Object>> selectBaseIssues(@Param("orgId") Long orgId,@Param("itemId") Long itemId,@Param("baseIssueKey") String baseIssueKey);
    List<Integer> selectSourceYears(@Param("limit") int limit);
    List<Long> selectDeferredReady(@Param("year") int year,@Param("limit") int limit);
    List<Long> selectUnboundActive(@Param("limit") int limit);
    int insertTask(com.ca.report.it.domain.QcTask task);
    int insertReminder(Map<String,Object> row);
    List<Map<String,Object>> selectReminders(Map<String,Object> query);
    Map<String,Object> selectDynamicTaskDetail(@Param("taskId") Long taskId);
    List<Map<String,Object>> selectRecordScope(@Param("taskId") Long taskId);
    List<Map<String,Object>> selectObligationList(Map<String,Object> query);
}
