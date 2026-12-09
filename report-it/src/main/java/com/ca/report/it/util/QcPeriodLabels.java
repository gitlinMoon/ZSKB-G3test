package com.ca.report.it.util;

/** Human-readable material period; display only, never used as a scoring key. */
public final class QcPeriodLabels
{
    private QcPeriodLabels() { }
    public static String label(String key)
    {
        if (key == null || key.isBlank()) { return "未设置"; }
        if(key.matches("2026-N06-BF-M(?:[1-9]|1[0-2])"))return "2026年"+key.substring("2026-N06-BF-M".length())+"月备份";
        if(key.matches("2026-N06-RB-Q[1-4]"))return "2026年第"+key.substring(key.length()-1)+"季度例行报告";
        if(key.matches("\\d{4}-SJXH-\\d{4}(?:0[1-9]|1[0-2])-E[1-9][0-9]*"))
        {
            int idx = key.indexOf("-SJXH-") + 6;
            String ym = key.substring(idx, idx + 6);
            String eventNo = key.substring(key.lastIndexOf("-E") + 2);
            return ym.substring(0, 4) + "年" + Integer.parseInt(ym.substring(4)) + "月销毁事件#" + eventNo;
        }
        if(key.matches("\\d{4}-SJXH-\\d{4}(?:0[1-9]|1[0-2])"))
        {
            String ym = key.substring(key.length() - 6);
            return ym.substring(0, 4) + "年" + Integer.parseInt(ym.substring(4)) + "月销毁检查";
        }
        if(key.matches("\\d{4}-ZGZL-[1-9][0-9]*"))return key.substring(0,4)+"年度整改任务";
        if (key.startsWith("2026-N05-")) { return ScheduleLabels.TASKS.getOrDefault(key, "2026年度检查批次"); }
        if (key.matches("2026-P[134]-Q[1-4]")) { return "2026年第"+key.substring(key.length()-1)+"季度"; }
        if (key.equals("2026-P5-YEAR")) { return "2026年度检查"; }
        if (key.equals("2026-P2-YEAR")) { return "2026年度案例集合"; }
        if (key.matches("\\d{4}-Q[1-4]"))
        { return key.substring(0,4) + "年第" + key.substring(6) + "季度"; }
        if (key.matches("\\d{4}")) { return key + "年度"; }
        if (key.matches("\\d{4}-(0[1-9]|1[0-2])(?:-.+)?"))
        {
            String result = key.substring(0,4) + "年" + Integer.parseInt(key.substring(5,7)) + "月";
            return key.length() > 7 ? result + "（" + key.substring(8) + "）" : result;
        }
        return key;
    }
    private static final class ScheduleLabels {
        static final java.util.Map<String,String> TASKS=new QcSchedulePlan().batches().stream().collect(
            java.util.stream.Collectors.toUnmodifiableMap(QcSchedulePlan::taskPeriod,QcSchedulePlan.Batch::periodLabel));
    }
}
