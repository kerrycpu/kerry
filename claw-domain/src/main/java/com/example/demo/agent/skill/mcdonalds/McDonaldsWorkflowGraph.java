package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.McDonaldsRouteIntent;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.service.reply.ReplySender;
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
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

/**
 * 麦当劳 Workflow 图：按会话状态选绑定 / 点餐 / 确认 / 支付 / 查单节点。
 *
 * <p>节点只调用 {@link McDonaldsSkillExecutor} 已有入口，不复制 MCP。
 * 进入/退出仍由 Router 决定。查单节点仍走 {@code handleRouted}，以保留未绑定先引导绑定。</p>
 */
@Slf4j
@Component
public class McDonaldsWorkflowGraph {

    private static final String ROUTE = "route";
    private static final String BIND = "bind";
    private static final String ORDER = "order";
    private static final String CONFIRM = "confirm";
    private static final String PAY = "pay";
    private static final String INQUIRY = "inquiry";
    private static final String ACTIVE = "activeSession";

    private final McDonaldsSkillExecutor executor;
    private final McDonaldsSessionStore sessionStore;
    private final CompiledGraph<McDonaldsGraphState> compiled;
    private final ConcurrentHashMap<String, Turn> turns = new ConcurrentHashMap<>();

    /**
     * @param executor     麦当劳编排器（节点委托）
     * @param sessionStore 麦当劳会话，用于选边
     */
    public McDonaldsWorkflowGraph(McDonaldsSkillExecutor executor, McDonaldsSessionStore sessionStore) {
        this.executor = executor;
        this.sessionStore = sessionStore;
        try {
            this.compiled = new StateGraph<>(McDonaldsGraphState.SCHEMA, McDonaldsGraphState::new)
                    .addNode(ROUTE, node_async(state -> Map.of()))
                    .addNode(BIND, node_async(this::bind))
                    .addNode(ORDER, node_async(this::order))
                    .addNode(CONFIRM, node_async(this::confirm))
                    .addNode(PAY, node_async(this::pay))
                    .addNode(INQUIRY, node_async(this::inquiry))
                    .addNode(ACTIVE, node_async(this::activeSession))
                    .addEdge(START, ROUTE)
                    .addConditionalEdges(ROUTE, edge_async(this::select), Map.of(
                            BIND, BIND,
                            ORDER, ORDER,
                            CONFIRM, CONFIRM,
                            PAY, PAY,
                            INQUIRY, INQUIRY,
                            ACTIVE, ACTIVE,
                            END, END))
                    .addEdge(BIND, END)
                    .addEdge(ORDER, END)
                    .addEdge(CONFIRM, END)
                    .addEdge(PAY, END)
                    .addEdge(INQUIRY, END)
                    .addEdge(ACTIVE, END)
                    .compile();
        } catch (GraphStateException e) {
            throw new IllegalStateException("麦当劳 Workflow 图编译失败", e);
        }
    }

    /**
     * 执行麦当劳图。
     *
     * @param userId   用户 ID
     * @param text     本轮文字
     * @param sender   回复通道
     * @param decision 路由决策
     * @return true 表示已处理
     * @throws IOException 发送失败
     */
    public boolean invoke(String userId, String text, ReplySender sender, RouteDecision decision)
            throws IOException {
        Turn turn = new Turn(userId, text, sender, decision);
        String turnId = UUID.randomUUID().toString();
        turns.put(turnId, turn);
        try {
            compiled.invoke(Map.of(McDonaldsGraphState.TURN_ID, turnId));
            return turn.handled;
        } catch (Exception e) {
            throw unwrap(e);
        } finally {
            turns.remove(turnId);
        }
    }

    private Turn turn(McDonaldsGraphState state) {
        Turn turn = turns.get(state.turnId());
        if (turn == null) {
            throw new IllegalStateException("麦当劳图缺少本轮上下文");
        }
        return turn;
    }

    private String select(McDonaldsGraphState state) {
        Turn turn = turn(state);
        AgentRoute route = turn.decision == null ? null : turn.decision.route();
        if (route == AgentRoute.CONTINUE_MCDONALDS) {
            return switch (sessionState(turn.userId)) {
                case WAITING_BIND_PHONE, WAITING_BIND_OTP, WAITING_BIND_TOKEN -> BIND;
                case WAITING_SCENE, WAITING_ADDRESS, WAITING_STORE, WAITING_ITEMS -> ORDER;
                case WAITING_ORDER_CONFIRM -> CONFIRM;
                case WAITING_PAYMENT -> PAY;
                default -> ACTIVE;
            };
        }
        if (route == AgentRoute.MCDONALDS) {
            McDonaldsRouteIntent intent = turn.decision.mcdIntent();
            if (intent == McDonaldsRouteIntent.QUERY_ORDER) {
                return INQUIRY;
            }
            if (intent == McDonaldsRouteIntent.BIND_ACCOUNT) {
                return BIND;
            }
            return ORDER;
        }
        return END;
    }

    private Map<String, Object> bind(McDonaldsGraphState state) {
        return delegate(state);
    }

    private Map<String, Object> order(McDonaldsGraphState state) {
        return delegate(state);
    }

    private Map<String, Object> confirm(McDonaldsGraphState state) {
        return delegate(state);
    }

    private Map<String, Object> pay(McDonaldsGraphState state) {
        return delegate(state);
    }

    private Map<String, Object> inquiry(McDonaldsGraphState state) {
        return routed(state);
    }

    private Map<String, Object> activeSession(McDonaldsGraphState state) {
        return active(state);
    }

    private Map<String, Object> delegate(McDonaldsGraphState state) {
        Turn turn = turn(state);
        AgentRoute route = turn.decision == null ? null : turn.decision.route();
        if (route == AgentRoute.CONTINUE_MCDONALDS) {
            return active(state);
        }
        return routed(state);
    }

    private Map<String, Object> routed(McDonaldsGraphState state) {
        Turn turn = turn(state);
        try {
            turn.handled = executor.handleRouted(turn.userId, turn.text, turn.sender, turn.decision);
            return Map.of();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Map<String, Object> active(McDonaldsGraphState state) {
        Turn turn = turn(state);
        try {
            turn.handled = executor.handleActiveSession(turn.userId, turn.text, turn.sender);
            return Map.of();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private McDonaldsSession.State sessionState(String userId) {
        return sessionStore.get(userId)
                .map(McDonaldsSession::state)
                .orElse(McDonaldsSession.State.IDLE);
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
     * 麦当劳图状态：本轮上下文。
     */
    public static class McDonaldsGraphState extends AgentState {

        static final String TURN_ID = "turnId";

        /**
         * 通道定义。
         */
        public static final Map<String, Channel<?>> SCHEMA = Map.of(
                TURN_ID, Channels.base(() -> ""));

        /**
         * @param initData 初始状态
         */
        public McDonaldsGraphState(Map<String, Object> initData) {
            super(initData);
        }

        String turnId() {
            return this.<String>value(TURN_ID).orElse("");
        }
    }

    /**
     * 本轮请求上下文。
     */
    static final class Turn {
        private final String userId;
        private final String text;
        private final ReplySender sender;
        private final RouteDecision decision;
        private boolean handled;

        private Turn(String userId, String text, ReplySender sender, RouteDecision decision) {
            this.userId = userId;
            this.text = text;
            this.sender = sender;
            this.decision = decision;
        }
    }
}
