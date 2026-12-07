package com.ca.report.it.util;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import com.alibaba.fastjson2.*;
import com.ruoyi.common.exception.ServiceException;

/** RB report periods are calendar identities, never attachment counts or a user supplied denominator. */
public final class QcRbCalendar {
    public static final String VERSION="RB_CALENDAR_V1";
    public enum ReportType { WEEKLY,MONTHLY }
    public record Period(ReportType type,LocalDate periodStart,LocalDate periodEnd) {
        public String key(){return type+":"+periodEnd;}
        public String label(){return (type==ReportType.WEEKLY?"周报 ":"月报 ")+periodStart+"—"+periodEnd;}
    }
    public record Quarter(int year,int quarter,LocalDate from,LocalDate through,List<Period> periods) {
        public Quarter { periods=List.copyOf(periods); }
        public int expectedReports(){return periods.size();}
        public int weeklyReports(){return (int)periods.stream().filter(p->p.type()==ReportType.WEEKLY).count();}
        public int monthlyReports(){return (int)periods.stream().filter(p->p.type()==ReportType.MONTHLY).count();}
        public JSONObject json(){
            var rows=new JSONArray();for(var p:periods)rows.add(JSONObject.of("type",p.type().name(),"periodStart",p.periodStart().toString(),"periodEnd",p.periodEnd().toString(),"key",p.key(),"label",p.label()));
            return JSONObject.of("version",VERSION,"year",year,"quarter",quarter,"from",from.toString(),"through",through.toString(),"expectedReports",expectedReports(),"weeklyReports",weeklyReports(),"monthlyReports",monthlyReports(),"periods",rows);
        }
    }
    private QcRbCalendar() { }
    public static Quarter quarter(int year,int quarter) {
        if(year<2000 || year>9999 || quarter<1 || quarter>4)throw invalid("考核年度或季度无效");
        LocalDate from=LocalDate.of(year,1+(quarter-1)*3,1);
        LocalDate through=quarter==4?LocalDate.of(year,11,10):from.plusMonths(3).minusDays(1);
        var periods=new ArrayList<Period>();
        for(LocalDate end=from.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));!end.isAfter(through);end=end.plusWeeks(1))periods.add(new Period(ReportType.WEEKLY,end.minusDays(6),end));
        for(LocalDate month=from;!month.isAfter(through);month=month.plusMonths(1)) {
            LocalDate end=month.with(TemporalAdjusters.lastDayOfMonth());if(!end.isAfter(through))periods.add(new Period(ReportType.MONTHLY,month,end));
        }
        periods.sort(Comparator.comparing(Period::periodEnd).thenComparing(p->p.type().name()));
        return new Quarter(year,quarter,from,through,periods);
    }
    public static Period requirePeriod(Quarter calendar,String type,String end) {
        if(calendar==null || type==null || end==null || !end.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw invalid("请为每份报告选择类型及报告期末");
        final ReportType reportType;final LocalDate date;
        try{reportType=ReportType.valueOf(type);date=LocalDate.parse(end);}catch(RuntimeException e){throw invalid("报告类型或期末日期无效");}
        return calendar.periods().stream().filter(p->p.type()==reportType && p.periodEnd().equals(date)).findFirst().orElseThrow(()->invalid("报告期不在本季应报清单中；周报以周日、月报以完整月月末归属"));
    }
    private static ServiceException invalid(String message){return new ServiceException("RB："+message);}
}
