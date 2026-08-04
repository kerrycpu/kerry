package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.routing.McDonaldsRouteIntent;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.routing.HardFormatContinue;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.routing.SkillSessionOwnership;
import com.example.demo.agent.routing.SkillStepCard;
import com.example.demo.agent.skill.mcdonalds.McDonaldsIntent;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSession;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSessionStore;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSkillExecutor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * 麦当劳 Skill 路由贡献者。
 *
 * <p>{@link Order#value()}=5，优先于滴滴处理「我的订单」等模糊查单；
 * 含打车域或仅有滴滴可取消单时的「取消订单」让给滴滴。</p>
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
        if (SkillSessionOwnership.isMcdActive(ctx.mcdSessionState())) {
            return Optional.empty();
        }
        // 只读查询 → chat，避免误进 Skill
        if (McDonaldsIntent.isReadOnlyQuery(userMessage)) {
            return Optional.of(RouteDecision.chat());
        }
        // 高精度意图：查单/取消、绑定、领券、积分；宽泛点餐留给 LLM，减少产品名误进
        Optional<McDonaldsIntent.Type> intent = McDonaldsIntent.detectNewIntent(userMessage);
        if (intent.isEmpty()) {
            return Optional.empty();
        }
        return switch (intent.get()) {
            case QUERY_ORDER -> {
                // 裸「取消订单」且本 session 仅有滴滴可取消单 → 让给滴滴
                if (McDonaldsIntent.isAmbiguousCancelOrder(userMessage)
                        && ctx.hasCancellableDidiOrder()
                        && !ctx.hasCancellableMcdOrder()) {
                    yield Optional.empty();
                }
                yield Optional.of(RouteDecision.mcdonalds(McDonaldsRouteIntent.valueOf(intent.get().name())));
            }
            case BIND_ACCOUNT, BIND_COUPONS, POINTS_REDEEM ->
                    Optional.of(RouteDecision.mcdonalds(McDonaldsRouteIntent.valueOf(intent.get().name())));
            case ORDER -> Optional.empty();
        };
    }

    @Override
    public Optional<RouteDecision> tryContinueFastRoute(String userMessage, RouteContext ctx) {
        if (!SkillSessionOwnership.isMcdActive(ctx.mcdSessionState())) {
            return Optional.empty();
        }
        // LLM-First 方案 B：仅绑定硬格式
        if (HardFormatContinue.matchesMcdonaldsBind(userMessage, ctx.mcdSessionState())) {
            return Optional.of(RouteDecision.continueMcdonalds());
        }
        return Optional.empty();
    }

    @Override
    public List<SkillStepCard> stepCards(RouteContext ctx) {
        if (!SkillSessionOwnership.isMcdActive(ctx.mcdSessionState())) {
            return List.of();
        }
        McDonaldsSession.State state;
        try {
            state = McDonaldsSession.State.valueOf(ctx.mcdSessionState());
        } catch (Exception e) {
            return List.of();
        }
        return switch (state) {
            case WAITING_BIND_PHONE -> List.of(new SkillStepCard(
                    "mcdonalds", state.name(),
                    "11 位手机号以发送验证码",
                    List.of("13812345678"),
                    List.of("快车", "取消叫车"),
                    List.of("submit_phone")));
            case WAITING_BIND_OTP -> List.of(new SkillStepCard(
                    "mcdonalds", state.name(),
                    "4–6 位短信验证码",
                    List.of("123456"),
                    List.of("取消", "快车"),
                    List.of("submit_otp")));
            case WAITING_BIND_TOKEN -> List.of(new SkillStepCard(
                    "mcdonalds", state.name(),
                    "粘贴 MCP Token",
                    List.of(),
                    List.of("快车"),
                    List.of("submit_token")));
            case WAITING_SCENE -> List.of(new SkillStepCard(
                    "mcdonalds", state.name(),
                    "选择外送或到店取餐，或取消点餐",
                    List.of("外送", "到店", "到店取餐", "不点了"),
                    List.of("快车", "确认上下车点"),
                    List.of("choose_scene", "abort")));
            case WAITING_ADDRESS, WAITING_STORE -> List.of(new SkillStepCard(
                    "mcdonalds", state.name(),
                    "选择地址/门店序号或说明，或取消点餐",
                    List.of("1", "西湖", "取消点餐"),
                    List.of("快车", "特惠快车"),
                    List.of("choose_store", "abort")));
            case WAITING_ITEMS -> List.of(new SkillStepCard(
                    "mcdonalds", state.name(),
                    "加购餐品、看菜单、说就这些结算，或取消本次点餐",
                    List.of("可乐", "菜单", "就这些", "不点了", "取消点餐", "取消"),
                    List.of("快车", "请选择车型", "确认叫车"),
                    List.of("add_item", "checkout", "abort", "menu")));
            case WAITING_ORDER_CONFIRM -> List.of(new SkillStepCard(
                    "mcdonalds", state.name(),
                    "确认下单或修改商品或取消",
                    List.of("确认下单", "确认", "改成薯条", "取消"),
                    List.of("快车"),
                    List.of("confirm_order", "modify", "abort")));
            case WAITING_PAYMENT -> List.of(new SkillStepCard(
                    "mcdonalds", state.name(),
                    "支付完成确认或取消订单",
                    List.of("我已支付", "取消订单"),
                    List.of("快车"),
                    List.of("paid", "abort")));
            default -> List.of();
        };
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
                - mcdonalds：明确点餐/领券/积分兑换/绑定（会话 IDLE 时）
                - continue_mcdonalds：仅当 LLM 判定用户在回答麦当劳当前 Step Card；绑定手机号/OTP/Token 可由硬格式规则 CONTINUE
                - 多 Skill 时裸「取消」：优先取消点餐或追问，禁止误判为滴滴选车型
                - mcd_intent=query_order：查/取消麦当劳订单
                - chat：问优惠/活动等只读问题 → mcdonalds_query，禁止进点餐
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
