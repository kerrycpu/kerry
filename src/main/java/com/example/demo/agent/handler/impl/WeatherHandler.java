package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.weather.WeatherService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Order(4)
@Slf4j
@Component
@RequiredArgsConstructor
public class WeatherHandler implements MessageHandler {

    private final WeatherService weatherService;

    @Override
    public boolean matches(String text) {
        return text.startsWith("天气") || text.toLowerCase().startsWith("weather");
    }

    @Override
    public void handle(AgentContext ctx) throws IOException {
        String[] parts = ctx.getContent().split("[\\s　]", 2);
        String city = parts.length > 1 ? parts[1] : "";

        String result = weatherService.getWeather(city);
        ctx.reply(result);
        log.info("查询天气: {} → {}", city, result);
    }

}
