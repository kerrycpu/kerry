package com.example.demo.agent.handler.support;

import com.example.demo.agent.llm.LlmService;
import com.example.demo.agent.llm.LlmService.ChatResult;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.file.FileExtractionService;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/**
 * 纯文件消息的暂存、超时自动总结与取消调度。
 */
@Slf4j
@Component
public class FileFlowService {

    private final ContextMemory contextMemory;
    private final FileExtractionService fileExtractor;
    private final LlmService llmService;
    private final TaskScheduler taskScheduler;
    private final Clock clock;
    private final Duration fileWait;
    private final Map<String, ScheduledFuture<?>> fileTimeouts = new ConcurrentHashMap<>();

    /**
     * @param contextMemory  文件暂存门面
     * @param fileExtractor  文件解析服务
     * @param llmService     LLM 编排（超时自动总结）
     * @param taskScheduler  超时任务调度器
     * @param clock          系统时钟
     * @param fileWait       纯文件消息等待追问时长
     */
    public FileFlowService(ContextMemory contextMemory,
                           FileExtractionService fileExtractor,
                           LlmService llmService,
                           @Qualifier("agentTaskScheduler") TaskScheduler taskScheduler,
                           Clock clock,
                           @Value("${agent.file.wait:PT15S}") Duration fileWait) {
        this.contextMemory = contextMemory;
        this.fileExtractor = fileExtractor;
        this.llmService = llmService;
        this.taskScheduler = taskScheduler;
        this.clock = clock;
        this.fileWait = fileWait;
    }

    /**
     * @return 纯文件消息等待追问时长
     */
    public Duration fileWait() {
        return fileWait;
    }

    /**
     * @param userMessage 用户文字
     * @return 是否为无附带问题的纯文件消息
     */
    public boolean isPureFileMessage(String userMessage) {
        return userMessage.isBlank() || "[文件消息]".equals(userMessage);
    }

    /**
     * 为纯文件消息安排超时自动总结。
     *
     * @param userId    用户 ID
     * @param client    iLink 客户端
     * @param fileName  文件名
     * @param fileBytes 文件字节
     */
    public void scheduleTimeout(String userId, ILinkClient client, String fileName, byte[] fileBytes) {
        cancelTimeout(userId);
        ScheduledFuture<?> future = taskScheduler.schedule(() -> {
            fileTimeouts.remove(userId);
            try {
                String text = fileExtractor.extract(fileName, fileBytes);
                String summaryPrompt = "用户发了一个文件（" + fileName + "），内容如下：\n"
                        + text + "\n\n请用自然语言总结这个文件的内容。";
                ChatResult result = llmService.chat(userId, summaryPrompt, summaryPrompt);
                String reply = result.success() ? result.content() : "AI 服务暂时不可用";
                client.sendText(userId, reply);
                contextMemory.clearPendingFile(userId);
            } catch (Exception e) {
                log.error("文件超时总结失败: {}", e.getMessage());
            }
        }, clock.instant().plus(fileWait));
        fileTimeouts.put(userId, future);
    }

    /**
     * 用户发来文字追问时取消超时任务。
     *
     * @param userId 用户 ID
     */
    public void cancelTimeout(String userId) {
        ScheduledFuture<?> future = fileTimeouts.remove(userId);
        if (future != null) {
            future.cancel(false);
        }
    }

    /**
     * 构建文件消息 LLM prompt 片段。
     *
     * @param fileName    文件名
     * @param userMessage 用户附带文字
     * @return prompt 内容
     */
    public String buildFilePrompt(String fileName, String userMessage) {
        StringBuilder sb = new StringBuilder("用户发送了一个文件（").append(fileName).append("）。");
        sb.append("你可以调用 file_read 工具来读取文件内容。");
        if (!userMessage.isBlank() && !"[文件消息]".equals(userMessage)) {
            sb.append("\n用户附带文字：").append(userMessage);
        }
        return sb.toString();
    }
}
