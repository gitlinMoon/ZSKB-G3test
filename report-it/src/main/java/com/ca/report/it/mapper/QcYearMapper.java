package com.ca.report.it.mapper;

import java.util.Date;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** Explicit expected inventory and immutable year results; never writes legacy scores. */
public interface QcYearMapper
{
    int ensureYear(Integer year);
    Map<String,Object> selectYear(Integer year);
    Map<String,Object> lockYear(Integer year);
    List<Integer> selectUnfrozenYears(@Param("limit") int limit);
    List<Map<String,Object>> selectWorkflows(Integer year);
    List<Map<String,Object>> selectExpectedItems(Integer year);
    List<Map<String,Object>> selectExpectedTasks(Integer year);
    List<Map<String,Object>> selectStates(Integer year);
    List<Map<String,Object>> selectSavedResults(Integer year);
    int insertExpectedItem(Map<String,Object> row);
    int insertExpectedTask(Map<String,Object> row);
    int sealManifest(Map<String,Object> year);
    int insertResult(Map<String,Object> row);
    int freezeYear(@Param("year") Integer year, @Param("now") Date now);
    int enableDynamicSources(Integer year);
    List<Map<String,Object>> selectSourceEvidence(@Param("year") Integer year);
    List<Map<String,Object>> selectSourceEvents(Integer year);
    Map<String,Object> selectSourceEvent(Long eventId);
    Map<String,Object> selectSourceEventByVersion(@Param("kind") String kind,@Param("versionId") Long versionId);
    int insertSourceEvent(Map<String,Object> row);
    int resolveSourceEvent(Map<String,Object> row);
    List<Map<String,Object>> selectObligations(@Param("year") Integer year);
    Map<String,Object> selectObligation(Long obligationId);
    Map<String,Object> selectObligationByKey(@Param("orgId") Long orgId,@Param("sourceItemId") Long sourceItemId,@Param("issueKey") String issueKey);
    List<Map<String,Object>> selectObligationEvents(Long sourceEventId);
    int insertObligation(Map<String,Object> row);
    int updateObligation(Map<String,Object> row);
    int insertObligationEvent(Map<String,Object> row);
    int refreshManifest(Map<String,Object> row);
    Map<String,Object> selectEventMonthRegistration(Long taskId);
    List<Map<String,Object>> selectEventMonthRegistrations(Integer year);
    List<Map<String,Object>> selectEventFirstReceipts(@Param("from") Date from,@Param("end") Date end);
}
