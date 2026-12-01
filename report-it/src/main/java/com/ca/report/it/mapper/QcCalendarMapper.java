package com.ca.report.it.mapper;

import java.util.List;
import com.ca.report.it.domain.QcCalendar;

/**
 * 上报日历 数据层
 */
public interface QcCalendarMapper
{
    public List<QcCalendar> selectEnabled();

    public QcCalendar selectByCodeBatch(com.ca.report.it.domain.QcCalendar cal);

    public List<QcCalendar> selectCalendarList(QcCalendar cal);

    public QcCalendar selectCalendarById(Long calId);

    public int insertCalendar(QcCalendar cal);

    public int updateCalendar(QcCalendar cal);

    public int deleteCalendarById(Long calId);
}
