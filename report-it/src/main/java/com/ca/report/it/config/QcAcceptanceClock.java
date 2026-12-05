package com.ca.report.it.config;

import java.sql.Timestamp;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import com.ruoyi.common.exception.ServiceException;
import com.ca.report.it.util.QcWorkflowWindow;

/** Persistent, forward-only test time shared by every V2 service and retained across restarts. */
public final class QcAcceptanceClock extends Clock
{
    private final JdbcTemplate jdbc;
    private final ZoneId zone;
    public QcAcceptanceClock(JdbcTemplate jdbc,LocalDate initialDate)
    {
        this.jdbc=jdbc;this.zone=QcWorkflowWindow.BUSINESS_ZONE;
        validate(initialDate);
        jdbc.update("INSERT IGNORE INTO qc_it_acceptance_clock(clock_id,business_at) VALUES(1,?)",at(initialDate));
        validate(today());
    }
    private QcAcceptanceClock(JdbcTemplate jdbc,ZoneId zone){this.jdbc=jdbc;this.zone=zone;}
    @Override public ZoneId getZone(){return zone;}
    @Override public Clock withZone(ZoneId value){return new QcAcceptanceClock(jdbc,java.util.Objects.requireNonNull(value));}
    @Override public Instant instant()
    {
        var value=jdbc.queryForObject("SELECT business_at FROM qc_it_acceptance_clock WHERE clock_id=1",Timestamp.class);
        if(value==null)throw new ServiceException("验收时间尚未初始化");
        return value.toLocalDateTime().atZone(QcWorkflowWindow.BUSINESS_ZONE).toInstant();
    }
    public LocalDate today(){return instant().atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();}
    public LocalDate advance(LocalDate expected,LocalDate target)
    {
        validate(target);
        if(expected==null || target.isBefore(expected))throw new ServiceException("验收时间只允许向前推进；请先完成当前阶段测试");
        if(jdbc.update("UPDATE qc_it_acceptance_clock SET business_at=? WHERE clock_id=1 AND business_at=?",at(target),at(expected))!=1)
            throw new ServiceException("验收时间已被其他操作推进，请刷新核对");
        return today();
    }
    private static Timestamp at(LocalDate date){return Timestamp.valueOf(date.atTime(12,0));}
    private static void validate(LocalDate date)
    {
        if(date==null || date.isBefore(LocalDate.of(2025,11,5)) || date.isAfter(LocalDate.of(2026,11,15)))
            throw new ServiceException("本轮验收时间须在2026考核期内");
    }
}
