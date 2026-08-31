package com.example.demo.agent.skill.resume;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.service.resume.ResumeContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 简历图：节点顺序委托 {@link ResumeWorkflowExecutor} 阶段方法。
 */
class ResumeWorkflowGraphTest {

    private ResumeWorkflowExecutor executor;
    private ReplySender sender;
    private ResumeWorkflowGraph graph;

    @BeforeEach
    void setUp() {
        executor = mock(ResumeWorkflowExecutor.class);
        sender = mock(ReplySender.class);
        graph = new ResumeWorkflowGraph(executor);
    }

    @Test
    void invoke_success_callsIngestExtractRenderInOrder() throws Exception {
        ResumeWorkflowExecutor.ResumeIngest ingest = new ResumeWorkflowExecutor.ResumeIngest(
                false, false, "原文", "old.pdf", null, null);
        ResumeContent content = sampleContent("张三");
        when(executor.ingest("u1", "做一页简历", sender)).thenReturn(ingest);
        when(executor.extractStage(eq("原文"), eq("做一页简历"), eq(null)))
                .thenReturn(Optional.of(content));

        graph.invoke("u1", "做一页简历", sender);

        InOrder order = inOrder(executor);
        order.verify(executor).ingest("u1", "做一页简历", sender);
        order.verify(executor).extractStage("原文", "做一页简历", null);
        order.verify(executor).renderAndSend(eq("u1"), eq(sender), any(), eq(null), eq("old.pdf"));
        verify(executor, never()).replyExtractFailure(any(), any(), anyBoolean());
    }

    @Test
    void invoke_extractEmpty_skipsRender() throws Exception {
        ResumeWorkflowExecutor.ResumeIngest ingest = new ResumeWorkflowExecutor.ResumeIngest(
                false, true, "草稿", null, null, null);
        when(executor.ingest("u1", "改技能", sender)).thenReturn(ingest);
        when(executor.extractStage("草稿", "改技能", null)).thenReturn(Optional.empty());

        graph.invoke("u1", "改技能", sender);

        verify(executor).replyExtractFailure("u1", sender, true);
        verify(executor, never()).renderAndSend(any(), any(), any(), any(), any());
    }

    @Test
    void invoke_alreadyEmitted_skipsExtractAndRender() throws Exception {
        when(executor.ingest("u1", "[图片]", sender)).thenReturn(ResumeWorkflowExecutor.ResumeIngest.emitted());

        graph.invoke("u1", "[图片]", sender);

        verify(executor, never()).extractStage(any(), any(), any());
        verify(executor, never()).renderAndSend(any(), any(), any(), any(), any());
        verify(executor, never()).replyExtractFailure(any(), any(), anyBoolean());
    }

    private static ResumeContent sampleContent(String name) {
        return new ResumeContent(
                new ResumeContent.Basics(name, "", "", "", "", "", "", "", "", ""),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of("Java"),
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }
}
