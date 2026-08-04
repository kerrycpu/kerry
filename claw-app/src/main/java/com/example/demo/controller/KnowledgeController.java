package com.example.demo.controller;

import com.example.demo.agent.memory.MemoryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 知识库 REST API：文档上传、列表、删除。
 */
@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeController {

    private final MemoryService memoryService;

    public KnowledgeController(MemoryService memoryService) {
        this.memoryService = memoryService;
    }

    /**
     * 上传文档到知识库。
     *
     * @param file   文件（MultipartFile）
     * @param userId 用户 ID（可选，null = 全局知识库）
     * @return 入库 chunk 数量
     */
    @PostMapping("/upload")
    public ResponseEntity<Map<String, Object>> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "userId", required = false) String userId) throws IOException {

        String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unknown";
        int count = memoryService.ingestDocument(fileName, file.getBytes(), userId);

        if (count > 0) {
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "fileName", fileName,
                    "chunks", count,
                    "message", "文档已入库，共 " + count + " 个分块"));
        }
        return ResponseEntity.badRequest().body(Map.of(
                "success", false,
                "fileName", fileName,
                "message", "文档入库失败，请检查文件格式（支持 PDF/DOCX/TXT）"));
    }

    /**
     * 列出所有已上传文档。
     *
     * @return 文档摘要列表
     */
    @GetMapping("/docs")
    public ResponseEntity<List<Map<String, String>>> listDocs() {
        List<Map<String, String>> docs = memoryService.listKnowledgeDocs().stream()
                .map(d -> Map.of("docId", d.docId(), "docName", d.docName()))
                .toList();
        return ResponseEntity.ok(docs);
    }

    /**
     * 删除指定文档。
     *
     * @param docId 文档 ID
     * @return 操作结果
     */
    @DeleteMapping("/docs/{docId}")
    public ResponseEntity<Map<String, Object>> deleteDoc(@PathVariable String docId) {
        boolean ok = memoryService.deleteKnowledgeDoc(docId);
        return ok
                ? ResponseEntity.ok(Map.of("success", true, "docId", docId))
                : ResponseEntity.badRequest().body(Map.of("success", false, "docId", docId, "message", "删除失败"));
    }
}
