package com.example.demo.agent.memory.longterm;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.MemoryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * 用户说「记住」时，异步用 LLM 从对话中提取关键事实并写入长期记忆。
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "agent.memory.long-term.enabled", havingValue = "true")
public class LongTermMemoryExtractor {

    private final MemoryService memoryService;
    private final LlmClient llmClient;
    private final Executor executor;

    /**
     * @param memoryService 记忆门面
     * @param llmClient     LLM 客户端
     * @param executor      异步执行器
     */
    public LongTermMemoryExtractor(
            MemoryService memoryService,
            LlmClient llmClient,
            @Qualifier("messageTaskExecutor") Executor executor) {
        this.memoryService = memoryService;
        this.llmClient = llmClient;
        this.executor = executor;
    }

    /**
     * 异步提取并持久化长期记忆。
     *
     * @param userId      用户 ID
     * @param userMessage 用户本轮原话
     */
    public void extractAndRememberAsync(String userId, String userMessage) {
        executor.execute(() -> {
            try {
                extractAndRemember(userId, userMessage);
            } catch (Exception e) {
                log.error("长期记忆异步提取失败 userId={}: {}", userId, e.getMessage());
            }
        });
    }

    private void extractAndRemember(String userId, String userMessage) {
        String history = memoryService.buildHistory(userId);
        String prompt = """
                从以下对话中提取用户希望长期记住的关键事实（偏好、个人信息、习惯、禁忌等）。
                要求：
                - 每条事实单独一行
                - 不要编号、不要解释
                - 使用简洁中文陈述句
                - 若无有效事实，只输出 NONE

                用户本轮说：%s

                对话历史：
                %s
                """.formatted(userMessage, history.isBlank() ? "（无）" : history);

        LlmResponse response = llmClient.call(prompt);
        List<String> facts = parseFacts(response.content());
        if (facts.isEmpty()) {
            log.info("长期记忆提取：无有效事实 userId={}", userId);
            return;
        }
        for (String fact : facts) {
            memoryService.remember(userId, fact);
        }
        log.info("长期记忆提取完成 userId={} facts={}", userId, facts.size());
    }

    private static List<String> parseFacts(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        List<String> facts = new ArrayList<>();
        for (String line : content.split("\n")) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || "NONE".equalsIgnoreCase(trimmed)) {
                continue;
            }
            trimmed = trimmed.replaceFirst("^[-*\\d.)、\\s]+", "");
            if (!trimmed.isEmpty()) {
                facts.add(trimmed);
            }
        }
        return facts;
    }
}
