package com.ca.report.it.mapper;

import java.util.Date;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** Explicit schedule activation and local notification outbox; never changes historical business rows. */
public interface QcScheduleMapper
{
    int ensurePlan(Map<String, Object> row);
    Map<String, Object> selectPlan(@Param("year") Integer year);
    Map<String, Object> lockPlan(@Param("year") Integer year);
    int activatePlan(@Param("year") Integer year, @Param("at") Date at);
    List<Map<String, Object>> selectRegistrations(@Param("year") Integer year);
    List<Map<String, Object>> selectReminderDefinitions(@Param("year") Integer year);
    int insertRegistration(Map<String, Object> row);
    int insertReminder(Map<String, Object> row);
    List<Map<String, Object>> selectTaskMetadata(Map<String, Object> query);
    List<Map<String, Object>> selectReadyReminders(@Param("now") Date now, @Param("limit") Integer limit);
    int markReminderReady(@Param("reminderId") Long reminderId, @Param("now") Date now);
    List<Map<String, Object>> selectReminders(Map<String, Object> query);
    List<Map<String, Object>> selectActivePendingTasks(Map<String, Object> query);
}
