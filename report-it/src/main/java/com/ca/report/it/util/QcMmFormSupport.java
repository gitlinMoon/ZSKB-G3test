package com.ca.report.it.util;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;

/** MM新表单的编辑回显兼容；历史材料仍按各自快照展示。 */
public final class QcMmFormSupport
{
    private QcMmFormSupport() { }

    /**
     * 原“多个系统文本＋同一日期”作为一行回填，由填写人决定是否拆行。
     * 不推断系统别名或日期，不修改传入材料以外的持久化数据。
     */
    public static boolean prepareLegacyRowsForEditing(JSONObject schema, JSONObject values)
    {
        if (values == null || values.containsKey("system_changes")
                || (!values.containsKey("systems") && !values.containsKey("done_date")))
        { return false; }
        JSONArray fields = schema.getJSONArray("fields");
        boolean rowField = false;
        if (fields != null) for (Object raw : fields)
        {
            JSONObject field = (JSONObject) raw;
            if ("system_changes".equals(field.getString("key")) && "table".equals(field.getString("type")))
            { rowField = true; break; }
        }
        if (!rowField) { return false; }
        String system = values.getString("systems");
        String date = values.getString("done_date");
        values.put("system_changes", JSONArray.of(JSONArray.of(system == null ? "" : system, date == null ? "" : date)));
        values.remove("systems");
        values.remove("done_date");
        return true;
    }
}
