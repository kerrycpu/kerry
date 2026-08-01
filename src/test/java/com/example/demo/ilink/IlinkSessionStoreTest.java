package com.example.demo.ilink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.wechat.ilink.sdk.core.context.ContextKey;
import com.github.wechat.ilink.sdk.core.context.ConversationContext;
import com.github.wechat.ilink.sdk.core.context.ResumeContext;
import com.github.wechat.ilink.sdk.core.login.LoginContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IlinkSessionStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void saveAndLoad_roundTrip() {
        Path file = tempDir.resolve("session.json");
        IlinkSessionStore store = newStore(file, Duration.ofHours(24));

        LoginContext login = new LoginContext("bot-token", "owner-id", "bot-1", "https://ilink.example");
        ConversationContext conversation = new ConversationContext(new ContextKey("bot-1", "user@im.wechat"));
        conversation.setLatestContextToken("ctx-token");
        ResumeContext resume = ResumeContext.builder(login)
                .updatesCursor("cursor-1")
                .conversationContexts(Map.of("user@im.wechat", conversation))
                .build();

        store.save(resume);
        Optional<ResumeContext> loaded = store.loadResumeContext();

        assertTrue(loaded.isPresent());
        ResumeContext restored = loaded.get();
        assertEquals("bot-token", restored.getLoginContext().getBotToken());
        assertEquals("cursor-1", restored.getUpdatesCursor());
        assertEquals("ctx-token",
                restored.getConversationContextMap().get("user@im.wechat").getLatestContextToken());
    }

    @Test
    void load_expiredSessionIsCleared() throws Exception {
        Path file = tempDir.resolve("session.json");
        ObjectMapper mapper = new ObjectMapper();
        IlinkSessionSnapshot expired = new IlinkSessionSnapshot(
                "bot-token",
                "owner-id",
                "bot-1",
                "https://ilink.example",
                "cursor-1",
                List.of(),
                Instant.now().minus(Duration.ofHours(25)).toEpochMilli());
        mapper.writeValue(file.toFile(), expired);

        IlinkSessionStore store = newStore(file, Duration.ofHours(24));
        assertTrue(store.loadResumeContext().isEmpty());
        assertTrue(java.nio.file.Files.notExists(file));
    }

    private static IlinkSessionStore newStore(Path file, Duration ttl) {
        return new IlinkSessionStore(file.toString(), ttl);
    }
}
