package com.ca.report.it.mapper;
import java.util.*;
import org.apache.ibatis.annotations.Param;
public interface QcRbMapper {
 Map<String,Object> calendar(Long taskId);
 int insertCalendar(Map<String,Object> row);
 int submittedAttachment(@Param("taskId") Long taskId,@Param("attId") Long attId,@Param("field") String field);
}
