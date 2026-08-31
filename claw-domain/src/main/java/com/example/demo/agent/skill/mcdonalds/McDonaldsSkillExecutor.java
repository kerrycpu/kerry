package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.workflow.McDonaldsOrderRecord;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.AgentSuspendStack;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.routing.SuspendFrame;
import com.example.demo.agent.skill.didi.DidiRideSession;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.service.mcdonalds.McDonaldsOrderService;
import com.example.demo.service.mcdonalds.McDonaldsOutcome;
import com.example.demo.service.mcdonalds.McDonaldsUserReplyFormatter;
import com.example.demo.service.mcdonalds.PaymentQrService;
import com.example.demo.service.sms.SmsVerificationService;
import com.example.demo.service.reply.ReplySender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 麦当劳 Skill 执行器：绑定、点餐、领券、积分兑换、支付确认。
 */
@Slf4j
@Component
public class McDonaldsSkillExecutor {

    private static final Pattern ORDER_ID_PATTERN = Pattern.compile("\\d{10,}");

    private static final Set<String> CONFIRM_WORDS = Set.of(
            "确认", "确认下单", "好的", "好", "可以", "行", "对", "是的", "ok", "yes");
    private static final Set<String> PAID_WORDS = Set.of(
            "我已支付", "已支付", "付好了", "支付完成", "付完");

    private final McDonaldsSessionStore sessionStore;
    private final McDonaldsUserBindingStore bindingStore;
    private final SmsVerificationService smsService;
    private final McDonaldsOrderService orderService;
    private final McDonaldsOrderFlow orderFlow;
    private final PaymentQrService paymentQrService;
    private final McDonaldsTurnClassifier turnClassifier;
    private final ContextMemory contextMemory;
    private final AgentSuspendStack suspendStack;
    private final DidiRideSessionStore didiRideSessionStore;
    private final ObjectMapper objectMapper;

    /**
     * @param sessionStore         麦当劳会话
     * @param bindingStore         用户绑定
     * @param smsService           短信 OTP
     * @param orderService         写操作 MCP
     * @param orderFlow            点餐流程
     * @param paymentQrService     支付二维码
     * @param turnClassifier       轮次 LLM 意图识别
     * @param contextMemory        session 订单记忆
     * @param suspendStack         跨 Skill 挂起栈
     * @param didiRideSessionStore 滴滴会话（挂起摘要）
     * @param objectMapper         JSON
     */
    public McDonaldsSkillExecutor(
            McDonaldsSessionStore sessionStore,
            McDonaldsUserBindingStore bindingStore,
            SmsVerificationService smsService,
            McDonaldsOrderService orderService,
            McDonaldsOrderFlow orderFlow,
            PaymentQrService paymentQrService,
            McDonaldsTurnClassifier turnClassifier,
            ContextMemory contextMemory,
            AgentSuspendStack suspendStack,
            DidiRideSessionStore didiRideSessionStore,
            ObjectMapper objectMapper) {
        this.sessionStore = sessionStore;
        this.bindingStore = bindingStore;
        this.smsService = smsService;
        this.orderService = orderService;
        this.orderFlow = orderFlow;
        this.paymentQrService = paymentQrService;
        this.turnClassifier = turnClassifier;
        this.contextMemory = contextMemory;
        this.suspendStack = suspendStack;
        this.didiRideSessionStore = didiRideSessionStore;
        this.objectMapper = objectMapper;
    }

    /**
     * 处理进行中的麦当劳多轮。
     *
     * @return true 已处理
     */
    public boolean handleActiveSession(String userId, String message, ReplySender sender) throws IOException {
        McDonaldsSession session = sessionStore.get(userId)
                .orElse(McDonaldsSession.idle(sessionStore.now()));
        if (!session.isActive()) {
            return false;
        }
        return dispatch(userId, message, sender, session);
    }

    /**
     * 按路由决策进入麦当劳 Skill。
     *
     * @param decision 路由决策
     * @return true 已处理
     */
    public boolean handleRouted(String userId, String message, ReplySender sender,
                                RouteDecision decision) throws IOException {
        maybeSuspendOtherSkills(userId);
        McDonaldsSession session = sessionStore.get(userId)
                .orElse(McDonaldsSession.idle(sessionStore.now()));

        if (session.isActive() && dispatch(userId, message, sender, session)) {
            return true;
        }

        // 只读查询不应进入点餐 Skill（交给 ChatHandler + QueryTool）
        if (McDonaldsIntent.isReadOnlyQuery(message)) {
            return false;
        }

        if (!bindingStore.isBound(userId)) {
            session = startBind(session);
            sessionStore.save(userId, session);
            sender.sendText(userId, "请先绑定麦当劳账号。请发送您的 11 位手机号。");
            return true;
        }

        McDonaldsIntent.Type intent = decision.mcdIntent() != null
                ? McDonaldsIntent.Type.valueOf(decision.mcdIntent().name())
                : McDonaldsIntent.detectNewIntent(message).orElse(null);
        if (intent == null) {
            return false;
        }

        if (intent == McDonaldsIntent.Type.QUERY_ORDER) {
            return handleOrderInquiry(userId, message, sender);
        }

        long now = sessionStore.now();
        session = switch (intent) {
            case BIND_COUPONS -> session.withSubFlow("BIND_COUPONS", now)
                    .withState(McDonaldsSession.State.WAITING_ORDER_CONFIRM, now);
            case POINTS_REDEEM -> session.withSubFlow("POINTS_REDEEM", now)
                    .withState(McDonaldsSession.State.WAITING_ITEMS, now);
            case BIND_ACCOUNT -> startBind(session);
            case ORDER -> session.withSubFlow("ORDER", now)
                    .withState(McDonaldsSession.State.WAITING_SCENE, now)
                    .withCartJson(orderFlow.initialCartJson(message), now);
            case QUERY_ORDER -> session;
        };
        sessionStore.save(userId, session);
        sendFlowStart(sender, userId, intent);
        return true;
    }

    private void maybeSuspendOtherSkills(String userId) {
        didiRideSessionStore.get(userId).ifPresent(didi -> {
            if (didi.state() != DidiRideSession.State.IDLE && didi.state() != DidiRideSession.State.DONE) {
                String summary = switch (didi.state()) {
                    case WAITING_LOCATION_CONFIRM -> "等待确认上下车点";
                    case WAITING_CAR_TYPE -> "等待选择车型";
                    case WAITING_CANCEL_CONFIRM -> "等待确认取消订单";
                    default -> "滴滴流程进行中";
                };
                suspendStack.push(userId, AgentRoute.CONTINUE_DIDI, summary);
                log.info("挂起滴滴会话 userId={} summary={}", userId, summary);
            }
        });
    }

    private boolean dispatch(String userId, String message, ReplySender sender,
                             McDonaldsSession session) throws IOException {
        String trimmed = message == null ? "" : message.trim();
        long now = sessionStore.now();

        McDonaldsTurnClassifier.TurnClassification turn = turnClassifier.classify(trimmed, session);
        switch (turn.intent()) {
            case CANCEL -> {
                if (session.state() == McDonaldsSession.State.WAITING_PAYMENT
                        && session.orderId() != null && !session.orderId().isBlank()) {
                    abandonPayment(userId, sender, session);
                    return true;
                }
                finishSession(userId, sender, cancelMessage(session));
                return true;
            }
            case EXIT -> {
                log.info("麦当劳会话退出，消息交还 Chat userId={} state={}", userId, session.state());
                sessionStore.clear(userId);
                return false;
            }
            case PAID -> {
                if (session.state() == McDonaldsSession.State.WAITING_PAYMENT) {
                    return handlePaymentConfirmed(userId, sender, session);
                }
            }
            case CONFIRM -> {
                if (session.state() == McDonaldsSession.State.WAITING_ORDER_CONFIRM) {
                    return handleOrderConfirm(userId, trimmed, sender, session, now);
                }
            }
            case MODIFY -> {
                if (session.state() == McDonaldsSession.State.WAITING_ORDER_CONFIRM) {
                    McDonaldsSession next = session.withState(McDonaldsSession.State.WAITING_ITEMS, now);
                    return applyFlowStep(userId, sender, orderFlow.handleItems(userId, trimmed, next, now));
                }
            }
            case CONTINUE -> {
                // 交给状态机
            }
        }

        return switch (session.state()) {
            case WAITING_BIND_PHONE -> handleBindPhone(userId, trimmed, sender, session, now);
            case WAITING_BIND_OTP -> handleBindOtp(userId, trimmed, sender, session, now);
            case WAITING_BIND_TOKEN -> handleBindToken(userId, trimmed, sender, session, now);
            case WAITING_SCENE -> handleScene(userId, trimmed, sender, session, now);
            case WAITING_ORDER_CONFIRM -> handleOrderConfirm(userId, trimmed, sender, session, now);
            case WAITING_PAYMENT -> handlePayment(userId, trimmed, sender, session, now);
            case WAITING_ADDRESS -> applyFlowStep(userId, sender,
                    orderFlow.handleAddressFlow(userId, trimmed, session, now));
            case WAITING_STORE -> applyFlowStep(userId, sender,
                    orderFlow.handleStoreSelection(userId, trimmed, session, now));
            case WAITING_ITEMS -> applyFlowStep(userId, sender,
                    orderFlow.handleItems(userId, trimmed, session, now));
            default -> false;
        };
    }

    private boolean applyFlowStep(String userId, ReplySender sender, McDonaldsOrderFlow.FlowStep step)
            throws IOException {
        sessionStore.save(userId, step.session());
        sender.sendText(userId, step.message());
        return true;
    }

    private boolean handleBindPhone(String userId, String msg, ReplySender sender,
                                    McDonaldsSession session, long now) throws IOException {
        Optional<String> phoneOpt = McDonaldsIntent.findPhone(msg);
        if (phoneOpt.isEmpty()) {
            sender.sendText(userId, "请发送正确的 11 位手机号。");
            return true;
        }
        String phone = phoneOpt.get();
        String hint = smsService.sendOtp(phone, userId);
        McDonaldsSession next = new McDonaldsSession(
                McDonaldsSession.State.WAITING_BIND_OTP, session.subFlow(), phone,
                session.beType(), session.storeCode(), session.beCode(), session.addressId(),
                session.cartJson(), session.priceSummary(), session.orderId(), session.payH5Url(), now);
        sessionStore.save(userId, next);
        sender.sendText(userId, hint);
        return true;
    }

    private boolean handleBindOtp(String userId, String msg, ReplySender sender,
                                  McDonaldsSession session, long now) throws IOException {
        Optional<String> otpOpt = McDonaldsIntent.findOtpCode(msg);
        if (otpOpt.isEmpty()) {
            sender.sendText(userId, "请回复 6 位短信验证码。");
            return true;
        }
        String otp = otpOpt.get();
        if (!smsService.verifyOtp(session.bindPhone(), otp)) {
            sender.sendText(userId, "验证码错误或已过期，请重新获取（重新发送手机号）。");
            return true;
        }
        McDonaldsSession next = session.withState(McDonaldsSession.State.WAITING_BIND_TOKEN, now);
        sessionStore.save(userId, next);
        sender.sendText(userId, """
                验证成功。请使用手机号 %s 登录 https://open.mcd.cn/mcp/ 申请 MCP Token，
                并将 Token 粘贴发送给我（请勿发给他人）。""".formatted(maskPhone(session.bindPhone())));
        return true;
    }

    private boolean handleBindToken(String userId, String msg, ReplySender sender,
                                    McDonaldsSession session, long now) throws IOException {
        Optional<String> tokenOpt = McDonaldsIntent.findMcpToken(msg);
        if (tokenOpt.isEmpty()) {
            sender.sendText(userId, "Token 格式不正确，请粘贴完整的 MCP Token。");
            return true;
        }
        String token = tokenOpt.get();
        bindingStore.save(userId, session.bindPhone(), token);
        McDonaldsOutcome probe = orderService.call(userId, "query-my-account", objectMapper.createObjectNode());
        if (!probe.success()) {
            bindingStore.clear(userId);
            sender.sendText(userId, "Token 校验失败：" + probe.errorMessage() + "。请重新粘贴 Token。");
            return true;
        }
        sessionStore.save(userId, McDonaldsSession.idle(now));
        sender.sendText(userId, "✅ 麦当劳账号绑定成功。\n" + formatBindSuccess(probe));
        return true;
    }

    private String formatBindSuccess(McDonaldsOutcome probe) {
        String text = probe.text();
        if (text == null || text.isBlank() || text.contains("API Response") || text.startsWith("{")) {
            return McDonaldsUserReplyFormatter.formatAccount(text, probe.rawJson(), objectMapper);
        }
        return text;
    }

    private boolean handleScene(String userId, String msg, ReplySender sender,
                                McDonaldsSession session, long now) throws IOException {
        String m = msg.toLowerCase(Locale.ROOT);
        if (m.contains("外送") || m.contains("送到") || m.contains("麦乐送")) {
            McDonaldsSession next = session.withState(McDonaldsSession.State.WAITING_ADDRESS, now);
            sessionStore.save(userId, next);
            return applyFlowStep(userId, sender, orderFlow.handleAddressFlow(userId, "", next, now));
        }
        if (m.contains("到店") || m.contains("自取") || m.contains("堂食")) {
            McDonaldsSession next = session.withState(McDonaldsSession.State.WAITING_STORE, now);
            sessionStore.save(userId, next);
            sender.sendText(userId, "已选到店取餐。请发送您的位置或附近地标（如「杭州西湖」），我将查询门店。");
            return true;
        }
        sender.sendText(userId, "请选择就餐方式：回复「外送」或「到店取餐」。");
        return true;
    }

    private boolean handleOrderConfirm(String userId, String msg, ReplySender sender,
                                       McDonaldsSession session, long now) throws IOException {
        if ("BIND_COUPONS".equals(session.subFlow())) {
            if (!isConfirm(msg)) {
                sender.sendText(userId, "将为您领取麦麦省优惠券。回复「确认」继续，或「取消」放弃。");
                return true;
            }
            McDonaldsOutcome outcome = orderService.call(userId, "auto-bind-coupons",
                    objectMapper.createObjectNode());
            finishSession(userId, sender, outcome.success() ? "领券结果：\n" + outcome.text()
                    : "错误：" + outcome.errorMessage());
            return true;
        }
        if (!isConfirm(msg)) {
            if (isChangeIntent(msg)) {
                McDonaldsSession next = session.withState(McDonaldsSession.State.WAITING_ITEMS, now);
                return applyFlowStep(userId, sender, orderFlow.handleItems(userId, msg, next, now));
            }
            sender.sendText(userId, "请确认订单明细。回复「确认下单」创建订单，或说明要修改的商品。");
            return true;
        }
        McDonaldsOrderFlow.FlowStep step = orderFlow.createOrderAndPay(userId, session, now);
        sessionStore.save(userId, step.session());
        if (step.session().orderId() != null && !step.session().orderId().isBlank()) {
            contextMemory.saveMcDonaldsOrder(userId, new McDonaldsOrderRecord(
                    step.session().orderId(), "待支付", "待支付"));
        }
        sender.sendText(userId, step.message());
        if (step.session().state() == McDonaldsSession.State.WAITING_PAYMENT
                && step.session().payH5Url() != null && !step.session().payH5Url().isBlank()) {
            byte[] png = paymentQrService.toPng(step.session().payH5Url());
            sender.sendImage(userId, png, "mcd-pay.png", "");
        }
        return true;
    }

    private static boolean isChangeIntent(String msg) {
        return msg != null && (msg.contains("换") || msg.contains("改") || msg.contains("加"));
    }

    private boolean handlePayment(String userId, String msg, ReplySender sender,
                                  McDonaldsSession session, long now) throws IOException {
        if (isPaid(msg)) {
            return handlePaymentConfirmed(userId, sender, session);
        }
        sender.sendText(userId, "请使用上方二维码完成支付，完成后回复「我已支付」；若要放弃请说「取消订单」。");
        if (session.payH5Url() != null && !session.payH5Url().isBlank()) {
            byte[] png = paymentQrService.toPng(session.payH5Url());
            sender.sendImage(userId, png, "mcd-pay.png", "");
        }
        return true;
    }

    private boolean handlePaymentConfirmed(String userId, ReplySender sender,
                                           McDonaldsSession session) throws IOException {
        ObjectNode args = objectMapper.createObjectNode();
        if (session.orderId() != null && !session.orderId().isBlank()) {
            args.put("orderId", session.orderId());
        }
        McDonaldsOutcome outcome = orderService.call(userId, "query-order", args);
        finishSession(userId, sender, "订单状态：\n"
                + McDonaldsUserReplyFormatter.stripTechnicalNoise(outcome.text()));
        return true;
    }

    private static String cancelMessage(McDonaldsSession session) {
        if (session.state() == McDonaldsSession.State.WAITING_PAYMENT
                && session.orderId() != null && !session.orderId().isBlank()) {
            return """
                    已放弃支付。订单号 %s 如未完成支付将不会生效。
                    需要重新点餐请说「帮我点麦当劳」。""".formatted(session.orderId().trim());
        }
        return "已取消本次麦当劳操作。";
    }

    /**
     * 查单/取消已有订单（不进入新点餐流程）。
     *
     * @param userId  用户 ID
     * @param message 用户消息
     * @param sender  iLink 客户端
     * @return true 已处理
     */
    public boolean handleOrderInquiry(String userId, String message, ReplySender sender) throws IOException {
        if (!bindingStore.isBound(userId)) {
            sender.sendText(userId, "请先绑定麦当劳账号。回复「绑定麦当劳」开始绑定。");
            return true;
        }
        List<McDonaldsOrderRecord> orders = contextMemory.listMcDonaldsOrders(userId);
        String explicitOrderId = parseOrderId(message).orElse("");

        if (McDonaldsIntent.isCancelOrderInquiry(message)) {
            String orderId = explicitOrderId;
            if (orderId.isBlank() && !orders.isEmpty()) {
                orderId = orders.get(orders.size() - 1).orderId();
            }
            if (orderId.isBlank()) {
                sender.sendText(userId, "未找到可取消的麦当劳订单。可说「我的订单」查看，或提供订单号。");
                return true;
            }
            abandonPaymentByOrderId(userId, sender, orderId);
            return true;
        }

        if (explicitOrderId.isBlank()) {
            if (orders.isEmpty()) {
                sender.sendText(userId, "本 session 暂无麦当劳订单。下单后我会记住订单号，也可在消息里带上订单号查询。");
                return true;
            }
            StringBuilder sb = new StringBuilder("本 session 麦当劳订单：\n");
            for (int i = 0; i < orders.size(); i++) {
                McDonaldsOrderRecord record = orders.get(i);
                sb.append(i + 1).append(". ").append(record.orderId())
                        .append(" — ").append(record.status()).append('\n');
            }
            sb.append("\n回复订单号可查询详情；说「取消订单」可取消待支付订单。");
            sender.sendText(userId, sb.toString().trim());
            return true;
        }

        ObjectNode args = objectMapper.createObjectNode().put("orderId", explicitOrderId);
        McDonaldsOutcome outcome = orderService.call(userId, "query-order", args);
        if (outcome == null || !outcome.success()) {
            sender.sendText(userId, "查询失败：" + (outcome == null ? "无响应" : outcome.errorMessage()));
            return true;
        }
        String statusText = McDonaldsUserReplyFormatter.stripTechnicalNoise(outcome.text());
        contextMemory.updateMcDonaldsOrderStatus(userId, explicitOrderId, summarizeStatus(statusText));
        sender.sendText(userId, "【麦当劳订单 " + explicitOrderId + "】\n" + statusText);
        return true;
    }

    private void abandonPayment(String userId, ReplySender sender, McDonaldsSession session)
            throws IOException {
        abandonPaymentByOrderId(userId, sender, session.orderId());
        finishSession(userId, sender, null);
    }

    private void abandonPaymentByOrderId(String userId, ReplySender sender, String orderId)
            throws IOException {
        ObjectNode args = objectMapper.createObjectNode().put("orderId", orderId);
        McDonaldsOutcome cancel = orderService.call(userId, "cancel-order", args);
        McDonaldsOutcome query = orderService.call(userId, "query-order", args);
        String statusText = query.success()
                ? McDonaldsUserReplyFormatter.stripTechnicalNoise(query.text()) : query.errorMessage();

        if (cancel.success()) {
            contextMemory.updateMcDonaldsOrderStatus(userId, orderId, "已取消");
            sender.sendText(userId, "✅ 麦当劳订单已取消。\n订单号：" + orderId + "\n" + statusText);
            log.info("McDonalds 取消订单成功 userId={} orderId={}", userId, orderId);
            return;
        }

        contextMemory.updateMcDonaldsOrderStatus(userId, orderId, "已放弃支付");
        log.info("McDonalds cancel-order 不可用或失败 userId={} orderId={} err={}",
                userId, orderId, cancel.errorMessage());
        sender.sendText(userId, """
                已在对话中放弃支付。订单号 %s
                当前状态：%s
                若麦当劳 App 仍显示待支付，请在 App 内手动取消或等待超时失效。""".formatted(orderId, statusText));
    }

    private static Optional<String> parseOrderId(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = ORDER_ID_PATTERN.matcher(message);
        if (matcher.find()) {
            return Optional.of(matcher.group());
        }
        return Optional.empty();
    }

    private static String summarizeStatus(String text) {
        if (text == null || text.isBlank()) {
            return "未知";
        }
        if (text.contains("待支付")) {
            return "待支付";
        }
        if (text.contains("已取消") || text.contains("取消")) {
            return "已取消";
        }
        if (text.contains("已完成") || text.contains("已支付")) {
            return "已完成";
        }
        return text.length() > 24 ? text.substring(0, 24) : text;
    }

    private McDonaldsSession startBind(McDonaldsSession session) {
        return session.withState(McDonaldsSession.State.WAITING_BIND_PHONE, sessionStore.now());
    }

    private void sendFlowStart(ReplySender sender, String userId, McDonaldsIntent.Type intent)
            throws IOException {
        String text = switch (intent) {
            case BIND_COUPONS -> "准备领取麦麦省优惠券。回复「确认」开始领取。";
            case POINTS_REDEEM -> "积分兑换流程。请告诉我想兑换的商品名称。";
            case ORDER -> "开始麦当劳点餐。请选择：「外送」或「到店取餐」。";
            default -> "开始麦当劳服务。";
        };
        sender.sendText(userId, text);
    }

    private void finishSession(String userId, ReplySender sender, String message) throws IOException {
        sessionStore.clear(userId);
        if (message != null && !message.isBlank()) {
            sender.sendText(userId, message);
        }
        suspendStack.pop(userId).ifPresent(frame -> {
            try {
                sender.sendText(userId, "麦当劳流程已结束。您之前的任务还在："
                        + frame.summary() + "。可直接继续。");
            } catch (IOException e) {
                log.warn("恢复挂起提示发送失败: {}", e.getMessage());
            }
        });
    }

    private static boolean isConfirm(String msg) {
        if (msg == null) {
            return false;
        }
        String t = msg.trim().toLowerCase(Locale.ROOT);
        return CONFIRM_WORDS.stream().anyMatch(w -> t.equals(w.toLowerCase(Locale.ROOT)) || t.contains(w));
    }

    private static boolean isPaid(String msg) {
        if (msg == null) {
            return false;
        }
        return PAID_WORDS.stream().anyMatch(msg::contains);
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
