package com.ca.report.it.service;

import java.time.Month;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.PageUtils;

/** Scheduling references existing QC items/packages; it never creates an item. */
@Service
public class QcCalendarService
{
    @Autowired private QcConfigService config;
    @Autowired private QcCalendarMapper calendars;
    @Autowired private QcItemMapper items;
    @Autowired private QcFormDefMapper forms;
    public List<QcCalendar> page(QcCalendar query)
    {
        config.checkAdmin();var choices=targets();PageUtils.startPage();var rows=calendars.selectCalendarList(query);
        for(var row:rows)
        {
            row.setTargetLabel(choices.stream().filter(t->row.getCode().equals(t.get("code"))).map(t->t.get("label")).findFirst().orElse(row.getCode()));
            List<String> warnings=new ArrayList<>();
            if(choices.stream().noneMatch(t->row.getCode().equals(t.get("code"))))warnings.add("对象不存在或已停用，请重新选择");
            if(row.getRemindDay()!=null&&(row.getRemindDay()<1||row.getRemindDay()>31))warnings.add("提醒日无效，请改为1～31或留空");
            row.setValidationMessage(String.join("；",warnings));
        }
        return rows;
    }
    public QcCalendar get(Long id)
    { config.checkAdmin();var row=calendars.selectCalendarById(id);if(row==null)throw new ServiceException("排程不存在，请刷新列表");return row; }
    public List<Map<String,String>> targets()
    {
        config.checkAdmin();List<Map<String,String>> result=new ArrayList<>();
        for(int n=1;n<=5;n++)if(!items.selectItemsByForm("F_P"+n).isEmpty())
        { result.add(Map.of("code","P"+n,"label","P"+n+" 合并包")); }
        for(var item:items.selectEnabledItems())result.add(Map.of("code",item.getCode(),"label",item.getCode()+" "+item.getName()));
        return result;
    }
    @Transactional
    public void save(QcCalendar cal)
    {
        config.checkAdmin();
        if(cal.getCalId()!=null)get(cal.getCalId());
        if(cal.getCode()==null)throw new ServiceException("请选择已有事项或P1～P5合并包");
        cal.setCode(cal.getCode().trim());
        if(targets().stream().noneMatch(t->cal.getCode().equals(t.get("code"))))
        { throw new ServiceException("排程对象必须为已有启用事项或P1～P5合并包，不能通过排程新增事项"); }
        if(cal.getBatch()==null||cal.getBatch().isBlank()||cal.getBatch().length()>32)throw new ServiceException("批次名称必填且不能超过32字");
        cal.setBatch(cal.getBatch().trim());
        if(!"0".equals(cal.getEnabled())&&!"1".equals(cal.getEnabled()))throw new ServiceException("排程状态无效");
        if(!"0".equals(cal.getDeadlineNextMonth())&&!"1".equals(cal.getDeadlineNextMonth()))throw new ServiceException("请选择当月或次月截止");
        if(cal.getRemindNote()!=null&&cal.getRemindNote().length()>64)throw new ServiceException("提醒说明不能超过64字");
        if(cal.getRemindDay()!=null&&(cal.getRemindDay()<1||cal.getRemindDay()>31))throw new ServiceException("提醒日只能填1～31，留空表示不设置定时提醒");
        boolean realtime="实时".equals(cal.getBatch());
        if(realtime)
        {
            var item=items.selectItemByCode(cal.getCode());
            var form=item==null?null:forms.selectFormById(item.getFormId());
            if(form==null||!"1".equals(form.getAlwaysOn()))throw new ServiceException("实时批次仅适用于已有常驻事项");
            if(cal.getRemindDay()!=null)throw new ServiceException("实时事项不使用每月提醒日，请留空");
            cal.setMonths("");cal.setDeadlineDay(null);
        }
        else
        {
            if(cal.getMonths()==null||cal.getMonths().isBlank())throw new ServiceException("请选择任务生成月份");
            SortedSet<Integer> months=new TreeSet<>();
            try { for(String token:cal.getMonths().split(",",-1)){int m=Integer.parseInt(token.trim());if(m<1||m>12)throw new IllegalArgumentException();months.add(m);} }
            catch(RuntimeException e){throw new ServiceException("任务生成月份须为1～12的整数，多个用逗号分隔");}
            cal.setMonths(months.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",")));
            if(cal.getDeadlineDay()==null||cal.getDeadlineDay()<1||cal.getDeadlineDay()>31)throw new ServiceException("截止日须为1～31");
            for(int m:months)
            {
                int dueMonth="1".equals(cal.getDeadlineNextMonth())?m%12+1:m;
                // A recurring schedule must also be valid in non-leap years.
                if(cal.getDeadlineDay()>Month.of(dueMonth).minLength())throw new ServiceException("截止日在所选月份不存在，请调整月份或日期");
                if(cal.getRemindDay()!=null&&cal.getRemindDay()>Month.of(m).minLength())throw new ServiceException("提醒日在所选月份不存在，请调整月份或日期");
            }
        }
        var duplicate=calendars.selectByCodeBatch(cal);
        if(duplicate!=null&&!duplicate.getCalId().equals(cal.getCalId()))throw new ServiceException("该事项/合并包的同名批次已存在，请直接编辑");
        if(cal.getCalId()==null)calendars.insertCalendar(cal);else calendars.updateCalendar(cal);
    }
    @Transactional
    public void remove(Long id) { get(id);calendars.deleteCalendarById(id); }
}
