package com.ca.report.it.util;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Set;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ca.report.it.domain.QcTask;
import com.ruoyi.common.exception.ServiceException;

/** 动态表单服务端校验。业务缺陷如何扣分仍由评分规则处理。 */
public final class QcFormValidator
{
    private QcFormValidator() { }

    public static void validate(JSONObject form, JSONObject values, QcTask task)
    {
        if (values == null) { throw new ServiceException("填报数据必须为对象"); }
        JSONArray fields = form.getJSONArray("fields");
        if (fields == null) { throw new ServiceException("表单字段配置不完整，请联系管理员"); }
        Set<String> keys = new HashSet<>();
        for (Object raw : fields)
        {
            JSONObject field = (JSONObject) raw;
            String key = field.getString("key");
            keys.add(key);
            String label = field.getString("label");
            Object value = values.get(key);
            boolean required = Boolean.TRUE.equals(field.getBoolean("required")) || conditionalRequired(key, values, task);
            boolean empty = value == null || value instanceof String && ((String) value).isBlank()
                    || value instanceof JSONArray && ((JSONArray) value).isEmpty();
            if (empty)
            {
                if (required) { throw invalid(label, "必填项未填"); }
                continue;
            }
            switch (field.getString("type"))
            {
                case "text": case "textarea":
                    if (!(value instanceof String)) { throw invalid(label, "必须填写文本"); }
                    break;
                case "boolean":
                    if (!(value instanceof Boolean)) { throw invalid(label, "必须选择是或否"); }
                    break;
                case "number":
                    // 当前表单的number均为人数、笔数、次数或留存天数，不接受负数/小数。
                    try
                    {
                        if (!(value instanceof String) && !(value instanceof Number)) { throw new NumberFormatException(); }
                        int count = new BigDecimal(value.toString().trim()).intValueExact();
                        if (count < 0) { throw new NumberFormatException(); }
                        values.put(key, count);
                    }
                    catch (ArithmeticException | NumberFormatException e) { throw invalid(label, "须为有效的非负整数"); }
                    break;
                case "date":
                    try
                    {
                        if (!(value instanceof String) || !value.toString().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
                        { throw new DateTimeParseException("date", "", 0); }
                        LocalDate.parse((String) value);
                    }
                    catch (DateTimeParseException e) { throw invalid(label, "须为有效日期，格式为yyyy-MM-dd"); }
                    break;
                case "select":
                    if (!(value instanceof String) || field.getJSONArray("options") == null
                            || !field.getJSONArray("options").contains(value))
                    { throw invalid(label, "请选择列表中的有效选项"); }
                    break;
                case "file": case "photo":
                    if (!(value instanceof JSONArray)) { throw invalid(label, "附件必须为编号数组"); }
                    Set<Long> ids = new HashSet<>();
                    for (Object id : (JSONArray) value)
                    {
                        try
                        {
                            if (!(id instanceof Number)) { throw new NumberFormatException(); }
                            long n = new BigDecimal(id.toString()).longValueExact();
                            if (n <= 0 || !ids.add(n)) { throw new NumberFormatException(); }
                        }
                        catch (ArithmeticException | NumberFormatException e) { throw invalid(label, "附件编号无效或重复"); }
                    }
                    break;
                case "table":
                    if (!(value instanceof JSONArray)) { throw invalid(label, "表格格式错误"); }
                    JSONArray columns = field.getJSONArray("columns");
                    for (Object row : (JSONArray) value)
                    {
                        if (!(row instanceof JSONArray) || columns == null || ((JSONArray) row).size() != columns.size())
                        { throw invalid(label, "表格列数不匹配"); }
                        boolean any = false;
                        for (Object cell : (JSONArray) row)
                        {
                            if (!(cell instanceof String)) { throw invalid(label, "表格单元格须为文本"); }
                            any |= !((String) cell).isBlank();
                        }
                        if (!any) { throw invalid(label, "请删除空白行或填写内容"); }
                    }
                    break;
                default: throw new ServiceException("表单包含暂不支持的字段类型，请联系管理员");
            }
        }
        if (!keys.containsAll(values.keySet())) { throw new ServiceException("提交包含当前事项以外的字段，请刷新表单后重试"); }
        checkCount(values, "closed", "total", "闭环工单数不能大于工单总数");
        checkCount(values, "qxqd_ok", "qxqd_cnt", "按期答复数不能大于权利请求笔数");
        checkCount(values, "bgbd_chk", "bgbd_chg", "抽查数不能大于季度变更数");
    }

    /** 仅执行交接表单已明确写出的条件必传，不从提示文字推断其他规则。 */
    public static boolean conditionalRequired(String key, JSONObject values, QcTask task)
    {
        switch (key)
        {
            case "rqjs_train": return Boolean.TRUE.equals(values.get("rqjs_major"));
            case "pldc_ledger": return positive(values.get("pldc_cnt"));
            case "dwtg_ledger": return positive(values.get("dwtg_out")) || positive(values.get("dwtg_auth"));
            case "dwtg_audit": return task.getBatch() != null && task.getBatch().contains("审计");
            case "qxqd_pub": return task.getBatch() != null && task.getBatch().contains("公示");
            case "samples": return "SJXG".equals(task.getItemCode()) && task.getBatch() != null
                    && (task.getBatch().contains("样本") || task.getBatch().contains("年终"));
            default: return false;
        }
    }

    private static boolean positive(Object value)
    {
        try { return value != null && new BigDecimal(value.toString()).signum() > 0; }
        catch (NumberFormatException e) { return false; }
    }

    private static void checkCount(JSONObject values, String part, String total, String message)
    {
        if (values.get(part) != null && values.get(total) != null && values.getIntValue(part) > values.getIntValue(total))
        { throw new ServiceException(message); }
    }

    private static ServiceException invalid(String label, String reason)
    {
        return new ServiceException(label + "：" + reason);
    }
}
