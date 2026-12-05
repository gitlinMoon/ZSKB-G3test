package com.ca.report.it.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Param;

/** Immutable package membership and exactly-once package operation receipts. */
public interface QcPackageMapper {
    Map<String,Object> selectBatchByTask(Long taskId);
    Map<String,Object> selectBatchByKey(@Param("orgId") Long orgId,@Param("year") Integer year,@Param("code") String code,@Param("period") String period);
    Map<String,Object> selectBatchForUpdate(Long batchId);
    List<Long> selectMemberTaskIds(Long batchId);
    int insertBatch(Map<String,Object> batch);
    int insertMember(@Param("batchId") Long batchId,@Param("taskId") Long taskId);
    Map<String,Object> selectRequest(@Param("batchId") Long batchId,@Param("actorId") Long actorId,@Param("requestKey") String requestKey);
    Map<String,Object> selectRequestForUpdate(@Param("batchId") Long batchId,@Param("actorId") Long actorId,@Param("requestKey") String requestKey);
    int insertRequest(Map<String,Object> request);
    List<Map<String,Object>> selectRequests(Long batchId);
}
