package com.example.demo.controller;

import com.example.demo.agent.skill.Skill;
import com.example.demo.agent.skill.SkillRegistry;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolRegistry;
import com.example.demo.desktop.DesktopBindService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 桌面端能力总览：列出全部 Tool 与 Skill。
 */
@RestController
@RequestMapping("/api/desktop/capabilities")
public class CapabilityController {

    private final DesktopBindService bindService;
    private final ToolRegistry toolRegistry;
    private final SkillRegistry skillRegistry;

    public CapabilityController(DesktopBindService bindService,
                                ToolRegistry toolRegistry,
                                SkillRegistry skillRegistry) {
        this.bindService = bindService;
        this.toolRegistry = toolRegistry;
        this.skillRegistry = skillRegistry;
    }

    @GetMapping
    public ResponseEntity<?> list(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        // 收集所有 Tool（取 supports=true 展示其是否活跃）
        List<Map<String, Object>> tools = toolRegistry.buildOpenAiTools(userId.get(), null).stream()
                .map(t -> {
                    Map<String, Object> fn = (Map<String, Object>) t.get("function");
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("name", fn.get("name"));
                    entry.put("description", fn.get("description"));
                    entry.put("hasParams", fn.get("parameters") != null);
                    return entry;
                })
                .toList();

        // 收集所有 Skill
        List<Map<String, Object>> skills = skillRegistry.all().stream()
                .map(s -> {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("name", s.name());
                    entry.put("description", s.description());
                    entry.put("keywords", s.triggerKeywords());
                    return entry;
                })
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tools", tools);
        result.put("skills", skills);
        return ResponseEntity.ok(result);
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
