package com.example.demo.service.joke.impl;

import com.example.demo.service.joke.JokeOutcome;
import com.example.demo.service.joke.JokeService;
import com.example.demo.service.tian.TianApiClient;
import com.example.demo.service.tian.TianApiClient.TianApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * 天行数据笑话实现（saylove 接口 — 土味情话/段子）。
 */
@Slf4j
@Service
public class TianJokeService implements JokeService {

    private final TianApiClient apiClient;

    public TianJokeService(TianApiClient apiClient) {
        this.apiClient = apiClient;
    }

    @Override
    public JokeOutcome random() {
        log.info("笑话查询");

        try {
            JsonNode result = apiClient.call("saylove", Map.of());
            JsonNode newsList = result.path("newslist");
            if (!newsList.isArray() || newsList.isEmpty()) {
                return JokeOutcome.failure("暂无笑话");
            }
            String content = newsList.get(0).path("content").asText("");

            if (content.isBlank()) {
                return JokeOutcome.failure("暂无笑话");
            }

            return JokeOutcome.success("😂 " + content);
        } catch (TianApiException e) {
            log.warn("笑话查询失败: {}", e.getMessage());
            return JokeOutcome.failure(e.getMessage());
        } catch (Exception e) {
            log.warn("笑话查询异常: {}", e.getMessage());
            return JokeOutcome.failure("笑话查询暂时不可用：" + e.getMessage());
        }
    }
}
