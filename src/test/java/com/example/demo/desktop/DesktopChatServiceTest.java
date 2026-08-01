package com.example.demo.desktop;

import com.example.demo.agent.AgentDispatcher;
import com.example.demo.agent.ReplySender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DesktopChatServiceTest {

    @Mock
    private AgentDispatcher agentDispatcher;

    @InjectMocks
    private DesktopChatService desktopChatService;

    @Test
    void streamChat_writesStatusAndDelegates() throws Exception {
        doAnswer(inv -> {
            ReplySender sender = inv.getArgument(2);
            sender.sendText("desktop:s1", "你好");
            return null;
        }).when(agentDispatcher).dispatchText(eq("desktop:s1"), eq("你好"), any(ReplySender.class));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(new DesktopChatRequest("s1", "你好"), out);
        String body = out.toString(StandardCharsets.UTF_8);

        assertTrue(body.contains("\"type\":\"status\""));
        assertTrue(body.contains("\"type\":\"delta\""));
        assertTrue(body.contains("\"type\":\"done\""));
        verify(agentDispatcher).dispatchText(eq("desktop:s1"), eq("你好"), any(ReplySender.class));
    }

    @Test
    void streamChat_rejectsEmptyMessage() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(new DesktopChatRequest("s1", "  "), out);
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("\"type\":\"error\""));
        verify(agentDispatcher, never()).dispatchText(anyString(), anyString(), any());
    }
}
