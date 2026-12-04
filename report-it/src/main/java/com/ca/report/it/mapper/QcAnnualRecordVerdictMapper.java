package com.ca.report.it.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** One immutable quality decision per real business record and verdict revision. */
public interface QcAnnualRecordVerdictMapper
{
    Map<String,Object> selectEffectiveRecord(@Param("recordId") Long recordId,@Param("subId") Long subId);
    Map<String,Object> selectEffectiveRecordForUpdate(@Param("recordId") Long recordId,@Param("subId") Long subId);
    List<Map<String,Object>> selectVerdictLines(Long verdictId);
    int insertLine(Map<String,Object> line);
}
