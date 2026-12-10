package com.ca.report.it.util;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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
        validate(form, values, task, null, null, null);
    }

    public static void validate(JSONObject form, JSONObject values, QcTask task,
            LocalDate businessDate, LocalDate materialStart, LocalDate materialThrough)
    {
        if (form == null) { throw new ServiceException("表单配置不存在，请联系管理员"); }
        if (values == null) { throw new ServiceException("填报数据必须为对象"); }
        String profile = form.getString("validationProfile");
        if (profile != null && !"V3".equals(profile))
        { throw new ServiceException("表单校验版本无效，请联系管理员"); }
        boolean v3 = "V3".equals(profile);
        JSONArray fields = form.getJSONArray("fields");
        if (fields == null) { throw new ServiceException("表单字段配置不完整，请联系管理员"); }
        Set<String> keys = new HashSet<>();
        for (Object raw : fields)
        {
            JSONObject field = (JSONObject) raw;
            String key = field.getString("key");
            keys.add(key);
            String label = field.getString("label");
            if (v3 && hiddenV3(key, values, task)) {
                values.remove(key);
                continue;
            }
            Object value = values.get(key);
            // V3 distinguishes structural answers from missing evidence that is itself scored.
            // Legacy task snapshots keep their original conditional-required behavior.
            boolean required = Boolean.TRUE.equals(field.getBoolean("required"))
                    || (v3 ? conditionalRequiredV3(key, values) : conditionalRequired(key, values, task));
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
                        LocalDate date = LocalDate.parse((String) value);
                        if (businessDate != null && date.isAfter(businessDate))
                            throw invalid(label, "不能晚于业务日期 " + businessDate);
                        if (Set.of("review_date", "drill_date").contains(key) && materialStart != null
                                && (date.isBefore(materialStart) || date.isAfter(materialThrough)))
                            throw invalid(label, "须在本批材料覆盖期 " + materialStart + " 至 " + materialThrough + " 内");
                    }
                    catch (DateTimeParseException e) { throw invalid(label, "须为有效日期，格式为yyyy-MM-dd"); }
                    break;
                case "datetime":
                    try
                    {
                        if (!(value instanceof String)) { throw new DateTimeParseException("datetime", "", 0); }
                        String rawDt = ((String) value).trim().replace('T', ' ');
                        if (!rawDt.matches("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}(?::[0-9]{2})?"))
                        { throw new DateTimeParseException("datetime", rawDt, 0); }
                        String normalizedDt = rawDt.length() > 16 ? rawDt.substring(0, 16) : rawDt;
                        LocalDateTime dt = LocalDateTime.parse(normalizedDt, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
                        if (businessDate != null && dt.toLocalDate().isAfter(businessDate))
                            throw invalid(label, "不能晚于业务日期 " + businessDate);
                        values.put(key, normalizedDt);
                    }
                    catch (DateTimeParseException e) { throw invalid(label, "须为有效日期时间，格式为yyyy-MM-dd HH:mm"); }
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
                    if ("MM".equals(task.getItemCode()) && "system_changes".equals(key))
                    { validateMmSystemChanges(label, (JSONArray) value, businessDate); }
                    break;
                default: throw new ServiceException("表单包含暂不支持的字段类型，请联系管理员");
            }
        }
        if (values.containsKey("coverage_count") && values.getIntValue("coverage_count") > 9)
            throw invalid("报告覆盖数量", "须为0至9的整数");
        if (!keys.containsAll(values.keySet())) { throw new ServiceException("提交包含当前事项以外的字段，请刷新表单后重试"); }
        checkCount(values, "closed", "total", "闭环工单数不能大于工单总数");
        checkCount(values, "qxqd_ok", "qxqd_cnt", "按期答复数不能大于权利请求笔数");
        checkCount(values, "bgbd_chk", "bgbd_chg", "抽查数不能大于季度变更数");
        if (v3)
        {
            checkCount(values, "signed", "should", "实签人数不能大于应签人数");
            checkCount(values, "ontime_reports", "expected_reports", "按期报送数不能大于应报数");
            checkCount(values, "overdues", "qxqd_cnt", "超期请求数不能大于权利请求笔数");
            checkCount(values, "unexplained_refusals", "qxqd_cnt", "拒绝未说明理由的请求数不能大于权利请求笔数");
            if (values.get("qxqd_cnt") != null)
            {
                long sum = (long) values.getIntValue("qxqd_ok") + values.getIntValue("overdues")
                        + values.getIntValue("unexplained_refusals");
                if (sum > values.getIntValue("qxqd_cnt"))
                    throw new ServiceException("按期答复数、已超期请求数与拒绝未说明理由次数之和不能大于权利请求笔数");
            }
        }
    }

    private static boolean hiddenV3(String key, JSONObject values, QcTask task)
    {
        return switch (task.getItemCode() == null ? "" : task.getItemCode()) {
            case "FLFJ" -> (Set.of("flfj_rec", "updated").contains(key) && !yes(values, "reviewed"))
                    || ("directory_version".equals(key) && !(yes(values, "reviewed") && yes(values, "updated")));
            case "LXRQD" -> ("lxr_list".equals(key) && !yes(values, "updated"))
                    || ("lxr_shot".equals(key) && !yes(values, "publicized"));
            case "NBDB" -> Set.of("nbdb_report", "coverage_count").contains(key) && !yes(values, "conducted");
            case "YJYA" -> (Set.of("yjya_plan", "evaluated").contains(key) && !yes(values, "has_plan"))
                    || ("yjya_eval".equals(key) && !(yes(values, "has_plan") && yes(values, "evaluated")));
            default -> false;
        };
    }

    private static boolean yes(JSONObject values, String key)
    {
        return Boolean.TRUE.equals(values.get(key));
    }

    /** Explicit business requirements retained for V3; other evidence may be missing and scored as declared. */
    private static boolean conditionalRequiredV3(String key, JSONObject values)
    {
        if (("flfj_rec".equals(key) || "updated".equals(key)) && values.containsKey("reviewed"))
            return Boolean.TRUE.equals(values.getBoolean("reviewed"));
        return "directory_version".equals(key) && yes(values, "reviewed") && yes(values, "updated")
                || "lxr_list".equals(key) && yes(values, "updated")
                || "lxr_shot".equals(key) && yes(values, "publicized")
                || ("nbdb_report".equals(key) || "coverage_count".equals(key)) && yes(values, "conducted")
                || ("yjya_plan".equals(key) || "evaluated".equals(key)) && yes(values, "has_plan")
                || "yjya_eval".equals(key) && yes(values, "has_plan") && yes(values, "evaluated")
                || "pldc_ledger".equals(key) && positive(values.get("pldc_cnt"))
                || "qxqd_ledger".equals(key) && positive(values.get("qxqd_cnt"))
                || "dwtg_ledger".equals(key)
                        && (positive(values.get("dwtg_out")) || positive(values.get("dwtg_auth")))
                || "lzd_hr".equals(key) && !Boolean.FALSE.equals(values.getBoolean("hr_linkage"));
    }

    /**
     * 仅执行未与现有评分规则冲突的条件必传。
     * RQJS缺培训记录由cond_missing扣分，不能在提交前拦截。
     */
    public static boolean conditionalRequired(String key, JSONObject values, QcTask task)
    {
        switch (key)
        {
            case "pldc_ledger": return positive(values.get("pldc_cnt"));
            case "dwtg_ledger": return positive(values.get("dwtg_out")) || positive(values.get("dwtg_auth"));
            case "dwtg_audit": return task.getBatch() != null && task.getBatch().contains("审计");
            case "qxqd_pub": return task.getBatch() != null && task.getBatch().contains("公示");
            case "samples": return "SJXG".equals(task.getItemCode()) && task.getBatch() != null
                    && (task.getBatch().contains("样本") || task.getBatch().contains("年终"));
            default: return false;
        }
    }

    /** MM逐系统记录仅验证填写完整、日期有效；不在这里执行间隔或异常判定。 */
    private static void validateMmSystemChanges(String label, JSONArray rows, LocalDate businessDate)
    {
        for (int i = 0; i < rows.size(); i++)
        {
            JSONArray row = rows.getJSONArray(i);
            String prefix = "第" + (i + 1) + "行：";
            if (row.size() != 2) { throw invalid(label, prefix + "须填写一个系统及一个密码更换日期"); }
            if (row.getString(0).isBlank()) { throw invalid(label, prefix + "所更换的系统不能为空"); }
            String date = row.getString(1);
            try
            {
                if (!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
                { throw new DateTimeParseException("date", "", 0); }
                LocalDate changed = LocalDate.parse(date);
                if (businessDate != null && changed.isAfter(businessDate))
                    throw invalid(label, prefix + "密码更换日期不能晚于业务日期 " + businessDate);
            }
            catch (DateTimeParseException e)
            { throw invalid(label, prefix + "密码更换日期须为有效日期，格式为yyyy-MM-dd"); }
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
