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
}
