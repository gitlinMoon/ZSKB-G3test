package com.ca.report.it.service;

import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcWorkflowWindow;
import com.ruoyi.common.exception.ServiceException;

/** Explicit extension of the immutable ordinary schedule, followed by a complete yearly inventory. */
@Service
public class QcChannelPlanService {
    @Autowired private QcChannelPlanMapper mapper;
    @Autowired private QcScheduleService schedules;
    @Autowired private QcScheduleMapper scheduleMapper;
    @Autowired private QcScopeService scope;
    @Autowired private QcRuleCatalogService catalog;
    @Autowired private QcOrgMapper orgs;
    @Autowired private QcItemMapper items;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcAssignmentMapper assignments;
    @Autowired private QcWorkflowService workflows;
    @Autowired private QcWorkflowMapper windows;
    @Autowired private QcYearService years;
    @Autowired private QcYearMapper yearMapper;
    @Autowired private QcBfService bf;
    @Autowired private QcSjxhService sjxh;
    @Autowired private QcBfMapper mailBindings;
    @Autowired private QcSjxhMapper eventChecks;
    @Autowired(required=false) private Clock clock=Clock.systemUTC();
    public Map<String,Object> preview() {
        ops();var institutions=orgs.selectEnabledOrgs();var saved=mapper.plan(2026);
        return Map.of("year",2026,"orgCount",institutions.size(),"tasksPerOrg",18,"expectedTaskCount",institutions.size()*18,
            "registeredTaskCount",mapper.taskRows(2026).size(),"activated",saved!=null,"canActivate",ready(),"notice",
            ready()?"启用BF十个月、SJXH四次检查与RB四批，并登记ZGZL动态来源；已有普通任务及历史材料保持。":"RB评分或SJXH检查覆盖口径尚未完成，相关业务结论确定后才能启用完整年度。");
    }
    private boolean ready(){return !"PAUSED".equals(catalog.item("RB").getString("scoringStatus")) && Boolean.TRUE.equals(catalog.item("SJXH").getJSONObject("schedule").getBoolean("continuousCheckCoverageApproved"));}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> activate() {
        ops();if(!ready())throw new ServiceException("请先完成RB评分与销毁检查覆盖口径核对");
        // The idempotent ordinary activation also checks every stored registration for drift.
        schedules.persist();
        var enabled=orgs.selectEnabledOrgs().stream().sorted(Comparator.comparing(QcOrg::getOrgId)).toList();
        var identity=new JSONArray();for(var o:enabled)identity.add(JSONArray.of(o.getOrgId(),o.getOrgCode(),o.getDeptId()));
        String config=JSON.toJSONString(JSONObject.of("version",1,"orgs",identity,"BF",catalog.item("BF"),"SJXH",catalog.item("SJXH"),"RB",catalog.item("RB")));
        String hash=hash(config);var prior=mapper.plan(2026);
        if(prior!=null) {
            if(!hash.equals(prior.get("planHash")))throw new ServiceException("特殊通道计划或机构范围已变化，不能静默重建");
            verify(enabled);return preview();
        }
        if(!mapper.taskRows(2026).isEmpty())throw new ServiceException("存在未完成的特殊通道登记，暂停以便核对");
        years.declareDynamicSources(2026);catalog.installForms();
        for(var org:enabled) {
            for(int month=1;month<=10;month++) {
                LocalDate opening=LocalDate.of(2026,month,1).plusMonths(1);LocalDate due=opening.withDayOfMonth(month==10?1:5);int grace=month==10?3:15;
                Long id=create(org,"BF","MONTHLY","M"+month,opening,due,grace,"MAIL");bf.registerTask(id,String.format("2026%02d",month));
            }
            LocalDate from=LocalDate.of(2025,11,5);
            for(int quarter=1;quarter<=4;quarter++) {
                int month=new int[]{3,6,9,10}[quarter-1];LocalDate open=LocalDate.of(2026,month,1),due=open.withDayOfMonth(quarter==4?20:10),through=due.plusDays(15);
                Long id=create(org,"SJXH","QUARTER_LINK","Q"+quarter,open,due,15,"EVENT");sjxh.registerCheck(id,from,through);from=through.plusDays(1);
                LocalDate rbDue=open.withDayOfMonth(10);create(org,"RB","DEFAULT","Q"+quarter,open,rbDue,15,"FORM");
            }
        }
        var row=new HashMap<String,Object>();row.put("year",2026);row.put("planHash",hash);row.put("configJson",config);row.put("createdAt",Date.from(clock.instant()));
        if(mapper.insertPlan(row)!=1)throw new ServiceException("特殊通道计划保存失败");
        verify(enabled);sealCompleteManifest();return preview();
    }
    private Long create(QcOrg org,String code,String variant,String period,LocalDate open,LocalDate due,int grace,String channel) {
        var item=items.selectItemByCode(code);if(item==null||!"0".equals(item.getStatus()))throw new ServiceException("正式事项未启用："+code);
        var task=new QcTask();task.setOrgId(org.getOrgId());task.setItemId(item.getItemId());task.setFormId(catalog.item(code).getString("formId"));task.setPeriodKey("2026-N06-"+code+"-"+period);
        task.setBatch(code.equals("BF")?"月度":code.equals("SJXH")?"季度事件检查":"季度");task.setStatus("待填报");task.setDueDate(date(due));task.setRemindAt(date(open));
        Long assignee=assignments.selectAssigneeId(org.getOrgId(),item.getItemId());
        if(assignee!=null && org.getDeptId()!=null && assignments.selectUsersByDept(org.getDeptId()).stream().anyMatch(u->assignee.equals(((Number)u.get("user_id")).longValue())))task.setAssigneeId(assignee);
        if(tasks.insertScheduledTask(task)!=1)throw new ServiceException("特殊通道任务登记失败");
        var w=new QcWorkflowTask();w.setTaskId(task.getTaskId());w.setAssessmentYear(2026);w.setOpeningDate(date(open));w.setNormalDueDate(date(due));w.setLateEnabled(grace>0);w.setGraceDays(grace);
        w.setSourceKind(channel);w.setInitialRuleJson(catalog.rule(code,variant));w.setFullScoreSnapshot(item.getScore());
        if("FORM".equals(channel))catalog.configureTask(task.getTaskId(),variant,w);else workflows.registerChannel(w);
        mapper.insertTask(Map.of("year",2026,"orgId",org.getOrgId(),"code",code,"period",period,"taskId",task.getTaskId()));
        return task.getTaskId();
    }
    private void verify(List<QcOrg> enabled) {
        var rows=mapper.taskRows(2026);if(rows.size()!=enabled.size()*18)throw new ServiceException("特殊通道任务登记不完整");
        var wanted=new HashSet<String>();for(var org:enabled){for(int month=1;month<=10;month++)wanted.add(org.getOrgId()+":BF:M"+month);for(int q=1;q<=4;q++){wanted.add(org.getOrgId()+":SJXH:Q"+q);wanted.add(org.getOrgId()+":RB:Q"+q);}}
        for(var row:rows){Long id=((Number)row.get("taskId")).longValue();var task=tasks.selectTaskById(id);var window=windows.selectWorkflow(id);
            if(task==null||window==null||!Objects.equals(task.getOrgId(),((Number)row.get("orgId")).longValue())||!Objects.equals(window.getAssessmentYear(),2026)
                ||!Objects.equals(items.selectItemById(task.getItemId()).getCode(),row.get("code")))throw new ServiceException("特殊通道登记与真实任务不一致");
            String code=String.valueOf(row.get("code")),period=String.valueOf(row.get("period"));
            if(!wanted.remove(task.getOrgId()+":"+code+":"+period))throw new ServiceException("特殊通道存在重复或计划外批次");
            int index=Integer.parseInt(period.substring(1));LocalDate opening,due;int grace;String variant,source;
            if(code.equals("BF")){opening=LocalDate.of(2026,index,1).plusMonths(1);due=opening.withDayOfMonth(index==10?1:5);grace=index==10?3:15;variant="MONTHLY";source="MAIL";}
            else{opening=LocalDate.of(2026,new int[]{3,6,9,10}[index-1],1);due=opening.withDayOfMonth(code.equals("SJXH")&&index==4?20:10);grace=15;variant=code.equals("SJXH")?"QUARTER_LINK":"DEFAULT";source=code.equals("SJXH")?"EVENT":"FORM";}
            Instant end=due.plusDays(grace+1).atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant();
            if(!Objects.equals(task.getFormId(),catalog.item(code).getString("formId")) || !Objects.equals(task.getPeriodKey(),"2026-N06-"+code+"-"+period)
                || !due.equals(QcWorkflowService.businessDate(task.getDueDate())) || !opening.equals(QcWorkflowService.businessDate(window.getOpeningDate()))
                || !due.equals(QcWorkflowService.businessDate(window.getNormalDueDate())) || !end.equals(window.getFinalEndAt().toInstant())
                || !Objects.equals(window.getGraceDays(),grace) || !Boolean.TRUE.equals(window.getLateEnabled()) || !source.equals(window.getSourceKind())
                || !"BATCH".equals(window.getScoringMode()) || !"BATCH".equals(window.getAssessmentPhase())
                || window.getFullScoreSnapshot().compareTo(catalog.item(code).getBigDecimal("fullScore"))!=0
                || !sameJson(JSON.parseObject(window.getInitialRuleJson()),JSON.parseObject(catalog.rule(code,variant))))throw new ServiceException("特殊通道任务配置已偏离正式计划："+code+"/"+period);
            if(code.equals("BF")){var binding=mailBindings.selectBinding(id);var org=enabled.stream().filter(o->task.getOrgId().equals(o.getOrgId())).findFirst().orElseThrow();
                if(binding==null || !String.format("2026%02d",index).equals(binding.get("businessMonth")) || !org.getOrgCode().equals(binding.get("orgCode")) || !bf.mailboxKey().equals(binding.get("mailboxKey")))throw new ServiceException("BF邮箱绑定与任务计划不一致");}
            if(code.equals("SJXH")){var check=eventChecks.check(id);LocalDate from=index==1?LocalDate.of(2025,11,5):LocalDate.of(2026,new int[]{3,6,9}[index-2],25).plusDays(1);
                if(check==null || !from.equals(day(check.get("coverageStart"))) || !due.plusDays(grace).equals(day(check.get("coverageEnd"))))throw new ServiceException("SJXH检查覆盖范围已变化");}
        }
        if(!wanted.isEmpty())throw new ServiceException("特殊通道缺少应有批次");
    }
    private static boolean sameJson(Object actual,Object expected){
        if(actual instanceof Number a && expected instanceof Number b)return new java.math.BigDecimal(a.toString()).compareTo(new java.math.BigDecimal(b.toString()))==0;
        if(actual instanceof Map<?,?> a && expected instanceof Map<?,?> b){if(!a.keySet().equals(b.keySet()))return false;for(Object k:a.keySet())if(!sameJson(a.get(k),b.get(k)))return false;return true;}
        if(actual instanceof List<?> a && expected instanceof List<?> b){if(a.size()!=b.size())return false;for(int i=0;i<a.size();i++)if(!sameJson(a.get(i),b.get(i)))return false;return true;}return Objects.equals(actual,expected);
    }
    private static LocalDate day(Object value){if(value instanceof java.sql.Date d)return d.toLocalDate();if(value instanceof Date d)return d.toInstant().atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();if(value instanceof LocalDate d)return d;if(value instanceof LocalDateTime d)return d.toLocalDate();throw new ServiceException("通道日期配置不完整");}
    private void sealCompleteManifest() {
        var plans=new ArrayList<QcExpectedItemPlan>();var definitions=catalog.items();var ordinary=new com.ca.report.it.util.QcSchedulePlan();
        for(var definition:definitions) {
            String code=definition.getString("code");var item=items.selectItemByCode(code);
            int scored=(int)ordinary.batches(code).stream().filter(b->!"STAGE".equals(b.phase())).count(),stage=(int)ordinary.batches(code).stream().filter(b->"STAGE".equals(b.phase())).count();
            String mode="ANNUAL_COUNT".equals(definition.getString("mode"))?"ANNUAL_COUNT":"BATCH";
            if(code.equals("BF"))scored=10;if(code.equals("SJXH")||code.equals("RB"))scored=4;if(code.equals("ZGZL")){mode="DYNAMIC";scored=0;}
            plans.add(new QcExpectedItemPlan(item.getItemId(),mode,scored,stage));
        }
        var ids=yearMapper.selectWorkflows(2026).stream().map(row->((Number)row.get("taskId")).longValue()).toList();years.sealManifest(2026,plans,ids);
    }
    public Long linkedSjxh(Long orgId,String period) {
        scope.checkNonReviewAccess();if(!scope.canReadOrg(orgId))throw new ServiceException("无权访问该机构销毁检查");
        if(period==null||!period.matches("2026-P4-Q[1-4]"))return null;
        var row=mapper.task(orgId,"SJXH",period.substring(period.length()-2));if(row==null)return null;
        Long id=((Number)row.get("taskId")).longValue();try{scope.checkTaskAccess(tasks.selectTaskById(id));return id;}catch(ServiceException e){return null;}
    }
    public List<Map<String,Object>> reminders() {
        scope.checkNonReviewAccess();var result=new ArrayList<Map<String,Object>>();
        for(var raw:mapper.reminders(Date.from(clock.instant()))) {
            Long taskId=((Number)raw.get("taskId")).longValue();try{scope.checkTaskAccess(tasks.selectTaskById(taskId));}catch(ServiceException e){continue;}
            var row=new LinkedHashMap<>(raw);var window=windows.selectWorkflow(taskId);
            row.put("normalDue",QcWorkflowService.businessDate(window.getNormalDueDate()).toString());
            row.put("finalDue",window.getFinalEndAt().toInstant().atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate().minusDays(1).toString());
            row.put("remindDate",QcWorkflowService.businessDate(window.getOpeningDate()).toString());
            row.put("periodLabel",com.ca.report.it.util.QcPeriodLabels.label(String.valueOf(row.remove("periodKey"))));row.remove("finalEnd");result.add(row);
        }return result;
    }
    private void ops(){if(!scope.isSystemAdmin())throw new ServiceException("仅运维可启用完整年度通道计划");}
    private static Date date(LocalDate value){return Date.from(value.atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant());}
    private static String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
