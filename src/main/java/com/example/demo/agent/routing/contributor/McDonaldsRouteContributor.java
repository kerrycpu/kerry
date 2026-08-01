package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.skill.mcdonalds.McDonaldsIntent;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSession;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSessionStore;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSkillExecutor;
import com.example.demo.agent.ReplySender;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Optional;

/**
 * 麦当劳 Skill 路由贡献者。
 *
 * <p>{@link Order#value()}=5，优先于滴滴，避免「我的订单/取消订单」误路由。</p>
 */
@Component
@Order(5)
public class McDonaldsRouteContributor implements SkillRouteContributor {

    private final McDonaldsSessionStore mcdSessionStore;
    private final McDonaldsSkillExecutor mcdSkillExecutor;
    private final McDonaldsUserBindingStore bindingStore;
    private final ContextMemory contextMemory;

    /**
     * @param mcdSessionStore  麦当劳会话
     * @param mcdSkillExecutor 麦当劳执行器
     * @param bindingStore     用户绑定
     * @param contextMemory    session 订单记忆
     */
    public McDonaldsRouteContributor(
            McDonaldsSessionStore mcdSessionStore,
            McDonaldsSkillExecutor mcdSkillExecutor,
            McDonaldsUserBindingStore bindingStore,
            ContextMemory contextMemory) {
        this.mcdSessionStore = mcdSessionStore;
        this.mcdSkillExecutor = mcdSkillExecutor;
        this.bindingStore = bindingStore;
        this.contextMemory = contextMemory;
    }

    @Override
    public void enrichContext(String userId, RouteContextBuilder builder) {
        String state = mcdSessionStore.get(userId)
                .map(s -> s.state().name())
                .orElse(McDonaldsSession.State.IDLE.name());
        builder.mcdSessionState(state);
        contextMemory.latestMcDonaldsOrder(userId).ifPresentOrElse(
                order -> builder.recentMcdOrder(order.orderId(), order.status()),
                () -> builder.recentMcdOrder("", ""));
    }

    @Override
    public Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx) {
        // 进行中会话由 AgentMessageRouter 统一走 LLM，此处仅处理 IDLE 下的明确新意图

        if (McDonaldsIntent.isOrderInquiry(userMessage) && bindingStore.isBound(ctx.userId())) {
            return Optional.of(RouteDecision.mcdonalds(McDonaldsIntent.Type.QUERY_ORDER));
        }

        if (McDonaldsIntent.isReadOnlyQuery(userMessage)) {
            return Optional.of(RouteDecision.chat());
        }

        if (McDonaldsIntent.isPriceOrOrderQuery(userMessage)) {
            return Optional.of(RouteDecision.mcdonalds(McDonaldsIntent.Type.ORDER));
        }

        Optional<McDonaldsIntent.Type> intent = McDonaldsIntent.detectNewIntent(userMessage);
        if (intent.isPresent()) {
            return Optional.of(RouteDecision.mcdonalds(intent.get()));
        }

        if (userMessage != null && (userMessage.contains("绑定麦当劳") || userMessage.contains("绑定 mcd"))) {
            return Optional.of(RouteDecision.mcdonalds(McDonaldsIntent.Type.BIND_ACCOUNT));
        }

        return Optional.empty();
    }

    @Override
    public String contextSection(RouteContext ctx) {
        String recent = ctx.recentMcdOrderId() == null || ctx.recentMcdOrderId().isBlank()
                ? "—" : ctx.recentMcdOrderId() + "（" + blankToDash(ctx.recentMcdOrderStatus()) + "）";
        return "- 麦当劳会话状态：" + ctx.mcdSessionState()
                + "（IDLE=无；WAITING_BIND_*=绑定；WAITING_SCENE=选外送/到店；"
                + "WAITING_ORDER_CONFIRM=确认；WAITING_PAYMENT=待支付）\n"
                + "- 本 session 最近麦当劳订单：" + recent;
    }

    @Override
    public String routingRulesSection() {
        return """
                - mcdonalds：麦当劳点餐/领券/积分兑换/绑定（新意图，会话 IDLE 时）
                - continue_mcdonalds：用户仍在继续麦当劳多轮（由 LLM 在进行中会话里判断）
                - mcd_intent=query_order：查麦当劳订单/取消麦当劳订单（含「我的订单」「取消订单」，勿路由 didi）
                - chat：普通问答、定时/新闻等与麦当劳无关的新话题；只读麦当劳查询走 mcdonalds_query
                - 用户问麦当劳餐品价格且未在点餐流程中 → mcdonalds（强制 Skill 选店）
                - 用户正在滴滴流程时说「先点麦当劳」→ mcdonalds，且 clear_didi_session=false""";
    }

    @Override
    public boolean dispatch(String userId, String text, ReplySender sender, RouteDecision decision)
            throws IOException {
        return switch (decision.route()) {
            case CONTINUE_MCDONALDS -> mcdSkillExecutor.handleActiveSession(userId, text, sender);
            case MCDONALDS -> mcdSkillExecutor.handleRouted(userId, text, sender, decision);
            default -> false;
        };
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }
}
