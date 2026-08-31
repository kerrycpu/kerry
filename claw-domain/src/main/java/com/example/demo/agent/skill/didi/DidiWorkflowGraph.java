package com.example.demo.agent.skill.didi;

import com.example.demo.agent.routing.AgentRoute;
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
 * 滴滴 Workflow 图：按会话状态选估价 / 选车 / 确认 / 进行中节点。
 *
 * <p>节点只调用 {@link DidiSkillExecutor} 已有入口，不复制 12306/HTTP。
 * 进入/退出仍由 Router 决定。</p>
 */
@Slf4j
@Component
public class DidiWorkflowGraph {

    private static final String ROUTE = "route";
    private static final String QUOTE = "quote";
    private static final String CHOOSE_CAR = "chooseCar";
    private static final String CONFIRM = "confirm";
    private static final String PLACE_ORDER = "placeOrder";
    private static final String ACTIVE = "activeSession";

    private final DidiSkillExecutor executor;
    private final DidiRideSessionStore sessionStore;
    private final CompiledGraph<DidiGraphState> compiled;
    private final ConcurrentHashMap<String, Turn> turns = new ConcurrentHashMap<>();

    /**
     * @param executor     滴滴编排器（节点委托）
     * @param sessionStore 滴滴会话，用于选边
     */
    public DidiWorkflowGraph(DidiSkillExecutor executor, DidiRideSessionStore sessionStore) {
        this.executor = executor;
        this.sessionStore = sessionStore;
        try {
            this.compiled = new StateGraph<>(DidiGraphState.SCHEMA, DidiGraphState::new)
                    .addNode(ROUTE, node_async(state -> Map.of()))
                    .addNode(QUOTE, node_async(this::quote))
                    .addNode(CHOOSE_CAR, node_async(this::chooseCar))
                    .addNode(CONFIRM, node_async(this::confirm))
                    .addNode(PLACE_ORDER, node_async(this::placeOrder))
                    .addNode(ACTIVE, node_async(this::activeSession))
                    .addEdge(START, ROUTE)
                    .addConditionalEdges(ROUTE, edge_async(this::select), Map.of(
                            QUOTE, QUOTE,
                            CHOOSE_CAR, CHOOSE_CAR,
                            CONFIRM, CONFIRM,
                            PLACE_ORDER, PLACE_ORDER,
                            ACTIVE, ACTIVE,
                            END, END))
                    .addEdge(QUOTE, END)
                    .addEdge(CHOOSE_CAR, END)
                    .addEdge(CONFIRM, END)
                    .addEdge(PLACE_ORDER, END)
                    .addEdge(ACTIVE, END)
                    .compile();
        } catch (GraphStateException e) {
            throw new IllegalStateException("滴滴 Workflow 图编译失败", e);
        }
    }

    /**
     * 执行滴滴图。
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
            compiled.invoke(Map.of(DidiGraphState.TURN_ID, turnId));
            return turn.handled;
        } catch (Exception e) {
            throw unwrap(e);
        } finally {
            turns.remove(turnId);
        }
    }

    private Turn turn(DidiGraphState state) {
        Turn turn = turns.get(state.turnId());
        if (turn == null) {
            throw new IllegalStateException("滴滴图缺少本轮上下文");
        }
        return turn;
    }

    private String select(DidiGraphState state) {
        Turn turn = turn(state);
        AgentRoute route = turn.decision == null ? null : turn.decision.route();
        if (route == AgentRoute.DIDI) {
            return QUOTE;
        }
        if (route == AgentRoute.CONTINUE_DIDI) {
            return switch (sessionState(turn.userId)) {
                case WAITING_CAR_TYPE, ESTIMATE_LIMITED -> CHOOSE_CAR;
                case WAITING_ORDER_CONFIRM -> CONFIRM;
                default -> ACTIVE;
            };
        }
        return END;
    }

    private Map<String, Object> quote(DidiGraphState state) {
        return routed(state);
    }

    private Map<String, Object> chooseCar(DidiGraphState state) {
        return active(state);
    }

    private Map<String, Object> confirm(DidiGraphState state) {
        return active(state);
    }

    private Map<String, Object> placeOrder(DidiGraphState state) {
        return active(state);
    }

    private Map<String, Object> activeSession(DidiGraphState state) {
        return active(state);
    }

    private Map<String, Object> routed(DidiGraphState state) {
        Turn turn = turn(state);
        try {
            turn.handled = executor.handleRouted(turn.userId, turn.text, turn.sender, turn.decision);
            return Map.of();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Map<String, Object> active(DidiGraphState state) {
        Turn turn = turn(state);
        try {
            turn.handled = executor.handleActiveSession(turn.userId, turn.text, turn.sender);
            return Map.of();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private DidiRideSession.State sessionState(String userId) {
        return sessionStore.get(userId)
                .map(DidiRideSession::state)
                .orElse(DidiRideSession.State.IDLE);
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
     * 滴滴图状态：本轮上下文。
     */
    public static class DidiGraphState extends AgentState {

        static final String TURN_ID = "turnId";

        /**
         * 通道定义。
         */
        public static final Map<String, Channel<?>> SCHEMA = Map.of(
                TURN_ID, Channels.base(() -> ""));

        /**
         * @param initData 初始状态
         */
        public DidiGraphState(Map<String, Object> initData) {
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
