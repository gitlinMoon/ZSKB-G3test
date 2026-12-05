package com.ca.report.it.mapper;

import java.util.Date;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcWorkflowTask;
import com.ca.report.it.domain.QcTaskFreeze;

/** V2窗口与冻结持久化。所有业务写入先锁qc_it_task对应行。 */
public interface QcWorkflowMapper
{
    QcWorkflowTask selectWorkflow(@Param("taskId") Long taskId);

    QcWorkflowTask selectWorkflowForUpdate(@Param("taskId") Long taskId);

    int insertWorkflow(QcWorkflowTask workflow);

    QcTaskFreeze selectFreeze(@Param("taskId") Long taskId);
    QcTaskFreeze selectFreezeForUpdate(@Param("taskId") Long taskId);

    List<Long> selectFrozenAnnualChecksAtOrAfterForUpdate(@Param("collectionTaskId") Long collectionTaskId,
                                                         @Param("endAt") Date endAt);

    int insertFreeze(QcTaskFreeze freeze);
    List<java.util.Map<String,Object>> selectPriorFrozenForInterval(@Param("taskId") Long taskId);
    int countPriorUnfrozenForInterval(@Param("taskId") Long taskId);
    int countLaterFrozenForIntervalRegistration(@Param("taskId") Long taskId,@Param("year") Integer year,@Param("endAt") Date endAt);

    /** 只返回已到最终截止且尚未冻结的V2任务；now由统一业务时钟给出。 */
    List<Long> selectReadyTaskIds(@Param("now") Date now, @Param("limit") int limit);
}
