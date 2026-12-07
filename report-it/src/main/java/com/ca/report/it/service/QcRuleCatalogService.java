package com.ca.report.it.service;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.*;
import com.ca.report.it.mapper.*;
import com.ca.report.it.util.QcInitialScoring;
import com.ruoyi.common.exception.ServiceException;

/** Versioned approved definitions. Loading/installing them never converts historical tasks. */
@Service
public class QcRuleCatalogService {
    private final Map<String,JSONObject> definitions=new LinkedHashMap<>(),forms=new LinkedHashMap<>();
    @Autowired private QcFormDefMapper formMapper;
    @Autowired private QcTaskMapper tasks;
    @Autowired private QcItemMapper itemMapper;
    @Autowired private QcWorkflowService workflows;
    @Autowired @org.springframework.context.annotation.Lazy private QcRbService rb;

    public QcRuleCatalogService() {
        var catalog=read("qc/catalog/2026/items.json");var formCatalog=read("qc/catalog/2026/forms.json");
        for(Object raw:catalog.getJSONArray("items")) {
            var item=(JSONObject)raw;String code=item.getString("code");
            if(code==null || definitions.put(code,item)!=null)throw invalid("事项代码为空或重复");
        }
        for(Object raw:formCatalog.getJSONArray("forms")) {
            var form=(JSONObject)raw;String code=form.getString("code");
            if(code==null || forms.put(code,form)!=null)throw invalid("表单代码为空或重复");
        }
        if(definitions.size()!=37 || !definitions.keySet().equals(forms.keySet()))throw invalid("须覆盖同一37事项及表单");
        BigDecimal total=BigDecimal.ZERO;Set<String> formIds=new HashSet<>();Set<Integer> ordinals=new HashSet<>();
        for(var item:definitions.values()) {
            var form=forms.get(item.getString("code"));String id=form.getString("formId");
            if(id==null || !id.matches("F_V3_2026_[A-Z0-9]+") || !formIds.add(id) || !id.equals(item.getString("formId")))throw invalid("正式表单ID不一致");
            if(!ordinals.add(item.getInteger("no")))throw invalid("事项序号重复");
            total=total.add(item.getBigDecimal("fullScore"));
            var schema=form.getJSONObject("formJson");
            if(schema==null || !"V3".equals(schema.getString("validationProfile")) || schema.getJSONArray("fields")==null)throw invalid("表单结构不完整");
            Map<String,String> fields=new HashMap<>();
            for(Object raw:schema.getJSONArray("fields")) {
                var f=(JSONObject)raw;if(f.getString("key")==null || fields.put(f.getString("key"),f.getString("type"))!=null)throw invalid("字段为空或重复");
            }
            if("PAUSED".equals(item.getString("scoringStatus"))) {
                if(!item.getJSONArray("variants").isEmpty())throw invalid("暂停事项不能包含可执行规则");continue;
            }
            for(Object raw:item.getJSONArray("variants"))validateRule(((JSONObject)raw).getJSONObject("initialRule"),item.getBigDecimal("fullScore"),fields);
            var annual=item.getJSONObject("annual");
            if(annual!=null && annual.getJSONObject("recordRule")!=null)validateRule(annual.getJSONObject("recordRule"),item.getBigDecimal("fullScore"),fields);
        }
        if(total.compareTo(new BigDecimal("100"))!=0)throw invalid("事项满分合计必须为100");
    }
    private static JSONObject read(String path) {
        try(var input=new ClassPathResource(path).getInputStream()){return JSON.parseObject(new String(input.readAllBytes(),StandardCharsets.UTF_8));}
        catch(Exception e){throw new IllegalStateException("正式质控目录读取失败："+path,e);}
    }
    private static JSONObject copy(JSONObject value){return JSON.parseObject(value.toJSONString());}
    public List<JSONObject> items(){return definitions.values().stream().map(QcRuleCatalogService::copy).toList();}
    public JSONObject item(String code){var value=definitions.get(code);if(value==null)throw invalid("事项不存在");return copy(value);}
    public JSONObject form(String code){var value=forms.get(code);if(value==null)throw invalid("表单不存在");return copy(value);}
    public String rule(String code,String variantKey) {
        var item=item(code);if("PAUSED".equals(item.getString("scoringStatus")))throw new ServiceException("该事项评分口径暂缓，不能启用评分");
        for(Object raw:item.getJSONArray("variants")){var v=(JSONObject)raw;if(Objects.equals(v.getString("key"),variantKey))return v.getJSONObject("initialRule").toJSONString();}
        throw invalid("请选择该事项的有效检查批次类型");
    }
    /** Explicit local installation only; immutable version IDs fail on conflicting pre-existing data. */
    @Transactional
    public int installForms() {
        int inserted=0;
        for(var entry:forms.values()) {
            var form=new QcFormDef();form.setFormId(entry.getString("formId"));form.setName(entry.getString("name"));
            form.setType(entry.getString("type"));form.setAlwaysOn(entry.getString("alwaysOn"));form.setFormJson(entry.getJSONObject("formJson").toJSONString());form.setVersion(3);form.setStatus("0");
            var existing=formMapper.selectFormById(form.getFormId());
            if(existing!=null) {
                if(!Objects.equals(existing.getVersion(),3) || !Objects.equals(existing.getStatus(),"0")
                    || !Objects.equals(existing.getName(),form.getName()) || !Objects.equals(existing.getType(),form.getType())
                    || !Objects.equals(existing.getAlwaysOn(),form.getAlwaysOn())
                    || !sameJson(JSON.parseObject(existing.getFormJson()),JSON.parseObject(form.getFormJson())))throw invalid("版本表单已存在不同内容，不能覆盖："+form.getFormId());
                continue;
            }
            if(formMapper.insertVersionedForm(form)!=1)throw invalid("正式表单保存失败");inserted++;
        }
        return inserted;
    }
    /** Configures an explicitly created new task only. Caller supplies approved dates, never inferred from old rows. */
    @Transactional
    public void configureTask(Long taskId,String variantKey,QcWorkflowTask configuration) {
        var task=tasks.selectTaskById(taskId);if(task==null)throw invalid("任务不存在");
        var actualItem=itemMapper.selectItemById(task.getItemId());if(actualItem==null)throw invalid("任务事项不存在");
        var entry=item(actualItem.getCode());String rule=rule(actualItem.getCode(),variantKey);
        if(!"FORM".equals(entry.getString("channel")))throw invalid("该事项须通过真实专用通道登记，不能伪装成普通表单任务");
        if(!Objects.equals(task.getFormId(),entry.getString("formId")))throw invalid("新任务未绑定当前正式版本表单");
        if(configuration==null || !Objects.equals(taskId,configuration.getTaskId()))throw invalid("窗口任务配置不一致");
        configuration.setInitialRuleJson(rule);configuration.setFullScoreSnapshot(entry.getBigDecimal("fullScore"));configuration.setSourceKind("FORM");
        if("ANNUAL_COUNT".equals(entry.getString("mode"))) {
            if(!"FINAL".equals(variantKey))throw invalid("年度阶段须关联已存在的收口集合，不能另建年度收口");
            var annual=entry.getJSONObject("annual");if(annual==null)throw invalid("年度累计配置缺失");
            workflows.registerAnnual(configuration,annual.getIntValue("requiredCount"),annual.getBigDecimal("missingPerRecord"),annual.getJSONObject("recordRule").toJSONString(),annual.getString("eventDateField"));
        } else {
            configuration.setScoringMode("BATCH");configuration.setAssessmentPhase("BATCH");workflows.register(configuration);
            if("RB".equals(actualItem.getCode())) {
                if(!variantKey.matches("Q[1-4]"))throw invalid("RB须选择对应季度");
                rb.register(taskId,configuration.getAssessmentYear(),Integer.parseInt(variantKey.substring(1)));
            }
        }
    }
    @Transactional
    public void configureAnnualStage(Long taskId,Long collectionTaskId,QcWorkflowTask configuration)
    {
        var task=tasks.selectTaskById(taskId);if(task==null)throw invalid("阶段任务不存在");
        var actualItem=itemMapper.selectItemById(task.getItemId());if(actualItem==null)throw invalid("事项不存在");
        var entry=item(actualItem.getCode());
        if(!"ANNUAL_COUNT".equals(entry.getString("mode")) || !Objects.equals(task.getFormId(),entry.getString("formId")))throw invalid("阶段须使用对应正式年度表单");
        if(configuration==null || !Objects.equals(taskId,configuration.getTaskId()))throw invalid("阶段任务配置不一致");
        configuration.setInitialRuleJson(rule(actualItem.getCode(),"PHASE"));configuration.setFullScoreSnapshot(entry.getBigDecimal("fullScore"));
        configuration.setSourceKind("FORM");configuration.setScoringMode("ANNUAL_COUNT");configuration.setAssessmentPhase("STAGE");configuration.setCollectionTaskId(collectionTaskId);
        workflows.register(configuration);
    }
    private static void validateRule(JSONObject rule,BigDecimal full,Map<String,String> fields) {
        if(rule==null || rule.getIntValue("version")!=3)throw invalid("正式规则必须显式使用分项评分版本3");
        QcInitialScoring.evaluate(rule.toJSONString(),full,null,false);
        for(Object raw:rule.getJSONArray("checks")) {
            var check=(JSONObject)raw;String op=check.getString("op");
            if(Set.of("all_attachments_missing","any_attachments_missing").contains(op)) {
                for(Object key:check.getJSONArray("fields"))requireType(fields,String.valueOf(key),Set.of("file","photo"));
            } else if("rate".equals(op)) {requireType(fields,check.getString("num"),Set.of("number"));requireType(fields,check.getString("den"),Set.of("number"));}
            else {requireType(fields,check.getString("field"),switch(op){case "bool_false"->Set.of("boolean");case "count_lt","count_gt"->Set.of("number");case "row_count_lt"->Set.of("table");case "attachment_count_lt"->Set.of("file","photo");case "natural_months_lt"->Set.of("date");default->Set.of();});}
            var when=check.getJSONObject("when");if(when!=null && !fields.containsKey(when.getString("field")))throw invalid("条件字段不存在");
        }
    }
    private static void requireType(Map<String,String> fields,String key,Set<String> types){if(key==null || !types.contains(fields.get(key)))throw invalid("初判字段或类型与表单不一致："+key);}
    private static boolean sameJson(Object a,Object b)
    {
        if(a instanceof Number x && b instanceof Number y)return new BigDecimal(x.toString()).compareTo(new BigDecimal(y.toString()))==0;
        if(a instanceof Map<?,?> x && b instanceof Map<?,?> y){if(!x.keySet().equals(y.keySet()))return false;for(var key:x.keySet())if(!sameJson(x.get(key),y.get(key)))return false;return true;}
        if(a instanceof List<?> x && b instanceof List<?> y){if(x.size()!=y.size())return false;for(int i=0;i<x.size();i++)if(!sameJson(x.get(i),y.get(i)))return false;return true;}
        return Objects.equals(a,b);
    }
    private static ServiceException invalid(String message){return new ServiceException("正式质控配置："+message);}
}
