package com.ca.report.it.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

public interface QcTaskMessageMapper
{
    int insertMessage(Map<String, Object> message);
    List<Map<String, Object>> selectMessages(Map<String, Object> query);
    Map<String, Object> selectMessage(@Param("messageId") Long messageId, @Param("userId") Long userId);
    int markRead(@Param("messageId") Long messageId, @Param("userId") Long userId);
}
