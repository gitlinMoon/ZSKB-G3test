package com.ca.report.it.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * 同一最终截止批次、全集团合格任务池的60%无放回抽样纯计算。
 * 调用方负责确定已冻结且有材料的任务池，并保存任务池、种子和抽样结果。
 * 此类不建复核任务、不分派人员，也不提供持久化防重；重跑须复用已保存的批次。
 */
public final class QcSamplingPolicy
{
    private QcSamplingPolicy() { }

    /** ceil(n * 3 / 5)，使用long中间值避免大任务数溢出。 */
    public static int sampleSize(int populationSize)
    {
        if (populationSize < 0) { throw new IllegalArgumentException("任务池数量不能为负数"); }
        return (int) (((long) populationSize * 3 + 4) / 5);
    }

    /**
     * 对任务ID排序后使用调用方保存的种子抽样，消除查询返回顺序对重现的影响。
     * 不修改输入集合；结果按ID排序、不可修改。不得把可预测的固定种子用于所有生产批次。
     */
    public static List<Long> selectTaskIds(Collection<Long> population, long seed)
    {
        if (population == null) { throw new IllegalArgumentException("任务池不能为空"); }
        List<Long> ids = new ArrayList<>(population.size());
        Set<Long> seen = new HashSet<>();
        for (Long id : population)
        {
            if (id == null || id <= 0 || !seen.add(id))
            { throw new IllegalArgumentException("任务池ID须为非空、不重复的正整数"); }
            ids.add(id);
        }
        Collections.sort(ids);
        Collections.shuffle(ids, new Random(seed));
        List<Long> selected = new ArrayList<>(ids.subList(0, sampleSize(ids.size())));
        Collections.sort(selected);
        return List.copyOf(selected);
    }
}
