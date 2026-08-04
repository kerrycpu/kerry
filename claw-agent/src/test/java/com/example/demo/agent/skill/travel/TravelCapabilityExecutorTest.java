package com.example.demo.agent.skill.travel;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.skill.TrainStationResolver;
import com.example.demo.agent.skill.WeatherCityResolver;
import com.example.demo.agent.tool.ToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * TravelCapabilityExecutor：仅车票时只调 train_ticket。
 */
class TravelCapabilityExecutorTest {

    private TravelTaskStore store;
    private ToolRegistry toolRegistry;
    private ReplySender sender;
    private TravelCapabilityExecutor executor;
    private TrainStationResolver trainStationResolver;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-03T07:00:00Z"), ZoneId.of("UTC"));
        store = new TravelTaskStore(clock, Duration.ofHours(2));
        toolRegistry = mock(ToolRegistry.class);
        sender = mock(ReplySender.class);
        trainStationResolver = mock(TrainStationResolver.class);
        when(trainStationResolver.resolveFromStation(anyString(), anyString())).thenAnswer(i -> i.getArgument(0));
        when(trainStationResolver.resolveToStation(anyString(), anyString())).thenAnswer(i -> i.getArgument(0));
        WeatherCityResolver weatherCityResolver = mock(WeatherCityResolver.class);
        when(weatherCityResolver.resolve(anyString(), anyString())).thenReturn("杭州");

        TravelCapabilityPlanner planner = new TravelCapabilityPlanner(mock(LlmClient.class),
                new tools.jackson.databind.ObjectMapper());
        executor = new TravelCapabilityExecutor(
                store, planner, toolRegistry, mock(LlmClient.class),
                trainStationResolver, weatherCityResolver, clock);
    }

    @Test
    void handle_ticketOnly_callsTrainTicketOnce() throws Exception {
        store.save("u1", TravelTaskContext.empty(1)
                .withSlot("destination", "北京", 1)
                .withSlot("date", "2026-10-01", 1)
                .withSlot("capabilities", "ticket", 1)
                .withSlot("pendingAsk", "origin", 1));
        when(toolRegistry.execute(eq("train_ticket"), eq("u1"), anyString()))
                .thenReturn("【杭州 → 北京 余票】\nG1 有票");

        assertTrue(executor.handle("u1", "杭州", sender));

        verify(toolRegistry, times(1)).execute(eq("train_ticket"), eq("u1"), contains("杭州"));
        verify(toolRegistry, never()).execute(eq("web_search"), anyString(), anyString());
        verify(sender).sendText(eq("u1"), contains("余票"));
    }

    @Test
    void handle_ticketFailure_surfacesError() throws Exception {
        store.save("u1", TravelTaskContext.empty(1)
                .withSlot("destination", "北京", 1)
                .withSlot("date", "2026-10-01", 1)
                .withSlot("capabilities", "ticket", 1)
                .withSlot("pendingAsk", "origin", 1));
        when(toolRegistry.execute(eq("train_ticket"), eq("u1"), anyString()))
                .thenReturn("错误：12306 余票接口暂时不可用，请稍后再试");

        assertTrue(executor.handle("u1", "杭州", sender));

        verify(sender).sendText(eq("u1"), contains("12306"));
        verify(sender, never()).sendText(eq("u1"), contains("暂未查到"));
    }
}
