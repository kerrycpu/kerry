package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.skill.didi.DidiIntent;
import com.example.demo.agent.skill.didi.DidiRideSession;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.skill.didi.DidiSkillExecutor;
import com.example.demo.agent.ReplySender;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Optional;

/**
 * 滴滴 Skill 路由贡献者：快路与分发。
 */
@Component
@Order(10)
public class DidiRouteContributor implements SkillRouteContributor {

    private final DidiRideSessionStore didiSessionStore;
    private final DidiSkillExecutor didiSkillExecutor;

    /**
     * @param didiSessionStore  滴滴会话
     * @param didiSkillExecutor 滴滴执行器
     */
    public DidiRouteContributor(DidiRideSessionStore didiSessionStore,
                                DidiSkillExecutor didiSkillExecutor) {
        this.didiSessionStore = didiSessionStore;
        this.didiSkillExecutor = didiSkillExecutor;
    }

    @Override
    public void enrichContext(String userId, RouteContextBuilder builder) {
        String state = didiSessionStore.get(userId)
                .map(s -> s.state().name())
                .orElse(DidiRideSession.State.IDLE.name());
        builder.didiSessionState(state);
    }

    @Override
    public Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx) {
        // 进行中滴滴会话由 AgentMessageRouter 走 LLM；此处仅 IDLE 下的明确命令快路

        DidiRideSession.State state = parseDidiState(ctx.didiSessionState());
        Optional<DidiIntent.Type> intent = DidiIntent.detect(userMessage, state);
        if (intent.isEmpty()) {
            return Optional.empty();
        }
        return switch (intent.get()) {
            case CANCEL, LIST_ORDERS, QUERY -> Optional.of(RouteDecision.didi(intent.get()));
            case SELECT_CAR -> state == DidiRideSession.State.WAITING_CAR_TYPE
                    ? Optional.of(RouteDecision.continueDidi())
                    : Optional.empty();
            case ESTIMATE -> Optional.empty();
        };
    }

    @Override
    public String contextSection(RouteContext ctx) {
        return "- 滴滴会话状态：" + ctx.didiSessionState()
                + "（IDLE=无；WAITING_LOCATION_CONFIRM=等确认上下车点；"
                + "WAITING_CAR_TYPE=估价完等选车型；WAITING_CANCEL_CONFIRM=等确认取消）";
    }

    @Override
    public String routingRulesSection() {
        return """
                - didi：滴滴估价/叫车/查单/取消（新意图，会话 IDLE 时）
                - continue_didi：用户仍在继续同一打车流程（由 LLM 在进行中会话里判断）""";
    }

    @Override
    public boolean dispatch(String userId, String text, ReplySender sender, RouteDecision decision)
            throws IOException {
        return switch (decision.route()) {
            case CONTINUE_DIDI -> didiSkillExecutor.handleActiveSession(userId, text, sender);
            case DIDI -> didiSkillExecutor.handleRouted(userId, text, sender, decision);
            default -> false;
        };
    }

    private static DidiRideSession.State parseDidiState(String raw) {
        if (raw == null || raw.isBlank() || "IDLE".equals(raw)) {
            return DidiRideSession.State.IDLE;
        }
        try {
            return DidiRideSession.State.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return DidiRideSession.State.IDLE;
        }
    }
}
