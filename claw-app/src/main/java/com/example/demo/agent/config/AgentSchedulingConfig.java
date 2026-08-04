package com.example.demo.agent.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Clock;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Agent 模块调度与线程池配置。
 *
 * <p>提供系统时钟、图片超时任务调度器，以及消息异步处理的线程池 Bean。</p>
 */
@Configuration
@EnableScheduling
public class AgentSchedulingConfig {

    /**
     * 提供 UTC 系统时钟，供超时计算与 TTL 清理使用。
     *
     * @return 系统 UTC 时钟
     */
    @Bean
    public Clock systemClock() {
        return Clock.systemUTC();
    }

    /**
     * Agent 专用任务调度器，用于图片暂存超时等延迟任务。
     *
     * @param poolSize 线程池大小，默认 8
     * @return 命名为 {@code agentTaskScheduler} 的调度器
     */
    @Bean("agentTaskScheduler")
    public ThreadPoolTaskScheduler agentTaskScheduler(
            @Value("${agent.scheduler.pool-size:8}") int poolSize) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(poolSize);
        scheduler.setThreadNamePrefix("agent-scheduler-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(5);
        return scheduler;
    }

    /**
     * 消息处理异步线程池，供 iLink 消息分发等场景使用。
     *
     * @param coreThreads   核心线程数，默认 4
     * @param maxThreads    最大线程数，默认 16
     * @param queueCapacity 队列容量，默认 100
     * @return 命名为 {@code messageTaskExecutor} 的线程池
     */
    @Bean("messageTaskExecutor")
    public ThreadPoolTaskExecutor messageTaskExecutor(
            @Value("${agent.message.core-threads:4}") int coreThreads,
            @Value("${agent.message.max-threads:16}") int maxThreads,
            @Value("${agent.message.executor-queue-capacity:100}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(coreThreads);
        executor.setMaxPoolSize(maxThreads);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("message-worker-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        return executor;
    }

    /**
     * 图片 outbound 专用线程池（生图轮询、搜图下载），避免阻塞消息工作线程。
     *
     * @return 命名为 {@code imageGenTaskExecutor} 的线程池
     */
    @Bean("imageGenTaskExecutor")
    public ThreadPoolTaskExecutor imageGenTaskExecutor(
            @Value("${agent.image-gen.core-threads:2}") int coreThreads,
            @Value("${agent.image-gen.max-threads:4}") int maxThreads,
            @Value("${agent.image-gen.queue-capacity:16}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(coreThreads);
        executor.setMaxPoolSize(maxThreads);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("image-gen-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        return executor;
    }
}
