package com.ca.report.it.util;

import java.util.HashSet;
import java.util.Set;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.exception.ServiceException;

/**
 * 合并包表单工具：按事项序号过滤出对应的节
 */
public class QcFormUtils
{
    /**
     * 合并包（package）表单的 sections 与 section_fields 一一对应，
     * section.item_no == qc_it_item.no；按任务所属事项只保留该节，
     * 单项表单原样返回。
     */
    public static String filterForItem(String formJson, Integer itemNo)
    {
        JSONObject fj = JSON.parseObject(formJson);
        if (itemNo == null)
        {
            return formJson;
        }
        JSONArray sections = fj.getJSONArray("sections");
        JSONArray sectionFields = fj.getJSONArray("section_fields");
        if (sections == null || sectionFields == null || sections.size() != sectionFields.size() || sections.size() <= 1)
        {
            return formJson;
        }
        for (int i = 0; i < sections.size(); i++)
        {
            JSONObject sec = sections.getJSONObject(i);
            if (!itemNo.equals(sec.getInteger("item_no")))
            {
                continue;
            }
            JSONArray keys = sectionFields.getJSONArray(i);
            Set<String> keySet = new HashSet<>();
            for (int j = 0; j < keys.size(); j++)
            {
                keySet.add(keys.getString(j));
            }
            JSONArray fields = new JSONArray();
            for (Object o : fj.getJSONArray("fields"))
            {
                JSONObject f = (JSONObject) o;
                if (keySet.contains(f.getString("key")))
                {
                    fields.add(f);
                }
            }
            JSONObject out = new JSONObject();
            out.put("fields", fields);
            JSONArray oneSec = new JSONArray();
            oneSec.add(sec);
            out.put("sections", oneSec);
            JSONArray oneSf = new JSONArray();
            oneSf.add(keys);
            out.put("section_fields", oneSf);
            return out.toJSONString();
        }
        throw new ServiceException("表单未配置当前事项，请联系管理员核对");
    }
}
