package com.ca.report.it.util;

/** Human-readable material period; display only, never used as a scoring key. */
public final class QcPeriodLabels
{
    private QcPeriodLabels() { }
    public static String label(String key)
    {
        if (key == null || key.isBlank()) { return "未设置"; }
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
}
