package com.ca.report.it.util;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * 新流程的填报时间窗口计算，不读取配置、不改任务状态、不执行判分。
 * 正常截止及补交截止均包含对应自然日，以北京时间次日零点作为排他边界。
 */
public final class QcWorkflowWindow
{
    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    public static final int DEFAULT_GRACE_DAYS = 15;

    public enum State { NOT_OPEN, OPEN, GRACE, CLOSED }

    private final LocalDate openingDate;
    private final LocalDate normalDeadlineDate;
    private final LocalDate finalDeadlineDate;
    private final int effectiveGraceDays;
    private final Instant openingInstant;
    private final Instant normalEndExclusive;
    private final Instant finalEndExclusive;

    private QcWorkflowWindow(LocalDate openingDate, LocalDate normalDeadlineDate,
                             boolean lateEnabled, int graceDays)
    {
        if (normalDeadlineDate == null) { throw new IllegalArgumentException("正常截止日期不能为空"); }
        if (graceDays < 0) { throw new IllegalArgumentException("补交天数不能为负数"); }
        this.openingDate = openingDate;
        this.normalDeadlineDate = normalDeadlineDate;
        this.effectiveGraceDays = lateEnabled && graceDays > 0 ? graceDays : 0;
        try
        {
            this.finalDeadlineDate = normalDeadlineDate.plusDays(effectiveGraceDays);
            if (openingDate != null && openingDate.isAfter(normalDeadlineDate))
            { throw new IllegalArgumentException("开放日期不能晚于正常截止日期"); }
            this.openingInstant = openingDate == null ? null : openingDate.atStartOfDay(BUSINESS_ZONE).toInstant();
            this.normalEndExclusive = normalDeadlineDate.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant();
            this.finalEndExclusive = finalDeadlineDate.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant();
        }
        catch (DateTimeException | ArithmeticException e)
        { throw new IllegalArgumentException("填报日期超出可支持范围", e); }
    }

    /** 未指定开放日时仅按截止判断；0天使补交开关失效，不隐式使用默认15天。 */
    public static QcWorkflowWindow of(LocalDate openingDate, LocalDate normalDeadlineDate,
                                      boolean lateEnabled, int graceDays)
    {
        return new QcWorkflowWindow(openingDate, normalDeadlineDate, lateEnabled, graceDays);
    }

    /** Clock必须由调用者提供，避免任务、接口和测试各自使用不同的系统时区。 */
    public State stateAt(Clock clock)
    { return stateAt(Objects.requireNonNull(clock, "clock").instant()); }

    public State stateAt(Instant instant)
    {
        Objects.requireNonNull(instant, "instant");
        if (!instant.isBefore(finalEndExclusive)) { return State.CLOSED; }
        if (openingInstant != null && instant.isBefore(openingInstant)) { return State.NOT_OPEN; }
        return instant.isBefore(normalEndExclusive) ? State.OPEN : State.GRACE;
    }

    public LocalDate getOpeningDate() { return openingDate; }
    public LocalDate getNormalDeadlineDate() { return normalDeadlineDate; }
    public LocalDate getFinalDeadlineDate() { return finalDeadlineDate; }
    public int getEffectiveGraceDays() { return effectiveGraceDays; }
    public Instant getNormalEndExclusive() { return normalEndExclusive; }
    public Instant getFinalEndExclusive() { return finalEndExclusive; }
}
