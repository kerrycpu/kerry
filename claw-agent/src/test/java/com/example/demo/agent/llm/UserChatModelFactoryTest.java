package com.example.demo.agent.llm;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@link UserChatModelFactory} 的 URL 规范化与按用户配置构建测试。
 */
class UserChatModelFactoryTest {

    @Test
    void stripsChatCompletionsSuffix() {
        assertEquals("https://api.deepseek.com/",
                UserChatModelFactory.toBaseUrl("https://api.deepseek.com/chat/completions"));
    }

    @Test
    void stripsTrailingSlashBeforeChatCompletions() {
        assertEquals("https://api.deepseek.com/",
                UserChatModelFactory.toBaseUrl("https://api.deepseek.com/chat/completions/"));
    }

    @Test
    void keepsV1Base() {
        assertEquals("https://api.deepseek.com/v1/",
                UserChatModelFactory.toBaseUrl("https://api.deepseek.com/v1"));
    }

    @Test
    void prefersUserUrlFromStore() {
        ModelConfigStore store = mock(ModelConfigStore.class);
        stubTextConfig(store);

        UserChatModelFactory factory = newFactory(store);

        assertEquals("https://example.test/v1/",
                UserChatModelFactory.toBaseUrl(
                        store.getOrDefault("u1", "text.api.url", "unused")));
        clearInvocations(store);

        ChatModel model = factory.chatModel("u1", false);
        assertNotNull(model);
        assertEquals("deepseek-chat", model.defaultRequestParameters().modelName());

        verifyTextLookups(store);
    }

    @Test
    void streamingChatModelHitsStore() {
        ModelConfigStore store = mock(ModelConfigStore.class);
        stubTextConfig(store);

        UserChatModelFactory factory = newFactory(store);
        StreamingChatModel model = factory.streamingChatModel("u1", false);
        assertNotNull(model);

        verifyTextLookups(store);
    }

    @Test
    void blankTextKeyThrows() {
        ModelConfigStore store = mock(ModelConfigStore.class);
        when(store.getOrDefault(eq("u1"), eq("text.api.key"), anyString())).thenReturn("");
        when(store.getOrDefault(eq("u1"), eq("text.api.url"), anyString()))
                .thenReturn("https://api.deepseek.com/chat/completions");
        when(store.getOrDefault(eq("u1"), eq("text.model"), anyString())).thenReturn("deepseek-chat");
        when(store.getOrDefault(eq("u1"), eq("text.enable-thinking"), eq(false))).thenReturn(false);

        UserChatModelFactory factory = new UserChatModelFactory(store,
                "", "https://api.deepseek.com/chat/completions", "deepseek-v4-flash", false,
                "sk-vis", "https://api.deepseek.com/chat/completions", "deepseek-chat", false);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> factory.chatModel("u1", false));
        assertEquals("未配置文本模型", ex.getMessage());
    }

    @Test
    void blankVisionKeyThrows() {
        ModelConfigStore store = mock(ModelConfigStore.class);
        when(store.getOrDefault(eq("u1"), eq("vision.api.key"), anyString())).thenReturn("");
        when(store.getOrDefault(eq("u1"), eq("vision.api.url"), anyString()))
                .thenReturn("https://api.deepseek.com/chat/completions");
        when(store.getOrDefault(eq("u1"), eq("vision.model"), anyString())).thenReturn("deepseek-chat");
        when(store.getOrDefault(eq("u1"), eq("vision.enable-thinking"), eq(false))).thenReturn(false);

        UserChatModelFactory factory = new UserChatModelFactory(store,
                "sk-default", "https://api.deepseek.com/chat/completions", "deepseek-v4-flash", false,
                "", "https://api.deepseek.com/chat/completions", "deepseek-chat", false);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> factory.chatModel("u1", true));
        assertEquals("未配置视觉模型", ex.getMessage());
    }

    @Test
    void nullUrlFallsBackToDefaultBase() {
        assertEquals("https://api.deepseek.com/", UserChatModelFactory.toBaseUrl(null));
        assertEquals("https://api.deepseek.com/", UserChatModelFactory.toBaseUrl("  "));
    }

    private static void stubTextConfig(ModelConfigStore store) {
        when(store.getOrDefault(eq("u1"), eq("text.api.url"), anyString()))
                .thenReturn("https://example.test/v1/chat/completions");
        when(store.getOrDefault(eq("u1"), eq("text.api.key"), anyString())).thenReturn("sk-test");
        when(store.getOrDefault(eq("u1"), eq("text.model"), anyString())).thenReturn("deepseek-chat");
        when(store.getOrDefault(eq("u1"), eq("text.enable-thinking"), eq(false))).thenReturn(true);
    }

    private static UserChatModelFactory newFactory(ModelConfigStore store) {
        return new UserChatModelFactory(store,
                "sk-default", "https://api.deepseek.com/chat/completions", "deepseek-v4-flash", false,
                "sk-vis", "https://api.deepseek.com/chat/completions", "deepseek-chat", false);
    }

    private static void verifyTextLookups(ModelConfigStore store) {
        verify(store).getOrDefault(eq("u1"), eq("text.api.url"), anyString());
        verify(store).getOrDefault(eq("u1"), eq("text.api.key"), anyString());
        verify(store).getOrDefault(eq("u1"), eq("text.model"), anyString());
        verify(store).getOrDefault(eq("u1"), eq("text.enable-thinking"), eq(false));
    }
}
