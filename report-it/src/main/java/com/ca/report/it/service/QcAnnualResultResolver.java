package com.ca.report.it.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.alibaba.fastjson2.JSON;
import com.ca.report.it.domain.QcTaskFreeze;
import com.ca.report.it.domain.QcWorkflowTask;
import com.ca.report.it.mapper.QcAnnualMaterialMapper;
import com.ca.report.it.mapper.QcAnnualRecordVerdictMapper;
import com.ruoyi.common.exception.ServiceException;

/** Projects current effective record verdicts without mutating the immutable annual snapshot. */
@Service
public class QcAnnualResultResolver
{
    @Autowired private QcAnnualMaterialMapper materials;
    @Autowired private QcAnnualRecordVerdictMapper verdicts;

    public Map<String,Object> resolve(QcTaskFreeze frozen,QcWorkflowTask workflow)
    {
        if(frozen==null || workflow==null || !"ANNUAL_COUNT".equals(workflow.getScoringMode()))
        { throw new ServiceException("年度累计结果配置不完整"); }
        var policy=JSON.parseObject(frozen.getRuleSnapshotJson());
        if(policy==null || !"ANNUAL_COUNT".equals(policy.getString("scoringMode"))
                || !java.util.Set.of("STAGE","FINAL").contains(policy.getString("phase"))
                || policy.getInteger("requiredCount")==null || policy.getInteger("requiredCount")<1
                || policy.getBigDecimal("missingPerRecord")==null || policy.getBigDecimal("missingPerRecord").signum()<0
                || policy.getBigDecimal("fullScore")==null || policy.getBigDecimal("fullScore").signum()<0)
        { throw new ServiceException("冻结时的年度计分规则快照不完整"); }
        BigDecimal full=policy.getBigDecimal("fullScore");
        if(com.ca.report.it.util.QcScoreComponents.isV3(policy.getJSONObject("recordRule").toJSONString()))
        { return resolveComponents(frozen,policy,full); }
        List<Map<String,Object>> snapshot=materials.selectSnapshotRecords(frozen.getFreezeId());
        BigDecimal missing=BigDecimal.ZERO;
        if("FINAL".equals(policy.getString("phase")))
        {
            int count=Math.max(0,policy.getInteger("requiredCount")-snapshot.size());
            missing=policy.getBigDecimal("missingPerRecord").multiply(BigDecimal.valueOf(count));
        }
        BigDecimal automatic=missing,effective=missing;
        List<Map<String,Object>> rows=new ArrayList<>();
        for(var record:snapshot)
        {
            Long id=((Number)record.get("recordId")).longValue(),sub=((Number)record.get("subId")).longValue();
            BigDecimal initial=amount(record.get("initialDeduct"));
            var reviewed=verdicts.selectEffectiveRecord(id,sub);
            if(reviewed==null && record.get("lockedReviewTaskId")!=null && record.get("lockedSubId") instanceof Number locked
                    && locked.longValue()==sub)
            { throw new ServiceException("已定档年度材料缺少对应复核结论，暂停汇总以便核对"); }
            BigDecimal current=reviewed==null?initial:amount(reviewed.get("recordDeduct"));
            if(initial.signum()<0 || current.signum()<0 || initial.compareTo(full)>0 || current.compareTo(full)>0)
            { throw new ServiceException("年度材料裁定分值异常，暂停汇总以便核对"); }
            automatic=automatic.add(initial);effective=effective.add(current);
            var row=new HashMap<String,Object>();row.put("recordId",id);row.put("subId",sub);
            row.put("initialDeduct",initial);row.put("effectiveDeduct",current);
            row.put("reviewed",reviewed!=null);row.put("effectiveVerdict",reviewed);rows.add(row);
        }
        var result=new HashMap<String,Object>();result.put("countMissingDeduct",missing);
        result.put("initialDeduct",automatic.min(full));result.put("effectiveDeduct",effective.min(full));
        result.put("rawInitialDeduct",automatic);result.put("rawEffectiveDeduct",effective);
        result.put("recordCount",snapshot.size());result.put("requiredCount",policy.getInteger("requiredCount"));
        result.put("records",rows);return result;
    }

    private static BigDecimal amount(Object value)
    {
        if(value==null)throw new ServiceException("年度记录缺少扣分依据");
        return value instanceof BigDecimal decimal?decimal:new BigDecimal(String.valueOf(value));
    }

    private Map<String,Object> resolveComponents(QcTaskFreeze frozen,com.alibaba.fastjson2.JSONObject policy,BigDecimal full)
    {
        String rule=policy.getJSONObject("recordRule").toJSONString();
        var scorePolicy=com.ca.report.it.util.QcScoreComponents.scorePolicy(rule,full);
        var snapshot=materials.selectSnapshotRecords(frozen.getFreezeId());
        int missing="FINAL".equals(policy.getString("phase"))?Math.max(0,policy.getIntValue("requiredCount")-snapshot.size()):0;
        var initial=new ArrayList<com.ca.report.it.util.QcScoreComponents.Contribution>();
        var effective=new ArrayList<com.ca.report.it.util.QcScoreComponents.Contribution>();
        String missingDetail=com.ca.report.it.util.QcComponentFacts.missingRecords(rule,full,missing,policy.getBigDecimal("missingPerRecord"));
        initial.add(new com.ca.report.it.util.QcScoreComponents.Contribution("ANNUAL_QUANTITY",missingDetail));
        effective.add(new com.ca.report.it.util.QcScoreComponents.Contribution("ANNUAL_QUANTITY",missingDetail));
        var rows=new ArrayList<Map<String,Object>>();
        for(var record:snapshot)
        {
            Long id=((Number)record.get("recordId")).longValue(),sub=((Number)record.get("subId")).longValue();
            var auto=com.ca.report.it.util.QcInitialScoring.evaluate(rule,full,JSON.parseObject(String.valueOf(record.get("valuesJson"))),true);
            if(auto.deductAmount().compareTo(amount(record.get("initialDeduct")))!=0)throw new ServiceException("年度记录初判快照与分项依据不一致");
            var reviewed=verdicts.selectEffectiveRecord(id,sub);String detail=auto.detailJson();
            if(reviewed!=null)
            {
                if(reviewed.get("componentDetailJson")==null)throw new ServiceException("分项年度材料缺少有效裁定明细，不能按旧总额猜测");
                detail=String.valueOf(reviewed.get("componentDetailJson"));
                var verified=com.ca.report.it.util.QcScoreComponents.aggregate(scorePolicy,List.of(
                    new com.ca.report.it.util.QcScoreComponents.Contribution("VALIDATE",detail)));
                if(verified.deductAmount().compareTo(amount(reviewed.get("recordDeduct")))!=0
                    || JSON.parseObject(detail).getBigDecimal("deductAmount")==null
                    || verified.deductAmount().compareTo(JSON.parseObject(detail).getBigDecimal("deductAmount"))!=0)
                    throw new ServiceException("年度有效记录分项事实与已保存扣分不一致");
            }
            else if(record.get("lockedReviewTaskId")!=null && record.get("lockedSubId") instanceof Number locked && locked.longValue()==sub)
            { throw new ServiceException("已定档年度材料缺少对应复核结论"); }
            String namespace="RECORD:"+id+":"+sub;
            initial.add(new com.ca.report.it.util.QcScoreComponents.Contribution(namespace,auto.detailJson()));
            effective.add(new com.ca.report.it.util.QcScoreComponents.Contribution(namespace,detail));
            var row=new HashMap<String,Object>();row.put("recordId",id);row.put("subId",sub);row.put("initialDeduct",auto.deductAmount());
            row.put("effectiveDeduct",reviewed==null?auto.deductAmount():amount(reviewed.get("recordDeduct")));
            row.put("reviewed",reviewed!=null);row.put("effectiveVerdict",reviewed);rows.add(row);
        }
        var auto=com.ca.report.it.util.QcScoreComponents.aggregate(scorePolicy,initial);
        var current=com.ca.report.it.util.QcScoreComponents.aggregate(scorePolicy,effective);
        var result=new HashMap<String,Object>();result.put("countMissingDeduct",policy.getBigDecimal("missingPerRecord").multiply(BigDecimal.valueOf(missing)));
        result.put("initialDeduct",auto.deductAmount());result.put("effectiveDeduct",current.deductAmount());
        result.put("rawInitialDeduct",JSON.parseObject(auto.detailJson()).getBigDecimal("rawDeduct"));
        result.put("rawEffectiveDeduct",JSON.parseObject(current.detailJson()).getBigDecimal("rawDeduct"));
        result.put("initialComponentDetailJson",auto.detailJson());result.put("effectiveComponentDetailJson",current.detailJson());
        result.put("recordCount",snapshot.size());result.put("requiredCount",policy.getIntValue("requiredCount"));result.put("records",rows);return result;
    }
}
