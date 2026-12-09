package com.ca.report.it.config;

import java.time.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

/** Explicit isolated QA profile. Never changes the computer's clock or production time. */
@Configuration
@Profile("qc-acceptance")
@ConditionalOnProperty(name="qc.acceptance.enabled",havingValue="true")
public class QcAcceptanceConfiguration
{
    @Bean
    public QcAcceptanceClock qcAcceptanceClock(DataSource dataSource,
        @Value("${server.address:}") String address,
        @Value("${qc.workflow.v2.enabled:false}") boolean scheduled,
        @Value("${spring.quartz.auto-startup:true}") boolean quartz,
        @Value("${qc.acceptance.start-date:2026-03-05}") String initialDate)
    {
        var jdbc=new JdbcTemplate(dataSource);
        if(!java.util.Set.of("ca_report_verify_20261202_closeout_v2", "ca_report_verify_20261208_feedback").contains(jdbc.queryForObject("SELECT DATABASE()",String.class))
            || !java.util.Set.of("127.0.0.1","::1").contains(address) || scheduled || quartz)
            throw new IllegalStateException("人工验收时间仅可在指定测试库、回环地址、自动作业关闭时启用");
        return new QcAcceptanceClock(jdbc,LocalDate.parse(initialDate));
    }
}
