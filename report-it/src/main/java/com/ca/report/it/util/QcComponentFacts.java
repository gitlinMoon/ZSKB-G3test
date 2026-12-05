package com.ca.report.it.util;

import java.math.BigDecimal;
import com.alibaba.fastjson2.*;
import com.ruoyi.common.exception.ServiceException;

/** Builds only the explicit annual missing-count contribution; no guessed quality facts. */
public final class QcComponentFacts {
    private QcComponentFacts() { }
    public static String missingRecords(String rule,BigDecimal full,int missing,BigDecimal per) {
        JSONObject policy=QcScoreComponents.scorePolicy(rule,full);
        String missingId=policy.getString("missingRecordComponentId");
        if(missingId==null)throw new ServiceException("年度分项快照缺少缺量分项配置");
        JSONArray facts=new JSONArray();
        for(Object raw:policy.getJSONArray("components")) {
            var component=(JSONObject)raw;String id=component.getString("id");
            facts.add(JSONObject.of("componentId",id,"ruleId","annual_quantity_"+id,"factCode","annual_quantity_"+id,
                "points",id.equals(missingId)?per.multiply(BigDecimal.valueOf(missing)):BigDecimal.ZERO,
                "reason",id.equals(missingId)?"年度缺少"+missing+"条有效业务记录":"缺量核对不涉及该质量分项"));
        }
        return QcScoreComponents.normalizeDecision(rule,full,facts).detailJson();
    }
}
