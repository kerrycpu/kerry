package com.example.demo.agent.routing.contributor;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.routing.SkillStepCard;
import com.example.demo.agent.skill.SkillExecutor;
import com.example.demo.agent.skill.travel.TravelCapabilityExecutor;
import com.example.demo.agent.skill.travel.TravelIntent;
import com.example.demo.agent.skill.travel.TravelTaskStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * 旅游路由贡献者：可走 Capability 路径（默认）或旧 SkillExecutor 流水线。
 */
@Component
@Order(20)
public class TravelRouteContributor implements SkillRouteContributor {

    private final SkillExecutor skillExecutor;
    private final TravelTaskStore travelTaskStore;
    private final TravelCapabilityExecutor travelCapabilityExecutor;
    private final boolean capabilityPath;

    /**
     * @param skillExecutor             旧旅游流水线
     * @param travelTaskStore           Capability 任务上下文
     * @param travelCapabilityExecutor  Capability 执行器
     * @param capabilityPath            是否启用 Capability 路径
     */
    public TravelRouteContributor(
            SkillExecutor skillExecutor,
            TravelTaskStore travelTaskStore,
            TravelCapabilityExecutor travelCapabilityExecutor,
            @Value("${agent.travel.capability-path:true}") boolean capabilityPath) {
        this.skillExecutor = skillExecutor;
        this.travelTaskStore = travelTaskStore;
        this.travelCapabilityExecutor = travelCapabilityExecutor;
        this.capabilityPath = capabilityPath;
    }

    @Override
    public void enrichContext(String userId, RouteContextBuilder builder) {
        var oldPending = skillExecutor.getPendingSnapshot(userId);
        if (oldPending.isPresent()) {
            var snap = oldPending.get();
            builder.travelPending(true, snap.state().name(), snap.supplementQuestion());
            return;
        }
        if (travelTaskStore.hasActive(userId)) {
            travelTaskStore.get(userId).ifPresentOrElse(
                    ctx -> {
                        String ask = ctx.pendingAsk();
                        builder.travelPending(true,
                                ask.isBlank() ? "ACTIVE" : ask,
                                ask.isBlank() ? "继续出行咨询或选择服务" : describeAsk(ask));
                    },
                    () -> builder.travelPending(false, "", ""));
            return;
        }
        builder.travelPending(false, "", "");
    }

    private static String describeAsk(String pendingAsk) {
        return switch (pendingAsk) {
            case "menu" -> "请选择需要的服务（1攻略 2天气 3车票…）";
            case "origin" -> "查车票需要出发地，你从哪出发？";
            default -> pendingAsk;
        };
    }

    @Override
    public Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx) {
        if (ctx.travelPending()) {
            return Optional.empty();
        }
        if (TravelIntent.isSingleMobilityQuery(userMessage)) {
            return Optional.of(RouteDecision.chat());
        }
        return Optional.empty();
    }

    @Override
    public Optional<RouteDecision> tryContinueFastRoute(String userMessage, RouteContext ctx) {
        return Optional.empty();
    }

    @Override
    public List<SkillStepCard> stepCards(RouteContext ctx) {
        if (!ctx.travelPending()) {
            return List.of();
        }
        String state = ctx.travelPendingState() == null ? "" : ctx.travelPendingState();
        String waiting = ctx.travelPendingQuestion() == null || ctx.travelPendingQuestion().isBlank()
                ? "回答出行追问、选服务菜单，或换话题"
                : ctx.travelPendingQuestion();
        return List.of(new SkillStepCard(
                "travel",
                state.isBlank() ? "PENDING" : state,
                waiting,
                List.of("3", "查车票", "查天气", "杭州", "确认", "取消"),
                List.of("快车", "外送", "点个巨无霸"),
                List.of("select_capability", "fill_slot", "abort")));
    }

    @Override
    public String contextSection(RouteContext ctx) {
        return "- 旅游待处理：" + ctx.travelPending() + "\n"
                + "- 旅游待处理状态：" + blankToDash(ctx.travelPendingState()) + "\n"
                + "- 旅游上轮追问：" + blankToDash(ctx.travelPendingQuestion());
    }

    @Override
    public String routingRulesSection() {
        return """
                - chat：单纯查火车票/高铁/动车，或「A到B+日期」的交通查询（走 train_ticket Tool，不是 Skill）
                - travel：多步行程规划/攻略（会话无 pending 时）；宽泛「出去玩」勿轻易 ENTER
                - continue_travel：仅当 LLM 判定用户在回答旅游 Step Card（菜单数字/出发地/天气追问等）
                - 反例：「杭州到广东 8 月 12 日高铁票」→ chat；「帮我规划去广东玩 3 天」→ travel""";
    }

    @Override
    public boolean dispatch(String userId, String text, ReplySender sender, RouteDecision decision)
            throws IOException {
        if (decision.clearTravelPending()) {
            skillExecutor.clearPending(userId);
            travelTaskStore.clear(userId);
        }
        return switch (decision.route()) {
            case CONTINUE_TRAVEL, TRAVEL -> {
                if (capabilityPath) {
                    yield travelCapabilityExecutor.handle(userId, text, sender);
                }
                yield decision.route() == com.example.demo.agent.routing.AgentRoute.CONTINUE_TRAVEL
                        ? skillExecutor.continuePending(userId, text, sender)
                        : skillExecutor.startTravel(userId, text, sender);
            }
            default -> false;
        };
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }
}
