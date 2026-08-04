package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.routing.DidiRouteIntent;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.routing.SkillSessionOwnership;
import com.example.demo.agent.routing.SkillStepCard;
import com.example.demo.agent.skill.didi.DidiIntent;
import com.example.demo.agent.skill.didi.DidiRideSession;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.skill.didi.DidiSkillExecutor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * 滴滴 Skill 路由贡献者：IDLE 快路 ENTER、Step Card、分发。
 *
 * <p>LLM-First：active 时不做语义 CONTINUE，交路由器 LLM。</p>
 */
@Component
@Order(10)
public class DidiRouteContributor implements SkillRouteContributor {

    private final DidiRideSessionStore didiSessionStore;
    private final DidiSkillExecutor didiSkillExecutor;
    private final ContextMemory contextMemory;

    /**
     * @param didiSessionStore  滴滴会话
     * @param didiSkillExecutor 滴滴执行器
     * @param contextMemory     session 订单记忆
     */
    public DidiRouteContributor(DidiRideSessionStore didiSessionStore,
                                DidiSkillExecutor didiSkillExecutor,
                                ContextMemory contextMemory) {
        this.didiSessionStore = didiSessionStore;
        this.didiSkillExecutor = didiSkillExecutor;
        this.contextMemory = contextMemory;
    }

    @Override
    public void enrichContext(String userId, RouteContextBuilder builder) {
        didiSessionStore.get(userId).ifPresentOrElse(session -> {
            builder.didiSessionState(session.state().name());
            builder.didiRoute(session.origin(), session.destination(), session.city());
        }, () -> {
            builder.didiSessionState(DidiRideSession.State.IDLE.name());
            builder.didiRoute("", "", "");
        });
        contextMemory.latestCancellableDidiOrder(userId).ifPresentOrElse(
                order -> builder.recentDidiOrder(order.orderId(), order.status()),
                () -> builder.recentDidiOrder("", ""));
    }

    @Override
    public Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx) {
        if (SkillSessionOwnership.isDidiActive(ctx.didiSessionState())) {
            return Optional.empty();
        }
        DidiRideSession.State state = parseDidiState(ctx.didiSessionState());
        Optional<DidiIntent.Type> intent = DidiIntent.detect(userMessage, state);
        if (intent.isEmpty()
                && DidiIntent.isAmbiguousCancelOrder(userMessage)
                && ctx.hasCancellableDidiOrder()
                && !ctx.hasCancellableMcdOrder()) {
            return Optional.of(RouteDecision.didi(DidiRouteIntent.CANCEL));
        }
        if (intent.isEmpty()) {
            return Optional.empty();
        }
        return switch (intent.get()) {
            case CANCEL, LIST_ORDERS, QUERY -> Optional.of(RouteDecision.didi(DidiRouteIntent.valueOf(intent.get().name())));
            case SELECT_CAR, ESTIMATE -> Optional.empty();
        };
    }

    @Override
    public Optional<RouteDecision> tryContinueFastRoute(String userMessage, RouteContext ctx) {
        // LLM-First：滴滴无硬格式例外，一律交 LLM
        return Optional.empty();
    }

    @Override
    public List<SkillStepCard> stepCards(RouteContext ctx) {
        if (!SkillSessionOwnership.isDidiActive(ctx.didiSessionState())) {
            return List.of();
        }
        DidiRideSession.State state = parseDidiState(ctx.didiSessionState());
        return switch (state) {
            case WAITING_LOCATION_CONFIRM -> List.of(new SkillStepCard(
                    "didi", state.name(),
                    "确认上下车点，或改点，或取消本次叫车",
                    List.of("确认", "对", "下车点改为萧山机场", "取消叫车"),
                    List.of("点个麦辣鸡腿堡", "取消（未说明取消什么且同时有点餐时）", "今天天气"),
                    List.of("confirm_location", "correct_route", "abort")));
            case WAITING_ROUTE_SLOTS -> List.of(new SkillStepCard(
                    "didi", state.name(),
                    "补全出发地或目的地，或取消叫车，或查/取消订单",
                    List.of("杭州东", "机场", "取消叫车", "帮我查滴滴订单"),
                    List.of("外送", "巨无霸"),
                    List.of("fill_slot", "abort", "list_orders", "cancel")));
            case WAITING_CAR_TYPE, ESTIMATE_LIMITED -> List.of(new SkillStepCard(
                    "didi", state.name(),
                    "选择车型，或取消本次叫车，或改点；追问车型也可",
                    List.of("快车", "特惠快车", "专车", "取消叫车", "也取消", "选车取消", "没有车型吗"),
                    List.of("取消（若同时有麦当劳点餐进行中，优先处理点餐取消）", "点个汉堡", "外送"),
                    List.of("select_car", "abort", "correct_route", "meta")));
            case WAITING_ORDER_CONFIRM -> List.of(new SkillStepCard(
                    "didi", state.name(),
                    "确认下单、换车型或取消叫车",
                    List.of("确认", "换车型", "专车", "取消叫车"),
                    List.of("点餐", "旅游攻略"),
                    List.of("confirm_order", "reselect_car", "abort")));
            case WAITING_CANCEL_CONFIRM -> List.of(new SkillStepCard(
                    "didi", state.name(),
                    "确认是否取消已有订单",
                    List.of("确认", "取消", "不取消"),
                    List.of("快车", "外送"),
                    List.of("confirm_cancel", "keep_order")));
            default -> List.of();
        };
    }

    @Override
    public String contextSection(RouteContext ctx) {
        String origin = blankToDash(ctx.didiOrigin());
        String dest = blankToDash(ctx.didiDestination());
        String recent = ctx.recentDidiOrderId() == null || ctx.recentDidiOrderId().isBlank()
                ? "—" : ctx.recentDidiOrderId() + "（" + blankToDash(ctx.recentDidiOrderStatus()) + "）";
        return "- 滴滴会话状态：" + ctx.didiSessionState()
                + "（IDLE=无；WAITING_LOCATION_CONFIRM=等确认上下车点；"
                + "WAITING_ROUTE_SLOTS=等补全出发地或目的地；"
                + "WAITING_CAR_TYPE=估价完等选车型；WAITING_ORDER_CONFIRM=已选车型等确认下单；"
                + "ESTIMATE_LIMITED=估价成功但暂不可选车下单；"
                + "WAITING_CANCEL_CONFIRM=等确认取消；DONE=已结束）\n"
                + "- 滴滴已填路线：上车=" + origin + "，下车=" + dest
                + (ctx.didiCity() == null || ctx.didiCity().isBlank() ? "" : "，城市=" + ctx.didiCity())
                + "\n- 本 session 最近滴滴订单：" + recent;
    }

    @Override
    public String routingRulesSection() {
        return """
                - didi：滴滴估价/叫车/查单/取消（新意图，会话 IDLE/DONE 时）
                - continue_didi：仅当 LLM 判定用户在回答滴滴当前 Step Card（选车/确认点/取消叫车等）
                - 多 Skill 同时进行时：裸「取消」优先结束点餐或追问取消哪个，禁止误进滴滴选车型
                - 「取消订单」：有近期滴滴单且无麦当劳可取消单 → didi；带打车/滴滴词 → didi；裸取消且仅有麦当劳单 → mcdonalds""";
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
        if (raw == null || raw.isBlank()) {
            return DidiRideSession.State.IDLE;
        }
        try {
            return DidiRideSession.State.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return DidiRideSession.State.IDLE;
        }
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }
}
