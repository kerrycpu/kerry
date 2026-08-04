package com.example.demo.ilink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.wechat.ilink.sdk.core.context.ContextKey;
import com.github.wechat.ilink.sdk.core.context.ConversationContext;
import com.github.wechat.ilink.sdk.core.context.ResumeContext;
import com.github.wechat.ilink.sdk.core.login.LoginContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * iLink 登录会话持久化：扫码成功后保存 {@link ResumeContext}，重启时在 TTL 内免扫码恢复。
 */
@Slf4j
@Component
public class IlinkSessionStore {

    private final Path sessionFile;
    private final Duration sessionTtl;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public IlinkSessionStore(
            @Value("${ilink.session.file:${user.dir}/data/ilink-session.json}") String sessionFile,
            @Value("${ilink.session.ttl:24h}") Duration sessionTtl) {
        this.sessionFile = Path.of(sessionFile);
        this.sessionTtl = sessionTtl;
    }

    /**
     * 加载未过期的会话快照并还原为 SDK {@link ResumeContext}。
     */
    public Optional<ResumeContext> loadResumeContext() {
        Optional<IlinkSessionSnapshot> snapshot = loadSnapshot();
        if (snapshot.isEmpty()) {
            return Optional.empty();
        }
        IlinkSessionSnapshot data = snapshot.get();
        if (isExpired(data.savedAtEpochMs())) {
            log.info("iLink 会话已过期（savedAt={}，ttl={}），需重新扫码",
                    Instant.ofEpochMilli(data.savedAtEpochMs()), sessionTtl);
            clear();
            return Optional.empty();
        }
        if (data.botToken() == null || data.botToken().isBlank()) {
            clear();
            return Optional.empty();
        }
        LoginContext loginContext = new LoginContext(
                data.botToken(),
                data.userId(),
                data.botId(),
                data.baseUrl());
        ResumeContext.Builder builder = ResumeContext.builder(loginContext);
        if (data.updatesCursor() != null && !data.updatesCursor().isBlank()) {
            builder.updatesCursor(data.updatesCursor());
        }
        Map<String, ConversationContext> conversations = rebuildConversations(data.conversations());
        if (!conversations.isEmpty()) {
            builder.conversationContexts(conversations);
        }
        log.info("已加载 iLink 持久化会话，botId={}，剩余约 {} 小时有效",
                data.botId(), remainingHours(data.savedAtEpochMs()));
        return Optional.of(builder.build());
    }

    /**
     * 将当前 SDK 会话导出并写入磁盘。
     */
    public void save(ResumeContext resumeContext) {
        if (resumeContext == null || resumeContext.getLoginContext() == null) {
            return;
        }
        LoginContext login = resumeContext.getLoginContext();
        List<IlinkSessionSnapshot.ConversationEntry> conversations = resumeContext
                .getConversationContextMap()
                .values()
                .stream()
                .map(ctx -> new IlinkSessionSnapshot.ConversationEntry(
                        ctx.getKey().getBotId(),
                        ctx.getKey().getUserId(),
                        ctx.getLatestContextToken()))
                .toList();
        IlinkSessionSnapshot snapshot = new IlinkSessionSnapshot(
                login.getBotToken(),
                login.getUserId(),
                login.getBotId(),
                login.getBaseUrl(),
                resumeContext.getUpdatesCursor(),
                conversations,
                Instant.now().toEpochMilli());
        writeSnapshot(snapshot);
    }

    public void clear() {
        try {
            Files.deleteIfExists(sessionFile);
        } catch (IOException e) {
            log.warn("删除 iLink 会话文件失败: {}", e.getMessage());
        }
    }

    public Duration getSessionTtl() {
        return sessionTtl;
    }

    private Optional<IlinkSessionSnapshot> loadSnapshot() {
        if (!Files.isRegularFile(sessionFile)) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(sessionFile.toFile(), IlinkSessionSnapshot.class));
        } catch (IOException e) {
            log.warn("读取 iLink 会话文件失败，将重新扫码: {}", e.getMessage());
            clear();
            return Optional.empty();
        }
    }

    private void writeSnapshot(IlinkSessionSnapshot snapshot) {
        try {
            Files.createDirectories(sessionFile.getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(sessionFile.toFile(), snapshot);
        } catch (IOException e) {
            log.error("写入 iLink 会话文件失败: {}", e.getMessage(), e);
        }
    }

    private boolean isExpired(long savedAtEpochMs) {
        if (savedAtEpochMs <= 0) {
            return true;
        }
        return Instant.ofEpochMilli(savedAtEpochMs).plus(sessionTtl).isBefore(Instant.now());
    }

    private long remainingHours(long savedAtEpochMs) {
        if (savedAtEpochMs <= 0) {
            return 0;
        }
        Duration remaining = Duration.between(Instant.now(), Instant.ofEpochMilli(savedAtEpochMs).plus(sessionTtl));
        return Math.max(0, remaining.toHours());
    }

    private static Map<String, ConversationContext> rebuildConversations(
            List<IlinkSessionSnapshot.ConversationEntry> entries) {
        Map<String, ConversationContext> map = new LinkedHashMap<>();
        if (entries == null) {
            return map;
        }
        for (IlinkSessionSnapshot.ConversationEntry entry : entries) {
            if (entry.userId() == null || entry.userId().isBlank()) {
                continue;
            }
            ContextKey key = new ContextKey(entry.botId(), entry.userId());
            ConversationContext ctx = new ConversationContext(key);
            if (entry.contextToken() != null && !entry.contextToken().isBlank()) {
                ctx.setLatestContextToken(entry.contextToken());
            }
            map.put(entry.userId(), ctx);
        }
        return map;
    }
}
