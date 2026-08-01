package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.skill.SkillExecutor;
import com.example.demo.agent.skill.travel.TravelIntent;
import com.example.demo.agent.ReplySender;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Optional;

/**
 * 旅游 Skill 路由贡献者。
 */
@Component
@Order(20)
public class TravelRouteContributor implements SkillRouteContributor {

    private final SkillExecutor skillExecutor;

    /**
     * @param skillExecutor 旅游 Skill 执行器
     */
    public TravelRouteContributor(SkillExecutor skillExecutor) {
        this.skillExecutor = skillExecutor;
    }

    @Override
    public void enrichContext(String userId, RouteContextBuilder builder) {
        skillExecutor.getPendingSnapshot(userId).ifPresentOrElse(
                snap -> builder.travelPending(true, snap.state().name(), snap.supplementQuestion()),
                () -> builder.travelPending(false, "", ""));
    }

    @Override
    public Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx) {
        if (ctx.travelPending()) {
            return Optional.empty();
        }
        if (TravelIntent.isSingleMobilityQuery(userMessage)) {
            return Optional.of(RouteDecision.chat());
        }
        if (TravelIntent.isTravelPlanningIntent(userMessage)) {
            return Optional.of(RouteDecision.travel());
        }
        return Optional.empty();
    }

    @Override
    public String contextSection(RouteContext ctx) {
        return "- 旅游 Skill 待处理：" + ctx.travelPending() + "\n"
                + "- 旅游待处理状态：" + blankToDash(ctx.travelPendingState()) + "\n"
                + "- 旅游上轮追问：" + blankToDash(ctx.travelPendingQuestion());
    }

    @Override
    public String routingRulesSection() {
        return """
                - chat：单纯查火车票/高铁/动车，或「A到B+日期」的交通查询（走 train_ticket Tool，不是 Skill）
                - travel：多步行程规划/攻略/「出去玩」推荐（会话 IDLE 时）
                - continue_travel：用户仍在回答旅游追问（由 LLM 在进行中会话里判断）
                - 反例：「杭州到广东 8 月 12 日高铁票」→ chat；「帮我规划去广东玩 3 天」→ travel""";
    }

    @Override
    public boolean dispatch(String userId, String text, ReplySender sender, RouteDecision decision)
            throws IOException {
        return switch (decision.route()) {
            case CONTINUE_TRAVEL -> skillExecutor.continuePending(userId, text, sender);
            case TRAVEL -> skillExecutor.startTravel(userId, text, sender);
            default -> false;
        };
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }
}
