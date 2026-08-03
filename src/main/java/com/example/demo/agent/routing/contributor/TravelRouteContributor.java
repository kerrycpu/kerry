package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.ReplySender;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.routing.SkillStepCard;
import com.example.demo.agent.skill.SkillExecutor;
import com.example.demo.agent.skill.travel.TravelIntent;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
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
        // 安全负向快路：纯查票/点对点+日期 → chat，避免误进 Travel
        if (TravelIntent.isSingleMobilityQuery(userMessage)) {
            return Optional.of(RouteDecision.chat());
        }
        return Optional.empty();
    }

    @Override
    public Optional<RouteDecision> tryContinueFastRoute(String userMessage, RouteContext ctx) {
        // LLM-First：旅游无硬格式例外
        return Optional.empty();
    }

    @Override
    public List<SkillStepCard> stepCards(RouteContext ctx) {
        if (!ctx.travelPending()) {
            return List.of();
        }
        String state = ctx.travelPendingState() == null ? "" : ctx.travelPendingState();
        String waiting = ctx.travelPendingQuestion() == null || ctx.travelPendingQuestion().isBlank()
                ? "回答旅游追问或确认/取消行程"
                : ctx.travelPendingQuestion();
        return List.of(new SkillStepCard(
                "travel",
                state.isBlank() ? "PENDING" : state,
                waiting,
                List.of("确认", "3天", "杭州出发", "取消"),
                List.of("快车", "外送", "点个巨无霸"),
                List.of("supplement", "confirm", "abort")));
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
                - travel：多步行程规划/攻略（会话无 pending 时）；宽泛「出去玩」勿轻易 ENTER
                - continue_travel：仅当 LLM 判定用户在回答旅游 Step Card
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
