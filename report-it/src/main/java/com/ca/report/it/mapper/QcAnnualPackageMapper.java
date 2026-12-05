package com.ca.report.it.mapper;
import java.util.*;
import org.apache.ibatis.annotations.Param;
/** Independent annual collection grouping; receipts never manufacture annual cases. */
public interface QcAnnualPackageMapper {
 Map<String,Object> selectByAnchor(Long anchorId);
 Map<String,Object> selectByKey(@Param("orgId")Long orgId,@Param("year")Integer year,@Param("period")String period);
 Map<String,Object> lockCollection(Long packageId);
 List<Long> selectAnchors(Long packageId);
 int insertCollection(Map<String,Object> row);
 int insertMember(@Param("packageId")Long packageId,@Param("anchorId")Long anchorId);
 Map<String,Object> selectRequest(@Param("packageId")Long packageId,@Param("actorId")Long actorId,@Param("requestKey")String requestKey);
 Long selectOperationRequest(@Param("packageId")Long packageId,@Param("actorId")Long actorId,@Param("operationHash")String operationHash);
 int insertRequest(Map<String,Object> row);
}
