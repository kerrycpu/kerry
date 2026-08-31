package com.example.demo.desktop;

import com.example.demo.agent.AgentDispatcher;
import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.handler.support.FileFlowService;
import com.example.demo.agent.handler.support.ImageFlowService;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.pending.VoiceReplyOptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DesktopChatServiceTest {

    private static final String TOKEN = "desktop-token-hex";
    private static final String WECHAT_USER_ID = "wx-user-1";

    @Mock
    private AgentDispatcher agentDispatcher;
    @Mock
    private ContextMemory contextMemory;
    @Mock
    private ImageFlowService imageFlowService;
    @Mock
    private FileFlowService fileFlowService;
    @Mock
    private DesktopBindService desktopBindService;
    @Mock
    private DesktopOutboundFileStore outboundFileStore;

    @InjectMocks
    private DesktopChatService desktopChatService;

    @BeforeEach
    void stubValidToken() {
        lenient().when(desktopBindService.resolveToken(TOKEN)).thenReturn(Optional.of(WECHAT_USER_ID));
    }

    @Test
    void streamChat_writesStatusAndDelegates() throws Exception {
        doAnswer(inv -> {
            ReplySender sender = inv.getArgument(2);
            sender.sendText(WECHAT_USER_ID, "你好");
            return null;
        }).when(agentDispatcher).dispatchText(eq(WECHAT_USER_ID), eq("你好"), any(ReplySender.class));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(req("s1", "你好"), out);
        String body = out.toString(StandardCharsets.UTF_8);

        assertTrue(body.contains("\"type\":\"status\""));
        assertTrue(body.contains("\"type\":\"delta\""));
        assertTrue(body.contains("\"type\":\"done\""));
        verify(agentDispatcher).dispatchText(eq(WECHAT_USER_ID), eq("你好"), any(ReplySender.class));
        verify(contextMemory, never()).setVoiceReplyOptions(anyString(), any());
    }

    @Test
    void streamChat_usesWechatUserId_notDesktopSessionPrefix() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(req("s1", "你好"), out);

        verify(agentDispatcher).dispatchText(eq(WECHAT_USER_ID), eq("你好"), any(ReplySender.class));
        verify(agentDispatcher, never()).dispatchText(startsWith("desktop:"), anyString(), any());
    }

    @Test
    void streamChat_missingToken_rejectsWithBindHint() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "你好", null, null, null, null, null), out);

        String body = out.toString(StandardCharsets.UTF_8);
        assertTrue(body.contains("\"type\":\"error\""));
        assertTrue(body.contains("请先扫码绑定微信"));
        verify(agentDispatcher, never()).dispatchText(anyString(), anyString(), any());
        verify(desktopBindService, never()).resolveToken(anyString());
    }

    @Test
    void streamChat_invalidToken_rejectsWithBindHint() throws Exception {
        when(desktopBindService.resolveToken("bad-token")).thenReturn(Optional.empty());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "你好", null, null, null, null, "bad-token"), out);

        String body = out.toString(StandardCharsets.UTF_8);
        assertTrue(body.contains("\"type\":\"error\""));
        assertTrue(body.contains("请先扫码绑定微信"));
        verify(agentDispatcher, never()).dispatchText(anyString(), anyString(), any());
    }

    @Test
    void streamChat_voiceOrigin_setsVoiceReplyOptions() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "你好", true, null, null, null, TOKEN), out);

        verify(contextMemory).setVoiceReplyOptions(eq(WECHAT_USER_ID), any(VoiceReplyOptions.class));
        verify(agentDispatcher).dispatchText(eq(WECHAT_USER_ID), eq("你好"), any(ReplySender.class));
    }

    @Test
    void streamChat_rejectsEmptyMessage() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(req("s1", "  "), out);
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("\"type\":\"error\""));
        verify(agentDispatcher, never()).dispatchText(anyString(), anyString(), any());
    }

    @Test
    void streamChat_imageOnly_analyzesAndDispatchesCombinedPrompt() throws Exception {
        when(imageFlowService.analyzeImage(any())).thenReturn("一只橘猫趴在键盘上");
        when(imageFlowService.buildCombinedPrompt("一只橘猫趴在键盘上", "请描述这张图片"))
                .thenReturn("用户发送了一张图片，视觉描述：\n一只橘猫趴在键盘上\n\n用户问题：请描述这张图片");

        String b64 = Base64.getEncoder().encodeToString(new byte[]{1, 2, 3});
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "", null, b64, null, null, TOKEN), out);

        String body = out.toString(StandardCharsets.UTF_8);
        assertFalse(body.contains("\"type\":\"error\""));
        assertTrue(body.contains("正在分析图片"));
        verify(imageFlowService).cacheLastImageBytes(eq(WECHAT_USER_ID),
                argThat(bytes -> bytes != null && bytes.length == 3));
        verify(agentDispatcher).dispatchText(eq(WECHAT_USER_ID),
                contains("视觉描述"), any(ReplySender.class));
    }

    @Test
    void streamChat_imageWithText_combinesUserQuestion() throws Exception {
        when(imageFlowService.analyzeImage(any())).thenReturn("截图含报错信息");
        when(imageFlowService.buildCombinedPrompt("截图含报错信息", "这是什么错误"))
                .thenReturn("用户发送了一张图片，视觉描述：\n截图含报错信息\n\n用户问题：这是什么错误");

        String b64 = Base64.getEncoder().encodeToString(new byte[]{9, 9});
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "这是什么错误", null, b64, null, null, TOKEN), out);

        verify(agentDispatcher).dispatchText(eq(WECHAT_USER_ID),
                contains("用户问题：这是什么错误"), any(ReplySender.class));
    }

    @Test
    void streamChat_invalidBase64_rejects() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "", null, "!!!not-base64!!!", null, null, TOKEN), out);

        assertTrue(out.toString(StandardCharsets.UTF_8).contains("base64"));
        verify(agentDispatcher, never()).dispatchText(anyString(), any(), any());
    }

    @Test
    void streamChat_file_savesPendingAndBuildsFilePrompt() throws Exception {
        when(fileFlowService.buildFilePrompt("笔记.md", "请总结这个文件的内容"))
                .thenReturn("用户发送了一个文件（笔记.md）。你可以调用 file_read 工具来读取文件内容。"
                        + "\n用户附带文字：请总结这个文件的内容");

        String b64 = Base64.getEncoder().encodeToString("# hello".getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "", null, null, "笔记.md", b64, TOKEN), out);

        String body = out.toString(StandardCharsets.UTF_8);
        assertFalse(body.contains("\"type\":\"error\""));
        verify(contextMemory).savePendingFile(eq(WECHAT_USER_ID), any(byte[].class), eq("笔记.md"));
        verify(agentDispatcher).dispatchText(eq(WECHAT_USER_ID),
                contains("file_read"), any(ReplySender.class));
    }

    @Test
    void streamChat_fileWithText_usesUserQuestion() throws Exception {
        when(fileFlowService.buildFilePrompt("data.csv", "哪一行销售额最高"))
                .thenReturn("用户发送了一个文件（data.csv）。…用户附带文字：哪一行销售额最高");

        String b64 = Base64.getEncoder().encodeToString("a,b".getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "哪一行销售额最高", null, null, "data.csv", b64, TOKEN), out);

        verify(fileFlowService).buildFilePrompt("data.csv", "哪一行销售额最高");
        verify(agentDispatcher).dispatchText(eq(WECHAT_USER_ID),
                contains("哪一行销售额最高"), any(ReplySender.class));
    }

    @Test
    void streamChat_unsupportedFileType_rejects() throws Exception {
        String b64 = Base64.getEncoder().encodeToString(new byte[]{1});
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "", null, null, "程序.exe", b64, TOKEN), out);

        assertTrue(out.toString(StandardCharsets.UTF_8).contains("暂不支持该格式"));
        verify(agentDispatcher, never()).dispatchText(anyString(), any(), any());
        verify(contextMemory, never()).savePendingFile(anyString(), any(), anyString());
    }

    @Test
    void streamChat_imageAndFile_savesBothAndDispatchesOnce() throws Exception {
        when(imageFlowService.analyzeImage(any())).thenReturn("证件照");
        when(imageFlowService.buildCombinedPrompt(eq("证件照"), anyString()))
                .thenReturn("用户发送了一张图片，视觉描述：\n证件照\n\n用户问题：请根据这份文件生成一页简历");
        when(fileFlowService.buildFilePrompt(eq("柯政简历.pdf"), anyString()))
                .thenReturn("用户发送了一个文件（柯政简历.pdf）。");

        String img = Base64.getEncoder().encodeToString(new byte[]{1, 2, 3});
        String pdf = Base64.getEncoder().encodeToString(new byte[]{9, 8, 7});
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "", null, img, "柯政简历.pdf", pdf, TOKEN), out);

        assertFalse(out.toString(StandardCharsets.UTF_8).contains("\"type\":\"error\""));
        verify(contextMemory).savePendingFile(eq(WECHAT_USER_ID),
                argThat(b -> b != null && b.length == 3 && b[0] == 9), eq("柯政简历.pdf"));
        verify(imageFlowService).cacheLastImageBytes(eq(WECHAT_USER_ID),
                argThat(bytes -> bytes != null && bytes.length == 3 && bytes[0] == 1));
        verify(agentDispatcher, times(1)).dispatchText(eq(WECHAT_USER_ID),
                contains("柯政简历.pdf"), any(ReplySender.class));
        verify(fileFlowService).buildFilePrompt(eq("柯政简历.pdf"),
                eq(DesktopChatService.DEFAULT_RESUME_PDF_AND_PHOTO_QUESTION));
    }

    @Test
    void streamChat_imageAndFileWithText_keepsUserQuestion() throws Exception {
        when(imageFlowService.analyzeImage(any())).thenReturn("证件照");
        when(imageFlowService.buildCombinedPrompt("证件照", "帮我做一页简历"))
                .thenReturn("用户发送了一张图片…用户问题：帮我做一页简历");
        when(fileFlowService.buildFilePrompt("old.pdf", "帮我做一页简历"))
                .thenReturn("用户发送了一个文件（old.pdf）。…帮我做一页简历");

        String img = Base64.getEncoder().encodeToString(new byte[]{1});
        String pdf = Base64.getEncoder().encodeToString(new byte[]{2});
        desktopChatService.streamChat(
                new DesktopChatRequest("s1", "帮我做一页简历", null, img, "old.pdf", pdf, TOKEN),
                new ByteArrayOutputStream());

        verify(fileFlowService).buildFilePrompt("old.pdf", "帮我做一页简历");
        verify(agentDispatcher, times(1)).dispatchText(anyString(), anyString(), any());
    }

    private static DesktopChatRequest req(String sessionId, String message) {
        return new DesktopChatRequest(sessionId, message, null, null, null, null, TOKEN);
    }
}
