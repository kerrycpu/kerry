package com.example.demo.controller;

import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.memory.rag.KnowledgeRepository;
import com.example.demo.desktop.DesktopBindService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 桌面知识库：文档上传、列表、删除。
 */
@RestController
@RequestMapping("/api/desktop/knowledge")
public class KnowledgeManageController {

    private final DesktopBindService bindService;
    private final MemoryService memoryService;

    public KnowledgeManageController(DesktopBindService bindService, MemoryService memoryService) {
        this.bindService = bindService;
        this.memoryService = memoryService;
    }

    @GetMapping("/docs")
    public ResponseEntity<?> listDocs(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        List<KnowledgeRepository.DocInfo> docs = memoryService.listKnowledgeDocs();
        var list = docs.stream()
                .map(d -> Map.of("docId", d.docId(), "docName", d.docName()))
                .toList();
        return ResponseEntity.ok(Map.of("docs", list));
    }

    @PostMapping("/upload")
    public ResponseEntity<?> upload(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam("file") MultipartFile file) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        try {
            String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unknown";
            int count = memoryService.ingestDocument(fileName, file.getBytes(), userId.get());
            return ResponseEntity.ok(Map.of("success", true, "fileName", fileName, "chunks", count));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @DeleteMapping("/docs/{docId}")
    public ResponseEntity<?> deleteDoc(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String docId) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        boolean ok = memoryService.deleteKnowledgeDoc(docId);
        return ok
                ? ResponseEntity.ok(Map.of("deleted", true))
                : ResponseEntity.notFound().build();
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
