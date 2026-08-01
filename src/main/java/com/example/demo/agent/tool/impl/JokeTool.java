package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.service.joke.JokeOutcome;
import com.example.demo.service.joke.JokeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 笑话/段子 Tool。
 */
@Slf4j
@Component
public class JokeTool implements Tool {

    private final JokeService jokeService;

    public JokeTool(JokeService jokeService) {
        this.jokeService = jokeService;
    }

    @Override
    public String name() {
        return "joke";
    }

    @Override
    public String description() {
        return "随机笑话/段子/土味情话，逗用户开心。无需参数。";
    }

    @Override
    public Map<String, Object> parameters() {
        return null; // 无需参数
    }

    @Override
    public String execute(String input) {
        log.info("JokeTool: 随机笑话");
        JokeOutcome outcome = jokeService.random();
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        return outcome.text();
    }
}
