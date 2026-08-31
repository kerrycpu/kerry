package com.example.demo.agent.llm;

import com.example.demo.agent.llm.LlmClient.LlmResponse;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.output.TokenUsage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 用 LangChain4j ChatModel 实现一轮往返；流式失败时降级 {@link LlmClient#streamCall}。
 */
@Slf4j
@Component
public class LangChain4jChatRoundClient implements ChatRoundClient {

    private final UserChatModelFactory factory;
    private final ChatModel testChatModel;
    private final StreamingChatModel testStreamingModel;
    private final LangChain4jToolBridge toolBridge;
    private final LlmClient fallback;

    /**
     * Spring 生产构造：每次按用户构建 ChatModel。
     *
     * @param factory    按用户构建模型
     * @param toolBridge OpenAI tools → ToolSpecification
     * @param fallback   流式失败时的 SSE 降级
     */
    public LangChain4jChatRoundClient(
            UserChatModelFactory factory,
            LangChain4jToolBridge toolBridge,
            LlmClient fallback) {
        this(factory, null, null, toolBridge, fallback);
    }

    /**
     * 单测构造：注入 mock ChatModel，不打网。
     *
     * @param testChatModel      mock 非流式模型；可为 null
     * @param testStreamingModel mock 流式模型；可为 null
     * @param toolBridge         工具桥
     * @param fallback           降级客户端
     */
    LangChain4jChatRoundClient(
            ChatModel testChatModel,
            StreamingChatModel testStreamingModel,
            LangChain4jToolBridge toolBridge,
            LlmClient fallback) {
        this(null, testChatModel, testStreamingModel, toolBridge, fallback);
    }

    private LangChain4jChatRoundClient(
            UserChatModelFactory factory,
            ChatModel testChatModel,
            StreamingChatModel testStreamingModel,
            LangChain4jToolBridge toolBridge,
            LlmClient fallback) {
        this.factory = factory;
        this.testChatModel = testChatModel;
        this.testStreamingModel = testStreamingModel;
        this.toolBridge = toolBridge;
        this.fallback = fallback;
    }

    @Override
    public LlmResponse complete(String userId, String prompt, List<Map<String, Object>> tools) {
        ChatModel model = testChatModel != null ? testChatModel : factory.chatModel(userId, false);
        ChatResponse response = model.chat(buildRequest(prompt, tools));
        return toLlmResponse(response);
    }

    @Override
    public LlmResponse stream(
            String userId,
            String prompt,
            List<Map<String, Object>> tools,
            Consumer<String> onTextDelta,
            Consumer<String> onThinkingDelta) {
        try {
            StreamingChatModel model = testStreamingModel != null
                    ? testStreamingModel
                    : factory.streamingChatModel(userId, false);
            ChatRequest request = buildRequest(prompt, tools);
            CompletableFuture<ChatResponse> done = new CompletableFuture<>();
            model.chat(request, new StreamingChatResponseHandler() {
                @Override
                public void onPartialResponse(String token) {
                    if (onTextDelta != null && token != null && !token.isEmpty()) {
                        onTextDelta.accept(token);
                    }
                }

                @Override
                public void onPartialThinking(PartialThinking thinking) {
                    if (onThinkingDelta == null || thinking == null) {
                        return;
                    }
                    String text = thinking.text();
                    if (text != null && !text.isEmpty()) {
                        onThinkingDelta.accept(text);
                    }
                }

                @Override
                public void onCompleteResponse(ChatResponse completeResponse) {
                    done.complete(completeResponse);
                }

                @Override
                public void onError(Throwable error) {
                    done.completeExceptionally(error);
                }
            });
            return toLlmResponse(done.get(5, TimeUnit.MINUTES));
        } catch (Exception e) {
            log.warn("LangChain4j 流式失败，降级 LlmClient.streamCall: {}", e.getMessage());
            return fallback.streamCall(userId, prompt, null, tools, onTextDelta, onThinkingDelta);
        }
    }

    private ChatRequest buildRequest(String prompt, List<Map<String, Object>> tools) {
        ChatRequest.Builder builder = ChatRequest.builder()
                .messages(UserMessage.from(prompt == null ? "" : prompt));
        List<ToolSpecification> specs = toolBridge.fromOpenAiTools(tools);
        if (specs != null && !specs.isEmpty()) {
            builder.toolSpecifications(specs);
        }
        return builder.build();
    }

    private static LlmResponse toLlmResponse(ChatResponse response) {
        LlmResponse.TokenUsage usage = toUsage(response == null ? null : response.tokenUsage());
        if (response == null || response.aiMessage() == null) {
            return LlmResponse.text("", usage);
        }
        AiMessage ai = response.aiMessage();
        if (ai.hasToolExecutionRequests()) {
            List<LlmResponse.ToolCall> calls = new ArrayList<>();
            for (ToolExecutionRequest req : ai.toolExecutionRequests()) {
                calls.add(new LlmResponse.ToolCall(
                        req.id() == null ? "" : req.id(),
                        req.name(),
                        req.arguments() == null ? "{}" : req.arguments()));
            }
            return LlmResponse.toolCalls(calls, usage);
        }
        String text = ai.text();
        return LlmResponse.text(text == null ? "" : text, usage);
    }

    private static LlmResponse.TokenUsage toUsage(TokenUsage usage) {
        if (usage == null) {
            return null;
        }
        int prompt = usage.inputTokenCount() == null ? 0 : usage.inputTokenCount();
        int completion = usage.outputTokenCount() == null ? 0 : usage.outputTokenCount();
        int total = usage.totalTokenCount() == null ? 0 : usage.totalTokenCount();
        if (prompt == 0 && completion == 0 && total == 0) {
            return null;
        }
        return new LlmResponse.TokenUsage(prompt, completion, total);
    }
}
