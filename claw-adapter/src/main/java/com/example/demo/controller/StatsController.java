package com.example.demo.controller;

import com.example.demo.agent.memory.h2.TraceStore;
import com.example.demo.desktop.DesktopBindService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 桌面仪表盘：Token 消耗 / 耗时 / 请求数聚合统计。
 */
@RestController
@RequestMapping("/api/desktop/stats")
public class StatsController {

    private final DesktopBindService bindService;
    private final TraceStore traceStore;

    public StatsController(DesktopBindService bindService, TraceStore traceStore) {
        this.bindService = bindService;
        this.traceStore = traceStore;
    }

    @GetMapping
    public ResponseEntity<?> stats(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(defaultValue = "today") String period) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        LocalDate start;
        LocalDate end = LocalDate.now();
        if ("week".equals(period)) {
            start = end.minusDays(6);
        } else {
            start = end;
        }

        TraceStore.StatsSummary summary = traceStore.statsByPeriod(userId.get(), start, end);
        return ResponseEntity.ok(summary);
    }

    @GetMapping("/recent")
    public ResponseEntity<?> recent(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(defaultValue = "30") int limit) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        List<TraceStore.TraceEntry> traces = traceStore.recentTraces(userId.get(), Math.min(limit, 100));
        return ResponseEntity.ok(Map.of("traces", traces));
    }

    private Optional<String> resolveUser(String authorization) {
        return extractBearerToken(authorization).flatMap(bindService::resolveToken);
    }

    private static Optional<String> extractBearerToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return Optional.empty();
        }
        String token = authorization.substring(7).trim();
        return token.isBlank() ? Optional.empty() : Optional.of(token);
    }
}
