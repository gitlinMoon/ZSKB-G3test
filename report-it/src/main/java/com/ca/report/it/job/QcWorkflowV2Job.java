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
    @Autowired private com.ca.report.it.mapper.QcChannelPlanMapper channels;
    @Autowired private com.ca.report.it.service.QcBfService bf;
    @Autowired private com.ca.report.it.service.QcCorrectiveService corrective;

    public Map<String,Integer> execute()
    {
        var result=new LinkedHashMap<String,Integer>();
        run(result,"mailApplied",()->{
            if(channels.countMailBindings()==0)return 0;
            int totalApplied=0;
            for(int round=0;round<5;round++)
            {
                var scan=bf.scanInbox(2000);
                if(!Boolean.TRUE.equals(scan.get("success")))throw new ServiceException("邮箱读取失败，BF保持未冻结，请核查邮箱状态");
                totalApplied+=((Number)scan.get("applied")).intValue();
                if(Boolean.TRUE.equals(scan.get("complete")))break;
            }
            return totalApplied;
        });
        run(result,"reminders",()->schedules.remindReady(1000));
        run(result,"frozen",()->workflows.runReady(1000));
        run(result,"sampledCohorts",()->sampling.runReady(1000));
        run(result,"assigned",()->sampling.assignPending());
        run(result,"correctiveSources",()->{
            var response=corrective.runReady(1000);
            if(response.getOrDefault("failed",0)>0)throw new ServiceException("部分整改来源未处理完成，年度不封分");
            return response.getOrDefault("sourcesProcessed",0)+response.getOrDefault("deferredIssued",0)+response.getOrDefault("tasksRecovered",0);
        });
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
