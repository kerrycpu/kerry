package com.example.demo.agent.memory.rag;

import com.example.demo.agent.memory.longterm.EmbeddingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class KnowledgeBaseServiceTest {

    private DocumentParserService documentParser;
    private EmbeddingService embeddingService;
    private KnowledgeRepository knowledgeRepository;
    private KnowledgeBaseService knowledgeBaseService;

    @BeforeEach
    void setUp() {
        documentParser = mock(DocumentParserService.class);
        embeddingService = EmbeddingService.forTests(768);
        knowledgeRepository = mock(KnowledgeRepository.class);
        knowledgeBaseService = new KnowledgeBaseService(
                documentParser, embeddingService, knowledgeRepository, 8);
    }

    @Test
    void ingestDocumentSuccess() {
        when(documentParser.parseAndChunk(eq("test.txt"), any()))
                .thenReturn(List.of("chunk1", "chunk2", "chunk3"));

        int count = knowledgeBaseService.ingest("test.txt", "content".getBytes(), "user1");

        assertEquals(3, count);
        verify(knowledgeRepository).batchInsert(any());
    }

    @Test
    void ingestDocumentNoChunks() {
        when(documentParser.parseAndChunk(eq("bad.pdf"), any()))
                .thenReturn(List.of());

        int count = knowledgeBaseService.ingest("bad.pdf", new byte[0], "user1");

        assertEquals(0, count);
        verify(knowledgeRepository, never()).batchInsert(any());
    }

    @Test
    void retrieveEmptyQuery() {
        String result = knowledgeBaseService.retrieve("user1", "");
        assertTrue(result.isEmpty());
    }

    @Test
    void retrieveNullQuery() {
        String result = knowledgeBaseService.retrieve("user1", null);
        assertTrue(result.isEmpty());
    }

    @Test
    void deleteDocument() {
        when(knowledgeRepository.deleteByDocId("doc-1")).thenReturn(true);

        boolean ok = knowledgeBaseService.delete("doc-1");

        assertTrue(ok);
        verify(knowledgeRepository).deleteByDocId("doc-1");
    }

    @Test
    void listDocs() {
        when(knowledgeRepository.listDocs()).thenReturn(List.of(
                new KnowledgeRepository.DocInfo("doc-1", "test.txt")));

        List<KnowledgeRepository.DocInfo> docs = knowledgeBaseService.listDocs();

        assertEquals(1, docs.size());
        assertEquals("test.txt", docs.get(0).docName());
    }
}
