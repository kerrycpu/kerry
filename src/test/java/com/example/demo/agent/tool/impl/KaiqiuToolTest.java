package com.example.demo.agent.tool.impl;

import com.example.demo.service.kaiqiu.KaiqiuOutcome;
import com.example.demo.service.kaiqiu.KaiqiuService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * KaiqiuTool 参数转发测试。
 */
class KaiqiuToolTest {

    private final KaiqiuService kaiqiuService = mock(KaiqiuService.class);
    private final KaiqiuTool tool = new KaiqiuTool(kaiqiuService);

    @Test
    void listAction_forwardsCityAndPage() {
        when(kaiqiuService.listMatches("武汉", 2))
                .thenReturn(KaiqiuOutcome.success("ok"));
        assertEquals("ok", tool.execute("""
                {"action":"list","city":"武汉","page":2}
                """));
        verify(kaiqiuService).listMatches("武汉", 2);
    }

    @Test
    void playerScoreAction_forwardsPlayerName() {
        when(kaiqiuService.getPlayerScore("张三"))
                .thenReturn(KaiqiuOutcome.success("score"));
        assertEquals("score", tool.execute("""
                {"action":"player_score","player_name":"张三"}
                """));
        verify(kaiqiuService).getPlayerScore("张三");
    }
}
