package com.example.demo.controller;

import com.example.demo.agent.memory.longterm.LongTermMemoryRepository;
import com.example.demo.agent.memory.longterm.LongTermMemoryRepository.MemoryEntry;
import com.example.demo.desktop.DesktopBindService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 桌面长期记忆管理：查看、搜索、删除。
 */
@RestController
@RequestMapping("/api/desktop/memory")
public class MemoryManageController {

    private final DesktopBindService bindService;
    private final LongTermMemoryRepository memoryRepo;

    public MemoryManageController(DesktopBindService bindService, LongTermMemoryRepository memoryRepo) {
        this.bindService = bindService;
        this.memoryRepo = memoryRepo;
    }

    /**
     * 分页列出当前用户记忆（可选按 type 过滤）。
     */
    @GetMapping
    public ResponseEntity<?> list(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String type) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        List<MemoryEntry> all = memoryRepo.listByUser(userId.get(), 0, Integer.MAX_VALUE);
        // 按类型过滤
        List<MemoryEntry> filtered = type != null
                ? all.stream().filter(e -> type.equals(e.type())).toList()
                : all;
        int total = filtered.size();
        int from = Math.min(offset, total);
        int to = Math.min(offset + limit, total);
        List<MemoryEntry> page = filtered.subList(from, to);
        return ResponseEntity.ok(Map.of("entries", page, "total", total));
    }

    /** 修改记忆事实文本。 */
    @PutMapping("/{id}")
    public ResponseEntity<?> update(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable long id,
            @RequestBody Map<String, String> body) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        String fact = body.get("fact");
        if (fact == null || fact.isBlank()) return ResponseEntity.badRequest().body(Map.of("error", "fact 不能为空"));
        boolean ok = memoryRepo.updateById(userId.get(), id, fact);
        return ok ? ResponseEntity.ok(Map.of("updated", true))
                : ResponseEntity.notFound().build();
    }

    /** 删除指定记忆条目。 */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable long id) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        boolean deleted = memoryRepo.deleteById(userId.get(), id);
        return deleted ? ResponseEntity.ok(Map.of("deleted", true))
                : ResponseEntity.notFound().build();
    }

    /**
     * 按类型清空记忆。
     */
    @DeleteMapping
    public ResponseEntity<?> clearByType(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(defaultValue = "all") String type) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        int deleted;
        if ("all".equals(type)) {
            deleted = memoryRepo.deleteByUserId(userId.get());
        } else {
            deleted = memoryRepo.deleteByUserIdAndType(userId.get(), type);
        }
        return ResponseEntity.ok(Map.of("deleted", deleted));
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
