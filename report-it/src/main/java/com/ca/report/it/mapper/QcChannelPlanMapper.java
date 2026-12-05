package com.ca.report.it.mapper;
import java.util.*;
import org.apache.ibatis.annotations.Param;
public interface QcChannelPlanMapper {
    Map<String,Object> plan(int year);
    int countMailBindings();
    List<Map<String,Object>> reminders(@Param("now") java.util.Date now);
    int insertPlan(Map<String,Object> row);
    int insertTask(Map<String,Object> row);
    List<Map<String,Object>> taskRows(int year);
    Map<String,Object> task(@Param("orgId") Long orgId,@Param("code") String code,@Param("period") String period);
}
