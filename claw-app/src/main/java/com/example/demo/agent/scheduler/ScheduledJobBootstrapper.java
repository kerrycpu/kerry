package com.example.demo.agent.scheduler;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 启动时从 DB 恢复所有启用的定时任务到 TaskScheduler。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "agent.memory.long-term.enabled", havingValue = "true")
public class ScheduledJobBootstrapper {

    private final ScheduledJobService service;

    public ScheduledJobBootstrapper(ScheduledJobService service) {
        this.service = service;
    }

    @PostConstruct
    public void restoreJobs() {
        try {
            service.restoreAll();
        } catch (Exception e) {
            log.warn("定时任务启动恢复失败（可能 PG 尚未就绪）: {}", e.getMessage());
        }
    }
}
