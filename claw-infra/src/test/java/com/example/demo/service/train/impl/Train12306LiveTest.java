package com.example.demo.service.train.impl;

import com.example.demo.service.train.StationRegistry;
import com.example.demo.service.train.TrainQueryOutcome;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 本地联调：需可访问 12306；默认跳过，加 {@code -Dtrain.live=true} 启用。
 */
class Train12306LiveTest {

    @Test
    void liveQueryBeijingSouthToShanghaiHongqiao() {
        Assumptions.assumeTrue(Boolean.getBoolean("train.live"), "加 -Dtrain.live=true 启用");

        Train12306DirectService service = new Train12306DirectService(
                new Train12306ApiClient(new ObjectMapper(), Duration.ofSeconds(5), Duration.ofSeconds(15)),
                new StationRegistry(Duration.ofSeconds(5), Duration.ofSeconds(15),
                        "https://kyfw.12306.cn/otn/resources/js/framework/station_name.js"),
                true);

        TrainQueryOutcome outcome = service.query(
                "北京南", "上海虹桥", "2026-07-30", "G", 3);

        assertTrue(outcome.ok(), outcome.errorMessage());
        assertTrue(outcome.text().contains("G"));
        System.out.println(outcome.text());
    }
}
