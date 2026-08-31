package com.example.demo.agent.skill.resume;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.service.resume.ResumeContent;
import com.example.demo.service.resume.ResumeContentGuards;
import lombok.extern.slf4j.Slf4j;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.Channel;
import org.bsc.langgraph4j.state.Channels;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

/**
 * 一页简历 Workflow 图：ingest → extract → render → send。
 *
 * <p>节点只调用 {@link ResumeWorkflowExecutor} 已抽方法，不复制抽取/渲染逻辑。
 * 进入/退出仍由 Router 决定。</p>
 */
@Slf4j
@Component
public class ResumeWorkflowGraph {

    private static final String INGEST = "ingest";
    private static final String EXTRACT = "extract";
    private static final String RENDER = "render";
    private static final String SEND = "send";

    private final ResumeWorkflowExecutor executor;
    private final CompiledGraph<ResumeGraphState> compiled;
    private final ConcurrentHashMap<String, Turn> turns = new ConcurrentHashMap<>();

    /**
     * @param executor 简历编排器（节点委托）
     */
    public ResumeWorkflowGraph(ResumeWorkflowExecutor executor) {
        this.executor = executor;
        try {
            this.compiled = new StateGraph<>(ResumeGraphState.SCHEMA, ResumeGraphState::new)
                    .addNode(INGEST, node_async(this::ingest))
                    .addNode(EXTRACT, node_async(this::extract))
                    .addNode(RENDER, node_async(this::render))
                    .addNode(SEND, node_async(this::send))
                    .addEdge(START, INGEST)
                    .addConditionalEdges(INGEST, edge_async(this::afterIngest), Map.of(
                            EXTRACT, EXTRACT,
                            END, END))
                    .addConditionalEdges(EXTRACT, edge_async(this::afterExtract), Map.of(
                            RENDER, RENDER,
                            END, END))
                    .addEdge(RENDER, SEND)
                    .addEdge(SEND, END)
                    .compile();
        } catch (GraphStateException e) {
            throw new IllegalStateException("简历 Workflow 图编译失败", e);
        }
    }

    /**
     * 执行简历图。
     *
     * @param userId      用户 ID
     * @param userMessage 本轮文字
     * @param sender      回复通道
     * @throws IOException 发送失败
     */
    public void invoke(String userId, String userMessage, ReplySender sender) throws IOException {
        Turn turn = new Turn(userId, userMessage, sender);
        String turnId = UUID.randomUUID().toString();
        turns.put(turnId, turn);
        try {
            compiled.invoke(Map.of(
                    ResumeGraphState.TURN_ID, turnId,
                    ResumeGraphState.FAILED, false,
                    ResumeGraphState.SKIP, false));
        } catch (Exception e) {
            throw unwrap(e);
        } finally {
            turns.remove(turnId);
        }
    }

    private Turn turn(ResumeGraphState state) {
        Turn turn = turns.get(state.turnId());
        if (turn == null) {
            throw new IllegalStateException("简历图缺少本轮上下文");
        }
        return turn;
    }

    private Map<String, Object> ingest(ResumeGraphState state) {
        Turn turn = turn(state);
        try {
            ResumeWorkflowExecutor.ResumeIngest ingest = executor.ingest(
                    turn.userId, turn.userMessage, turn.sender);
            turn.ingest = ingest;
            return Map.of(ResumeGraphState.SKIP, ingest.alreadyEmitted());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String afterIngest(ResumeGraphState state) {
        if (Boolean.TRUE.equals(state.skip())) {
            return END;
        }
        Turn turn = turn(state);
        if (turn.ingest == null || turn.ingest.alreadyEmitted()) {
            return END;
        }
        return EXTRACT;
    }

    private Map<String, Object> extract(ResumeGraphState state) {
        Turn turn = turn(state);
        if (turn.ingest == null || turn.ingest.alreadyEmitted()) {
            return Map.of(ResumeGraphState.SKIP, true);
        }
        Optional<ResumeContent> extracted = executor.extractStage(
                turn.ingest.rawText(), turn.userMessage, turn.ingest.pageImage());
        if (extracted.isEmpty()) {
            try {
                executor.replyExtractFailure(turn.userId, turn.sender, turn.ingest.hasDraft());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return Map.of(ResumeGraphState.FAILED, true);
        }
        turn.content = ResumeContentGuards.apply(extracted.get(), turn.userMessage);
        return Map.of(ResumeGraphState.FAILED, false);
    }

    private String afterExtract(ResumeGraphState state) {
        if (Boolean.TRUE.equals(state.failed()) || Boolean.TRUE.equals(state.skip())) {
            return END;
        }
        return RENDER;
    }

    private Map<String, Object> render(ResumeGraphState state) {
        Turn turn = turn(state);
        if (turn.content == null || turn.ingest == null) {
            return Map.of();
        }
        try {
            executor.renderAndSend(
                    turn.userId, turn.sender, turn.content, turn.ingest.photo(), turn.ingest.pendingName());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.of();
    }

    private Map<String, Object> send(ResumeGraphState state) {
        return Map.of();
    }

    private static IOException unwrap(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof IOException io) {
                return io;
            }
            if (current instanceof UncheckedIOException unchecked) {
                return unchecked.getCause();
            }
            if (current instanceof CompletionException && current.getCause() != null) {
                current = current.getCause();
                continue;
            }
            if (current.getCause() == null || current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return new IOException(error);
    }

    /**
     * 简历图状态：失败或已外发则跳过渲染。
     */
    public static class ResumeGraphState extends AgentState {

        static final String TURN_ID = "turnId";
        static final String FAILED = "failed";
        static final String SKIP = "skipRemaining";

        /**
         * 通道定义。
         */
        public static final Map<String, Channel<?>> SCHEMA = Map.of(
                TURN_ID, Channels.base(() -> ""),
                FAILED, Channels.base(() -> Boolean.FALSE),
                SKIP, Channels.base(() -> Boolean.FALSE));

        /**
         * @param initData 初始状态
         */
        public ResumeGraphState(Map<String, Object> initData) {
            super(initData);
        }

        String turnId() {
            return this.<String>value(TURN_ID).orElse("");
        }

        boolean failed() {
            return Boolean.TRUE.equals(this.<Boolean>value(FAILED).orElse(false));
        }

        boolean skip() {
            return Boolean.TRUE.equals(this.<Boolean>value(SKIP).orElse(false));
        }
    }

    /**
     * 本轮请求上下文（可变，节点就地写入摄入结果与结构化内容）。
     */
    static final class Turn {
        private final String userId;
        private final String userMessage;
        private final ReplySender sender;
        private ResumeWorkflowExecutor.ResumeIngest ingest;
        private ResumeContent content;

        private Turn(String userId, String userMessage, ReplySender sender) {
            this.userId = userId;
            this.userMessage = userMessage;
            this.sender = sender;
        }
    }
}
