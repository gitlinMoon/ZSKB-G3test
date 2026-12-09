package com.ca.report.it.mapper;
import java.util.*;
import org.apache.ibatis.annotations.Param;
/** Read-only projection of actual workflows; it does not replace the sealed yearly inventory. */
public interface QcProgressScoreMapper {
    List<Map<String,Object>> states(@Param("year") int year);
    List<Map<String,Object>> statesByTaskIds(@Param("taskIds") List<Long> taskIds);
}
