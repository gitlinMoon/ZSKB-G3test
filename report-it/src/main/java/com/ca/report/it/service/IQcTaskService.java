package com.ca.report.it.service;

import java.util.List;
import com.ca.report.it.domain.QcTask;

/**
 * 填报任务 Service
 */
public interface IQcTaskService
{
    public List<QcTask> selectTaskList(QcTask query);
    public List<QcTask> selectTaskPage(QcTask query);

    public QcTask selectTaskById(Long taskId);
}
