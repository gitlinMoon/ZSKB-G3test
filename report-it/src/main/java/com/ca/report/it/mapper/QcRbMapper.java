package com.ca.report.it.mapper;
import java.util.*;
public interface QcRbMapper {
 Map<String,Object> baseline(Long taskId);
 Map<String,Object> lockBaseline(Long taskId);
 int insertBaseline(Map<String,Object> row);
 int updateBaseline(Map<String,Object> row);
 int insertAudit(Map<String,Object> row);
 List<Map<String,Object>> history(Long taskId);
}
