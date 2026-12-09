package com.ca.report.it.service;

import java.math.*;
import java.time.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.*;
import com.ruoyi.common.exception.ServiceException;

/** Approved RB calendar reports: separate quarter deductions and capped annual component sums. */
@Service
public class QcRbService {
    public static final String FORM_ID="F_V3_2026_RB2";
    private static final BigDecimal FULL=new BigDecimal("4.00");
    private static final Set<String> VALUE_KEYS=Set.of("reports","report_files","major_expected","major_closed","major","material_note","expected_reports","present_reports","major_unclosed");
    @Autowired private QcRbMapper mapper;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcItemMapper items;
    @Autowired private QcWorkflowMapper workflows;
    @Autowired private QcSubmissionMapper submissions;
    @Autowired private QcAttachmentMapper attachments;
    @Autowired @Lazy private QcAttachmentService attachmentService;
    @Autowired @Lazy private IQcSubmissionService submissionService;
    @Autowired private QcYearService years;
    @Autowired private QcScopeService scope;
    @Autowired(required=false) private Clock clock=Clock.systemUTC();

    /** Trusted scheduler only; the calendar and denominator remain immutable after registration. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void register(Long taskId,int year,int quarter) {
        var calendar=QcRbCalendar.quarter(year,quarter);years.lockForRegistration(year);
        var task=tasks.selectTaskForUpdate(taskId);var window=workflows.selectWorkflowForUpdate(taskId);checkTask(task);checkWindow(window,calendar);
        checkPeriodKey(task,calendar);
        if(!FORM_ID.equals(task.getFormId()))throw invalid("请选择正式逐件报送表单，不能覆盖旧RB材料");
        var existing=mapper.calendar(taskId);
        if(existing!=null){if(count(existing.get("year"),"考核年度")!=year || count(existing.get("quarter"),"考核季度")!=quarter)throw invalid("同一报送任务已绑定另一季度，不能静默改期");checkedCalendar(taskId,window);return;}
        if(submissions.selectSubmissionByTaskId(taskId)!=null)throw invalid("已有材料的任务不能补认新RB日历");
        String json=calendar.json().toJSONString();var row=new LinkedHashMap<String,Object>();
        row.put("taskId",taskId);row.put("year",year);row.put("quarter",quarter);row.put("from",java.sql.Date.valueOf(calendar.from()));row.put("through",java.sql.Date.valueOf(calendar.through()));row.put("expectedReports",calendar.expectedReports());row.put("calendarJson",json);row.put("calendarHash",hash(json));row.put("createdAt",Date.from(clock.instant()));
        if(mapper.insertCalendar(row)!=1)throw invalid("正式应报日历登记失败");
    }

    /** Ordinary V3 rule, with a snapshotted missing denominator and no annual ratio recomputation. */
    public static String rule(int year,int quarter) {
        var calendar=QcRbCalendar.quarter(year,quarter);
        var policy=JSONObject.of("policyId",year+".RB","revision",2,"itemCap",4,"components",JSONArray.of(
            JSONObject.of("id","timely_reporting","label","报送完整率","cap",2,"aggregation","SUM"),
            JSONObject.of("id","major_issue_closure","label","重大问题响应闭环","cap",2,"aggregation","SUM")));
        var missing=JSONArray.of(
            JSONObject.of("componentId","timely_reporting","ruleId","missing_reports","factCode","missing_reports","points",2,"op","rate","numerator",0,"denominator",calendar.expectedReports(),"fullPoints",2,"reason","整批未提交，报送完整率为0；应报量来自已封存的季度日历"),
            JSONObject.of("componentId","major_issue_closure","ruleId","missing_major","factCode","missing_major","points",0,"reason","未提交不据此虚构实际重大问题；闭环缺陷由具体证据裁定"));
        return JSONObject.of("version",3,"scorePolicy",policy,"missing_submission",JSONObject.of("facts",missing),"checks",JSONArray.of(
            JSONObject.of("id","reporting_rate","componentId","timely_reporting","op","rate","num","present_reports","den","expected_reports","points",2,"desc","按本季唯一报告期的实交件数与系统应报件数计算"),
            JSONObject.of("id","major_unclosed","componentId","major_issue_closure","op","count_gt","field","major_unclosed","threshold",0,"per",new BigDecimal("0.50"),"desc","实际重大问题未闭环，每例扣0.5分；全年闭环分项最多扣2分"))).toJSONString();
    }

    public boolean isCurrentTask(Long taskId){var task=taskId==null?null:tasks.selectTaskById(taskId);return task!=null && FORM_ID.equals(task.getFormId());}
    public Map<String,Object> calendar(Long taskId) {
        var task=task(taskId);scope.checkTaskAccess(task);return new LinkedHashMap<>(checkedCalendar(taskId,workflows.selectWorkflow(taskId)).json());
    }

    /** Ordinary submit calls this before form validation. All client supplied derived counts are replaced. */
    public JSONObject normalize(Long taskId,JSONObject original) {
        var task=task(taskId);scope.checkTaskWriteAccess(task);
        return normalizeValues(task,checkedCalendar(taskId,workflows.selectWorkflow(taskId)),original,true);
    }

    /** Called inside freeze; validates against the immutable calendar and the exact workflow rule. */
    public QcInitialScoring.Result evaluate(Long taskId,QcWorkflowTask window,JSONObject values,boolean present) {
        var task=task(taskId);var calendar=checkedCalendar(taskId,window);
        return QcInitialScoring.evaluate(window.getInitialRuleJson(),FULL,present?normalizeValues(task,calendar,values,false):null,present);
    }
    public Map<String,Object> taskPage(Long taskId,Long subId,boolean readOnly) {
        var task=task(taskId);scope.checkTaskAccess(task);
        var data=new LinkedHashMap<>(submissionService.getFillData(taskId,subId,!readOnly && subId==null));
        data.put("rbCalendar",calendar(taskId));data.put("rbBusinessDate",LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE)).toString());
        data.put("canSubmit",!readOnly && subId==null && Boolean.TRUE.equals(data.get("canSubmit")));return data;
    }

    /** Compatibility only: the abandoned leader denominator never participates in new scoring. */
    public Map<String,Object> page(Long selectedTaskId) {
        scope.checkNonReviewAccess();if(selectedTaskId!=null)scope.checkTaskAccess(task(selectedTaskId));
        return Map.of("taskId",selectedTaskId==null?0:selectedTaskId,"notice","RB已改为系统季度日历统计应报数，请到填报任务逐件提交周报、月报；原负责人基数不参与评分。","canEdit",false);
    }
    public Map<String,Object> saveExpected(Long taskId,int count,Long revision,String reason) {
        scope.checkNonReviewAccess();throw invalid("负责人自定应报数入口已停用；应报数由系统季度日历自动确定");
    }

    private JSONObject normalizeValues(QcTask task,QcRbCalendar.Quarter calendar,JSONObject original,boolean editing) {
        if(original==null || !VALUE_KEYS.containsAll(original.keySet()))throw invalid("填报字段无效，请刷新正式报送表单");
        var values=JSON.parseObject(original.toJSONString());
        if(!(values.get("reports") instanceof JSONArray rows) || rows.size()>calendar.expectedReports())throw invalid("报告记录须为本季应报清单内的逐期表格");
        var evidence=ids(values.get("report_files"),"报告证明材料");var majorFiles=ids(values.get("major"),"重大问题证明材料");
        var reportIds=new TreeSet<Long>();var periods=new HashSet<String>();var normalized=new JSONArray();var priorOwners=priorAttachmentPeriods(task.getTaskId());
        for(Object raw:rows) {
            if(!(raw instanceof JSONArray row) || row.size()!=3 || row.stream().anyMatch(cell->!(cell instanceof String)))throw invalid("每份报告必须有类型、所属期和证明材料");
            var period=QcRbCalendar.requirePeriod(calendar,row.getString(0),row.getString(1));
            if(period.periodEnd().isAfter(LocalDate.now(clock.withZone(QcWorkflowWindow.BUSINESS_ZONE))))throw invalid("尚未结束的报告期不能提前填报");
            if(!periods.add(period.key()))throw invalid("同一周报或月报期间只能计一件，多附件请放在同一栏");
            var files=csvIds(row.getString(2));if(files.isEmpty())throw invalid("每件报告至少上传一份证明材料");
            for(long id:files) {
                if(!reportIds.add(id))throw invalid("同一附件不能重复用于不同报告期");
                String owner=priorOwners.get(id);if(owner!=null && !owner.equals(period.key()))throw invalid("已提交附件不能移作另一报告期，请为该期上传真实材料");
            }
            normalized.add(JSONArray.of(period.type().name(),period.periodEnd().toString(),files.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","))));
        }
        if(!reportIds.equals(evidence))throw invalid("逐件报告附件与本轮报告材料不一致，请刷新后重新选择");
        if(!Collections.disjoint(evidence,majorFiles))throw invalid("报告材料和重大问题材料不能重复占用同一附件");
        int majorExpected=count(values.get("major_expected"),"实际重大问题应闭环数"),majorClosed=count(values.get("major_closed"),"实际重大问题已闭环数");
        if(majorClosed>majorExpected)throw invalid("已闭环数不能大于实际应闭环数");
        if(editing && majorExpected>0 && majorFiles.isEmpty())throw invalid("实际重大问题应闭环数大于0时，必须上传重大问题闭环证明材料");
        if(values.containsKey("material_note") && !(values.get("material_note") instanceof String))throw invalid("材料说明须为文本");
        if(values.getString("material_note")!=null && values.getString("material_note").length()>2000)throw invalid("材料说明最多2000字");
        for(long id:evidence)checkAttachment(task,id,"report_files",editing);for(long id:majorFiles)checkAttachment(task,id,"major",editing);
        normalized.sort(Comparator.comparing(r->((JSONArray)r).getString(1)+":"+((JSONArray)r).getString(0)));
        values.put("reports",normalized);values.put("report_files",new JSONArray(evidence));values.put("major",new JSONArray(majorFiles));
        values.put("major_expected",majorExpected);values.put("major_closed",majorClosed);values.put("major_unclosed",majorExpected-majorClosed);
        values.put("expected_reports",calendar.expectedReports());values.put("present_reports",periods.size());return values;
    }
    private Map<Long,String> priorAttachmentPeriods(Long taskId) {
        var owners=new HashMap<Long,String>();
        for(var prior:submissions.selectSubmissionHistory(taskId)) {
            var values=JSON.parseObject(prior.getValuesJson());if(values==null || !(values.get("reports") instanceof JSONArray reports))continue;
            for(Object raw:reports) {
                if(!(raw instanceof JSONArray row) || row.size()!=3)throw invalid("历史报告记录不完整，暂停重报以便核对");
                String key=row.getString(0)+":"+row.getString(1);
                for(long id:csvIds(row.getString(2))){String old=owners.putIfAbsent(id,key);if(old!=null&&!old.equals(key))throw invalid("历史附件存在跨报告期冲突，请联系运维核对");}
            }
        }return owners;
    }
    private void checkAttachment(QcTask task,long id,String field,boolean editing) {
        if(editing){attachmentService.validateForSubmission(id,task,null,field);return;}
        var file=attachments.selectAttachmentById(id);
        if(file==null || !Objects.equals(task.getTaskId(),file.getTaskId()) || !Objects.equals(task.getOrgId(),file.getOrgId()) || !field.equals(file.getFieldKey()) || !"submission".equals(file.getBizType()) || file.getBizId()==null || file.getBizId()<=0 || mapper.submittedAttachment(task.getTaskId(),id,field)<1)throw invalid("冻结报告的附件归属或提交引用不完整");
    }
    private QcRbCalendar.Quarter checkedCalendar(Long taskId,QcWorkflowTask window) {
        var row=mapper.calendar(taskId);if(row==null)throw invalid("本任务尚未登记正式应报日历，不能猜应报数");
        var calendar=QcRbCalendar.quarter(count(row.get("year"),"考核年度"),count(row.get("quarter"),"考核季度"));String json=calendar.json().toJSONString();
        if(!hash(json).equals(row.get("calendarHash")) || !sameJson(calendar.json(),JSON.parseObject(String.valueOf(row.get("calendarJson")))) || !calendar.from().equals(day(row.get("from"))) || !calendar.through().equals(day(row.get("through"))) || calendar.expectedReports()!=count(row.get("expectedReports"),"系统应报数"))throw invalid("应报日历快照校验失败，暂停评分以便核对");
        checkWindow(window,calendar);checkPeriodKey(task(taskId),calendar);return calendar;
    }
    private static void checkWindow(QcWorkflowTask window,QcRbCalendar.Quarter calendar) {
        LocalDate normal=calendar.quarter()==4?LocalDate.of(calendar.year(),11,10):calendar.through().plusDays(1).withDayOfMonth(10);
        int grace=calendar.quarter()==4?0:15;Instant end=normal.plusDays(grace+1).atStartOfDay(QcWorkflowWindow.BUSINESS_ZONE).toInstant();
        if(window==null || !Objects.equals(window.getAssessmentYear(),calendar.year()) || !"FORM".equals(window.getSourceKind()) || !"BATCH".equals(window.getScoringMode()) || !"BATCH".equals(window.getAssessmentPhase()) || window.getFullScoreSnapshot()==null || FULL.compareTo(window.getFullScoreSnapshot())!=0 || !sameJson(JSON.parseObject(rule(calendar.year(),calendar.quarter())),JSON.parseObject(window.getInitialRuleJson())) || window.getOpeningDate()==null || !day(window.getOpeningDate()).equals(calendar.from()) || window.getNormalDueDate()==null || !day(window.getNormalDueDate()).equals(normal) || !Objects.equals(window.getGraceDays(),grace) || !Objects.equals(window.getLateEnabled(),grace>0) || window.getFinalEndAt()==null || !window.getFinalEndAt().toInstant().equals(end))throw invalid("报送任务的季度、规则或截止与正式日历不一致");
    }
    private static void checkPeriodKey(QcTask task,QcRbCalendar.Quarter calendar){if(task==null || task.getPeriodKey()==null || !task.getPeriodKey().startsWith(calendar.year()+"-") || !task.getPeriodKey().endsWith("-Q"+calendar.quarter()))throw invalid("报送任务所属期与季度日历不一致");}
    private QcTask task(Long id){var task=id==null?null:tasks.selectTaskById(id);checkTask(task);return task;}
    private void checkTask(QcTask task){var item=task==null?null:items.selectItemById(task.getItemId());if(task==null || item==null || !"RB".equals(item.getCode()) || !"0".equals(item.getStatus()))throw invalid("请选择有效RB报送任务");}
    private static SortedSet<Long> ids(Object raw,String label){if(!(raw instanceof JSONArray array))throw invalid(label+"须为附件列表");var ids=new TreeSet<Long>();for(Object value:array){long id=positiveId(value);if(!ids.add(id))throw invalid(label+"存在重复附件");}return ids;}
    private static SortedSet<Long> csvIds(String csv){var result=new TreeSet<Long>();if(csv==null || csv.isBlank())return result;if(csv.length()>20000)throw invalid("单件报告附件过多");for(String part:csv.split(",",-1)){if(!part.trim().matches("[1-9][0-9]{0,18}"))throw invalid("报告附件编号格式错误");long id;try{id=Long.parseLong(part.trim());}catch(NumberFormatException e){throw invalid("报告附件编号无效");}if(!result.add(id))throw invalid("同件报告不能重复引用同一附件");}return result;}
    private static long positiveId(Object value){try{if(!(value instanceof Number))throw new NumberFormatException();long v=new BigDecimal(value.toString()).longValueExact();if(v<=0)throw new NumberFormatException();return v;}catch(RuntimeException e){throw invalid("附件编号无效");}}
    private static int count(Object value,String label){try{if(!(value instanceof Number))throw new NumberFormatException();int count=new BigDecimal(value.toString()).intValueExact();if(count<0)throw new NumberFormatException();return count;}catch(RuntimeException e){throw invalid(label+"须为有效非负整数");}}
    private static LocalDate day(Object value){if(value instanceof java.sql.Date d)return d.toLocalDate();if(value instanceof Date d)return Instant.ofEpochMilli(d.getTime()).atZone(QcWorkflowWindow.BUSINESS_ZONE).toLocalDate();if(value instanceof LocalDate d)return d;if(value instanceof LocalDateTime d)return d.toLocalDate();throw invalid("任务日期不完整");}
    private static String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private static boolean sameJson(Object left,Object right){if(left instanceof Number a && right instanceof Number b)return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()))==0;if(left instanceof Map<?,?> a && right instanceof Map<?,?> b){if(!a.keySet().equals(b.keySet()))return false;for(Object key:a.keySet())if(!sameJson(a.get(key),b.get(key)))return false;return true;}if(left instanceof List<?> a && right instanceof List<?> b){if(a.size()!=b.size())return false;for(int i=0;i<a.size();i++)if(!sameJson(a.get(i),b.get(i)))return false;return true;}return Objects.equals(left,right);}
    private static ServiceException invalid(String message){return new ServiceException("RB："+message);}
}
