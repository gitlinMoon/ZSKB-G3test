package com.ca.report.it.mapper;

import java.util.*;
import org.apache.ibatis.annotations.Param;

/** Dedicated mailbox receipts. No content-derived scoring or mailbox mutation. */
public interface QcBfMapper {
    Map<String,Object> selectBinding(@Param("taskId") Long taskId);
    Map<String,Object> selectBindingByPeriod(@Param("orgCode") String orgCode,@Param("businessMonth") String month);
    int insertBinding(Map<String,Object> row);
    List<Map<String,Object>> selectBindings();
    Map<String,Object> selectMailbox(@Param("mailboxKey") String mailboxKey);
    int ensureMailbox(@Param("mailboxKey") String mailboxKey);
    int resetCoverage(@Param("mailboxKey") String mailboxKey);
    int acquireLease(@Param("mailboxKey") String key,@Param("token") String token,@Param("leaseUntil") Date until,@Param("now") Date now);
    int initializeUid(@Param("mailboxKey") String key,@Param("token") String token,@Param("uidValidity") Long validity);
    int advanceCursor(@Param("mailboxKey") String key,@Param("token") String token,@Param("uid") Long uid);
    int finishScan(@Param("mailboxKey") String key,@Param("token") String token,@Param("through") Date through,@Param("error") String error);
    Map<String,Object> selectByUid(@Param("mailboxKey") String key,@Param("uidValidity") Long validity,@Param("uid") Long uid);
    Map<String,Object> selectDuplicate(@Param("taskId") Long task,@Param("sha256") String hash,@Param("messageIdHash") String midHash);
    int insertMessage(Map<String,Object> row);
    int updateMessageState(@Param("mailId") Long id,@Param("state") String state,@Param("subId") Long subId,@Param("reason") String reason);
    int insertPart(Map<String,Object> row);
    Map<String,Object> selectMessage(@Param("mailId") Long mailId);
    List<Map<String,Object>> selectMessages(@Param("taskId") Long taskId);
    List<Map<String,Object>> selectParts(@Param("mailId") Long mailId);
    Map<String,Object> selectRaw(@Param("mailId") Long mailId);
    Map<String,Object> selectPart(@Param("partId") Long partId);
    Map<String,Object> selectEffective(@Param("taskId") Long taskId);
    int insertBlobChunk(Map<String,Object> row);
    Map<String,Object> selectBlobChunk(@Param("mailId") Long mailId,@Param("contentKey") String contentKey,@Param("chunkNo") int chunkNo);
    int countBlobChunks(@Param("mailId") Long mailId,@Param("contentKey") String contentKey);
    int insertQuarantine(Map<String,Object> row);
    Map<String,Object> selectQuarantineUid(@Param("mailboxKey") String key,@Param("uidValidity") Long validity,@Param("uid") Long uid);
    List<Map<String,Object>> selectQuarantines(@Param("taskId") Long taskId);
    List<Map<String,Object>> selectUnresolvedQuarantines(@Param("taskId") Long taskId);
}
