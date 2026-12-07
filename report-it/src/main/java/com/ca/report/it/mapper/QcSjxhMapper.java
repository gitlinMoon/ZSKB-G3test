package com.ca.report.it.mapper;
import java.util.*;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcSubmission;
public interface QcSjxhMapper {
 int ensureOrg(Long orgId); Long lockOrg(Long orgId);
 Map<String,Object> selectEvent(Long eventId); Map<String,Object> lockEvent(Long eventId);
 List<Map<String,Object>> events(Long orgId); int insertEvent(Map<String,Object> row); int updateEvent(Map<String,Object> row);
 Map<String,Object> request(@Param("orgId") Long orgId,@Param("actor") Long actor,@Param("key") String key); int insertRequest(Map<String,Object> row);
 int insertVersion(Map<String,Object> row); Map<String,Object> version(Long versionId); List<Map<String,Object>> versions(Long eventId);
 List<Map<String,Object>> currentVersionsAt(@Param("orgId") Long orgId,@Param("from") Date from,@Param("through") Date through,@Param("end") Date end);
 Map<String,Object> check(Long taskId); int insertCheck(Map<String,Object> row); List<Map<String,Object>> checks(Long orgId);
 int prepareCheck(Map<String,Object> row); int insertSnapshot(Map<String,Object> row); List<Map<String,Object>> snapshot(Long taskId); int lockedVersion(Long eventId);
 int insertAttachment(Map<String,Object> row); Map<String,Object> attachment(Long attachmentId); Map<String,Object> lockAttachment(Long attachmentId);
 int insertVersionAttachment(@Param("versionId") Long versionId,@Param("attachmentId") Long attachmentId); List<Map<String,Object>> attachments(Long versionId);
 int countAttachmentOtherEvent(@Param("attachmentId") Long attachmentId,@Param("eventId") Long eventId);
 int reviewerCanRead(@Param("taskId") Long taskId,@Param("reviewerId") Long reviewerId);
 int versionBelongsToCheck(@Param("taskId") Long taskId,@Param("versionId") Long versionId);
 int insertSystemSubmission(QcSubmission submission);
 Map<String,Object> month(@Param("year") int year,@Param("orgId") Long orgId,@Param("month") String month);
 Map<String,Object> monthForTask(Long taskId); Map<String,Object> monthForEvent(Long eventId);
 int insertMonth(Map<String,Object> row); int insertMonthEvent(Map<String,Object> row);
 List<Map<String,Object>> monthVersionsAt(@Param("taskId") Long taskId,@Param("end") Date end);
 List<Map<String,Object>> monthlyTasks(Long orgId);
}
