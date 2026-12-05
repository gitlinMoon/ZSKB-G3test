package com.ca.report.it.job;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.utils.StringUtils;
import com.ca.report.it.domain.QcCalendar;
import com.ca.report.it.domain.QcItem;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.mapper.QcAssignmentMapper;
import com.ca.report.it.mapper.QcCalendarMapper;
import com.ca.report.it.mapper.QcItemMapper;
import com.ca.report.it.mapper.QcOrgMapper;
import com.ca.report.it.mapper.QcTaskMapper;
import com.ca.report.it.service.IQcScoringService;

/**
 * 质控上报跑批：
 * generateTasks 每日幂等生成当月应上报任务（qc_it_calendar → qc_it_task，INSERT IGNORE 防重）；
 * overdueScan 把过截止日仍未填报的任务置已逾期，并按 rule_json.period 记缺口扣分（钉钉推送留桩）。
 */
@Component("qcTaskJob")
public class QcTaskJob
{
    @Autowired
    private QcCalendarMapper calendarMapper;

    @Autowired
    private QcItemMapper itemMapper;

    @Autowired
    private QcOrgMapper orgMapper;

    @Autowired
    private QcTaskMapper taskMapper;

    @Autowired
    private QcAssignmentMapper assignmentMapper;

    @Autowired
    private IQcScoringService scoringService;
    @Autowired private com.ca.report.it.service.QcScheduleService schedules;

    /** 每日跑：当月命中日历 months 才生成，幂等 */
    public void generateTasks()
    {
        LocalDate today = LocalDate.now();
        int y = today.getYear();
        if(schedules.isActivatedYear(y))
        {
            System.out.println("[qcTaskJob] 当前年度已启用正式排程，旧日历不再生成任务");
            return;
        }
        int m = today.getMonthValue();
        List<QcOrg> orgs = orgMapper.selectEnabledOrgs();
        int created = 0;
        for (QcCalendar cal : calendarMapper.selectEnabled())
        {
            if (!monthHit(cal.getMonths(), m))
            {
                continue;
            }
            List<QcItem> items = resolveItems(cal.getCode());
            if (items.isEmpty())
            {
                continue;
            }
            String period = periodKey(cal, y, m);
            if (period == null)
            {
                continue;
            }
            LocalDate due = dueDate(y, m, cal.getDeadlineDay(), "1".equals(cal.getDeadlineNextMonth()));
            java.sql.Date dueSql = java.sql.Date.valueOf(due);
            java.sql.Timestamp remind = cal.getRemindDay() == null ? null
                    : java.sql.Timestamp.valueOf(String.format("%04d-%02d-%02d 09:00:00", y, m, cal.getRemindDay()));
            for (QcOrg org : orgs)
            {
                for (QcItem item : items)
                {
                    QcTask task = new QcTask();
                    task.setOrgId(org.getOrgId());
                    task.setItemId(item.getItemId());
                    task.setFormId(item.getFormId());
                    task.setPeriodKey(period);
                    task.setBatch(cal.getBatch());
                    task.setDueDate(dueSql);
                    task.setRemindAt(remind);
                    task.setStatus("待填报");
                    task.setAssigneeId(assignmentMapper.selectAssigneeId(org.getOrgId(), item.getItemId()));
                    created += taskMapper.insertTaskIgnore(task);
                }
            }
        }
        System.out.println("[qcTaskJob] generateTasks done, created=" + created);
    }

    /** 每日跑：过截止未填报 → 已逾期 + 缺口扣分（钉钉待办推送留桩） */
    public void overdueScan()
    {
        List<QcTask> overdue = taskMapper.selectOverdueTasks();
        for (QcTask task : overdue)
        {
            QcTask upd = new QcTask();
            upd.setTaskId(task.getTaskId());
            upd.setStatus("已逾期");
            taskMapper.updateTaskStatus(upd);

            QcItem item = itemMapper.selectItemById(task.getItemId());
            String ruleStr = item.getRuleJson();
            if (StringUtils.isNotEmpty(ruleStr))
            {
                JSONObject periodRule = JSON.parseObject(ruleStr).getJSONObject("period");
                if (periodRule != null)
                {
                    BigDecimal per = periodRule.getBigDecimal("per");
                    if (per != null && per.compareTo(BigDecimal.ZERO) > 0)
                    {
                        scoringService.appendDeduct(task.getOrgId(), task.getItemId(),
                                parseYear(task.getPeriodKey()), task.getPeriodKey(), task.getBatch(),
                                periodRule.getString("desc"), per, "auto", "period");
                    }
                }
            }
            // TODO 钉钉工作通知/待办推送：qc_it_notify_log，待钉钉应用开通后接通
        }
        System.out.println("[qcTaskJob] overdueScan done, marked=" + overdue.size());
    }

    private boolean monthHit(String months, int m)
    {
        if (StringUtils.isEmpty(months))
        {
            return false;
        }
        for (String s : months.split(","))
        {
            try
            {
                if (Integer.parseInt(s.trim()) == m)
                {
                    return true;
                }
            }
            catch (NumberFormatException ignored)
            {
            }
        }
        return false;
    }

    /** P1-P5 包代码 → 该包下全部启用事项；其余按事项代码 */
    private List<QcItem> resolveItems(String code)
    {
        if (code != null && code.matches("P[1-5]"))
        {
            return itemMapper.selectItemsByForm("F_" + code);
        }
        List<QcItem> one = new ArrayList<>();
        QcItem item = itemMapper.selectItemByCode(code);
        if (item != null && "0".equals(item.getStatus()))
        {
            one.add(item);
        }
        return one;
    }

    /** 期间标识：月度→yyyy-MM；季度→yyyy-Qn；年度→yyyy；其余→yyyy-MM-批次 */
    private String periodKey(QcCalendar cal, int y, int m)
    {
        String batch = cal.getBatch();
        if ("实时".equals(batch))
        {
            return null;
        }
        if (batch != null && batch.startsWith("月度"))
        {
            return String.format("%d-%02d", y, m);
        }
        if ("季度".equals(batch))
        {
            return y + "-Q" + ((m - 1) / 3 + 1);
        }
        if ("年度".equals(batch))
        {
            return String.valueOf(y);
        }
        return String.format("%d-%02d-%s", y, m, batch);
    }

    private LocalDate dueDate(int y, int m, Integer day, boolean nextMonth)
    {
        int mm = m;
        if (nextMonth)
        {
            mm = m == 12 ? 1 : m + 1;
            if (m == 12)
            {
                y++;
            }
        }
        return LocalDate.of(y, mm, day == null ? 28 : day);
    }

    private int parseYear(String periodKey)
    {
        return Integer.parseInt(periodKey.substring(0, 4));
    }
}
