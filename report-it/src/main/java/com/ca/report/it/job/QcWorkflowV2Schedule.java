package com.ca.report.it.job;

import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Explicit opt-in for the candidate runtime; independent from legacy Quartz jobs. */
@Configuration(proxyBeanMethods=false)
@EnableScheduling
@ConditionalOnProperty(name="qc.workflow.v2.enabled",havingValue="true")
public class QcWorkflowV2Schedule
{
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(QcWorkflowV2Schedule.class);
    private final AtomicBoolean running=new AtomicBoolean();
    @Autowired private QcWorkflowV2Job worker;

    @Scheduled(fixedDelayString="${qc.workflow.v2.delay-ms:60000}",initialDelayString="${qc.workflow.v2.initial-delay-ms:30000}")
    public void execute()
    {
        if(!running.compareAndSet(false,true))return;
        try{worker.execute();}
        catch(RuntimeException e){LOG.error("V2 automatic workflow execution failed; incomplete work will retry",e);}
        finally{running.set(false);}
    }
}
