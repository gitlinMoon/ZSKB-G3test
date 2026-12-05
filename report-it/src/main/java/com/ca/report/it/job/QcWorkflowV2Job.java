package com.ca.report.it.job;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.ca.report.it.service.QcWorkflowService;
import com.ca.report.it.service.QcSamplingService;
import com.ca.report.it.service.QcYearService;
import com.ruoyi.common.exception.ServiceException;

/** Callable orchestration; no schedule or database job is silently enabled. */
@Component("qcWorkflowV2Job")
public class QcWorkflowV2Job
{
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(QcWorkflowV2Job.class);
    @Autowired private QcWorkflowService workflows;
    @Autowired private QcSamplingService sampling;
    @Autowired private QcYearService years;
    @Autowired private com.ca.report.it.service.QcScheduleService schedules;

    public Map<String,Integer> execute()
    {
        var result=new LinkedHashMap<String,Integer>();
        run(result,"reminders",()->schedules.remindReady(1000));
        run(result,"frozen",()->workflows.runReady(1000));
        run(result,"sampledCohorts",()->sampling.runReady(1000));
        run(result,"assigned",()->sampling.assignPending());
        run(result,"sealedYears",()->years.trySealReady(100));
        LOG.info("V2 workflow execution results: {}",result);
        if(result.values().stream().anyMatch(value->value<0))throw new ServiceException("新流程部分作业失败，已继续处理其他阶段，请查看运行日志");
        return result;
    }

    private static void run(Map<String,Integer> result,String name,java.util.function.IntSupplier operation)
    {
        try{result.put(name,operation.getAsInt());}
        catch(RuntimeException e){result.put(name,-1);LOG.error("V2 workflow stage {} failed; independent stages continue",name,e);}
    }
}
