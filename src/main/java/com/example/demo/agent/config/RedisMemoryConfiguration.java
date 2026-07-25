package com.example.demo.agent.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * 仅在 {@code agent.memory.backend=redis} 时启用 Redis 自动配置，避免默认 H2 模式下强依赖本地 Redis。
 */
@Configuration
@ConditionalOnProperty(name = "agent.memory.backend", havingValue = "redis")
@Import(DataRedisAutoConfiguration.class)
public class RedisMemoryConfiguration {}
