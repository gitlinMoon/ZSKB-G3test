package com.ca.report.it.mapper;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.*;
public interface QcAnnualMaterialMapper {
    QcAnnualCollection selectCollection(Long collectionTaskId);
    QcAnnualCollection selectCollectionForUpdate(Long collectionTaskId);
    int insertCollection(QcAnnualCollection collection);
    QcAnnualRecord selectRecord(Long recordId);
    QcAnnualRecord selectRecordForUpdate(Long recordId);
    QcAnnualRecord selectRecordBySubmission(Long subId);
    List<Map<String,Object>> selectRecords(Long collectionTaskId);
    List<Long> selectRecordIdsForUpdate(Long collectionTaskId);
    Map<String,Object> selectLatestEventBeforeForUpdate(@Param("recordId") Long recordId,@Param("endAt") Date endAt);
    List<Map<String,Object>> selectRecordsAt(@Param("collectionTaskId") Long collectionTaskId,@Param("endAt") Date endAt);
    int insertRecord(QcAnnualRecord record);
    int updateRecord(QcAnnualRecord record);
    int insertEvent(Map<String,Object> event);
    List<Long> selectBlockingSnapshotsForUpdate(@Param("recordId") Long recordId,@Param("subId") Long subId);
    int countPendingReviewForRecordVersion(@Param("recordId") Long recordId,@Param("subId") Long subId);
    int countDueUnfrozenStages(@Param("collectionTaskId") Long collectionTaskId,@Param("now") Date now);
    List<Map<String,Object>> selectSnapshotRecords(Long freezeId);
    int insertSnapshotRecord(Map<String,Object> row);
    int lockRecord(@Param("recordId") Long recordId,@Param("subId") Long subId,@Param("reviewTaskId") Long reviewTaskId,@Param("now") Date now);
    int insertSystemSubmission(QcSubmission submission);
}
