package com.ca.report.it.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcTask;

/**
 * 填报任务 qc_it_task Mapper
 */
public interface QcTaskMapper
{
    public List<QcTask> selectTaskList(QcTask task);

    /** 任务表中出现过的期间年份，倒序 */
    public List<String> selectTaskYears();

    public QcTask selectTaskById(Long taskId);
    /** Current read; all mutations for a task acquire this lock first. */
    public QcTask selectTaskForUpdate(Long taskId);

    public int insertTaskIgnore(QcTask task);
    /** Approved schedule creation must not swallow duplicate, truncation or other integrity errors. */
    public int insertScheduledTask(QcTask task);

    public List<QcTask> selectOverdueTasks();

    public int updateTaskStatus(QcTask task);

    /** 分配同步：把某机构某事项未结任务的填写人统一更新（assigneeId 为 null 即清除） */
    public int updateAssignee(@Param("orgId") Long orgId, @Param("itemId") Long itemId, @Param("assigneeId") Long assigneeId);
    /** Only open, unarchived genuine event months move together with the institution's SJXH assignment. */
    public int updateOpenEventAssignee(@Param("orgId") Long orgId,@Param("itemId") Long itemId,
            @Param("assigneeId") Long assigneeId,@Param("year") int year,@Param("now") java.util.Date now);
}
