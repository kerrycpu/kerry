package com.example.demo.agent.skill.didi;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 滴滴 Skill 辅助解析（车型/订单号/取消口语）；新消息入口路由见 {@link DidiIntentClassifier}。
 */
public final class DidiIntent {

    private static final List<String> CAR_TYPES = List.of("特惠快车", "豪华车", "专车", "快车", "拼车");

    private static final Pattern ORDER_ID_PATTERN = Pattern.compile(
            "[A-Za-z0-9]{10,}|DD\\d+|订单号[：:]\\s*(\\S+)");

    private DidiIntent() {
    }

    /**
     * 用户意图枚举。
     */
    public enum Type {
        /** 估价 */
        ESTIMATE,
        /** 选择车型下单 */
        SELECT_CAR,
        /** 列出 session 全部订单 */
        LIST_ORDERS,
        /** 查询指定订单 */
        QUERY,
        /** 取消订单（需二次确认） */
        CANCEL
    }

    /**
     * 上下车点确认态下的关闭分类（白名单 CONTINUE；OTHER 必须让出路由）。
     */
    public enum LocationConfirmKind {
        /** 确认 POI，进入估价 */
        CONFIRM,
        /** 放弃本次叫车 */
        ABORT,
        /** 明确改点口语（下车点改为…） */
        CORRECT,
        /** 短句地名，默认改下车点 */
        PLACE,
        /** 非本步回答，应 YIELD / SWITCH */
        OTHER
    }

    /**
     * 将确认态消息归入关闭续聊表分类。
     *
     * @param message 用户消息
     * @return 分类；空消息为 OTHER
     */
    public static LocationConfirmKind classifyLocationConfirm(String message) {
        if (message == null || message.isBlank()) {
            return LocationConfirmKind.OTHER;
        }
        String trimmed = message.trim();
        if (isNewRideRequest(trimmed)) {
            return LocationConfirmKind.OTHER;
        }
        if (isAbortPendingRide(trimmed) || isCancelMessage(trimmed)) {
            return LocationConfirmKind.ABORT;
        }
        if (isConfirmMessage(trimmed)) {
            return LocationConfirmKind.CONFIRM;
        }
        if (looksLikeMcdOrder(trimmed) || isMcdSceneReply(trimmed)) {
            return LocationConfirmKind.OTHER;
        }
        if (isLocationCorrection(trimmed)
                || extractCorrectedDestination(trimmed).isPresent()
                || extractCorrectedOrigin(trimmed).isPresent()) {
            return LocationConfirmKind.CORRECT;
        }
        if (isLikelyPlaceReply(trimmed)) {
            return LocationConfirmKind.PLACE;
        }
        return LocationConfirmKind.OTHER;
    }

    /**
     * 识别用户消息意图；无匹配时 empty。
     *
     * @param message 用户消息
     * @param state   当前会话状态；无会话时传 null
     * @return 意图类型
     */
    public static Optional<Type> detect(String message, DidiRideSession.State state) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        String trimmed = message.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);

        if (state == DidiRideSession.State.WAITING_CAR_TYPE
                || state == DidiRideSession.State.ESTIMATE_LIMITED) {
            return parseCarType(trimmed).map(ignored -> Type.SELECT_CAR);
        }

        if (parseCarType(trimmed).isPresent()
                && state != DidiRideSession.State.WAITING_CAR_TYPE
                && state != DidiRideSession.State.ESTIMATE_LIMITED) {
            return Optional.empty();
        }

        if (isListOrdersIntent(trimmed)) {
            return Optional.of(Type.LIST_ORDERS);
        }
        if (isCancelIntent(trimmed)) {
            return Optional.of(Type.CANCEL);
        }
        if (isQueryIntent(trimmed)) {
            return Optional.of(Type.QUERY);
        }
        if (isEstimateIntent(trimmed, lower)) {
            return Optional.of(Type.ESTIMATE);
        }
        return Optional.empty();
    }

    /**
     * 从消息中解析车型名。
     *
     * @param message 用户消息
     * @return 车型；无法识别时 empty
     */
    public static Optional<String> parseCarType(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        String trimmed = message.trim();
        for (String carType : CAR_TYPES) {
            if (trimmed.equals(carType) || trimmed.contains(carType)) {
                return Optional.of(carType);
            }
        }
        return Optional.empty();
    }

    /**
     * 从消息中提取订单号。
     *
     * @param message 用户消息
     * @return 订单号；无则 empty
     */
    public static Optional<String> parseOrderId(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = ORDER_ID_PATTERN.matcher(message);
        if (matcher.find()) {
            String group = matcher.groupCount() >= 1 && matcher.group(1) != null
                    ? matcher.group(1) : matcher.group();
            if (group.startsWith("订单号")) {
                return Optional.empty();
            }
            return Optional.of(group.trim());
        }
        return Optional.empty();
    }

    /**
     * 是否应由此 Skill 接管（含进行中会话）。
     *
     * @param message 用户消息
     * @param state   当前状态；无会话时 null
     * @return true 表示 DidiSkillExecutor 应处理
     */
    public static boolean shouldHandle(String message, DidiRideSession.State state) {
        if (state == DidiRideSession.State.WAITING_CAR_TYPE
                || state == DidiRideSession.State.ESTIMATE_LIMITED
                || state == DidiRideSession.State.WAITING_ORDER_CONFIRM
                || state == DidiRideSession.State.WAITING_ROUTE_SLOTS
                || state == DidiRideSession.State.WAITING_LOCATION_CONFIRM
                || state == DidiRideSession.State.WAITING_CANCEL_CONFIRM) {
            return true;
        }
        return detect(message, state).isPresent();
    }

    /**
     * 是否为进行中滴滴流程的确定性续聊（确认/取消/车型/改点/车型追问）。
     *
     * @param message 用户消息
     * @param state   当前状态
     * @return true 应 continue_didi
     */
    public static boolean isActiveFlowReply(String message, DidiRideSession.State state) {
        if (message == null || message.isBlank() || state == null) {
            return false;
        }
        String trimmed = message.trim();
        // 新开打车不归续聊表（由路由层 ENTER + clear）
        return switch (state) {
            case WAITING_ROUTE_SLOTS -> isAbortPendingRide(trimmed)
                    || isConfirmMessage(trimmed)
                    || isListOrCancelOrderPhrase(trimmed)
                    || isLikelyPlaceReply(trimmed);
            case WAITING_LOCATION_CONFIRM ->
                    classifyLocationConfirm(trimmed) != LocationConfirmKind.OTHER;
            case WAITING_CAR_TYPE, ESTIMATE_LIMITED -> isCancelMessage(trimmed)
                    || parseCarType(trimmed).isPresent()
                    || isCarTypeMetaQuestion(trimmed)
                    || isLocationCorrection(trimmed)
                    || isConfirmMessage(trimmed);
            case WAITING_ORDER_CONFIRM -> isConfirmMessage(trimmed)
                    || isCancelMessage(trimmed)
                    || isReselectCarTypeMessage(trimmed)
                    || parseCarType(trimmed).isPresent()
                    || isLocationCorrection(trimmed);
            case WAITING_CANCEL_CONFIRM -> isConfirmMessage(trimmed) || isCancelMessage(trimmed)
                    || "取消".equals(trimmed) || "不取消".equals(trimmed);
            default -> false;
        };
    }

    /**
     * 是否要求退回选车型列表（非直接说车型名）。
     *
     * @param message 用户消息
     * @return true 表示换车型/重选
     */
    public static boolean isReselectCarTypeMessage(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String t = message.trim();
        return t.equals("换车型") || t.equals("重选") || t.equals("重选车型")
                || t.equals("重新选") || t.equals("重新选车型")
                || t.contains("换车型") || t.contains("重选车型");
    }

    /**
     * 是否放弃本次补槽/待下单叫车（非取消已有订单）。
     *
     * <p>覆盖恢复挂起后口语：也取消、选车取消等；含「订单」的取消留给查单/消单流程。</p>
     *
     * @param message 用户消息
     * @return true 表示放弃当前打车流程
     */
    public static boolean isAbortPendingRide(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String t = message.trim();
        if (containsMcdBrand(t)) {
            return false;
        }
        // 取消已有订单：交给 CANCEL，不当作放弃待下单
        if (t.contains("订单") || t.contains("支付")) {
            return false;
        }
        if (t.contains("取消叫车") || t.contains("取消打车") || t.contains("取消交车")
                || t.contains("不打了") || t.contains("不叫了") || t.contains("不要叫")
                || t.equals("算了") || t.equals("不用了") || t.equals("不要了")
                || t.equals("取消") || t.equals("也取消") || t.equals("取消吧")
                || t.equals("选车取消") || t.equals("取消选车")) {
            return true;
        }
        // 泛化：含「取消」的短口语（如「给我取消」「先取消」）
        return t.contains("取消");
    }

    /**
     * 是否为查单/取消已有订单话术（补槽态应优先切换，勿当作出发地）。
     *
     * @param message 用户消息
     * @return true 表示查单或取消订单
     */
    public static boolean isListOrCancelOrderPhrase(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String t = message.trim();
        if (isListOrdersIntent(t) || isCancelIntent(t) || isQueryIntent(t)) {
            return true;
        }
        return (t.contains("订单") || t.contains("查单"))
                && (mentionsDidiDomain(t) || t.contains("查") || t.contains("取消"));
    }

    /**
     * 补槽态下是否像在回答地名（短句地址）。
     *
     * @param message 用户消息
     * @return true 表示可当作出发地/目的地补全
     */
    public static boolean isLikelyPlaceReply(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String t = message.trim();
        if (t.length() < 2 || t.length() > 40) {
            return false;
        }
        if (isAbortPendingRide(t) || isConfirmMessage(t) || isListOrCancelOrderPhrase(t)
                || isReselectCarTypeMessage(t) || parseCarType(t).isPresent()
                || isNewRideRequest(t)) {
            return false;
        }
        if (containsMcdBrand(t) || looksLikeMcdOrder(t)
                || isMcdSceneReply(t)
                || t.contains("旅游") || t.contains("攻略") || t.contains("规划")) {
            return false;
        }
        return true;
    }

    /**
     * 是否为麦当劳就餐方式短答（禁止当地名 / 改点）。
     *
     * @param trimmed 已 trim 消息
     * @return true 表示外送/到店类
     */
    public static boolean isMcdSceneReply(String trimmed) {
        if (trimmed == null || trimmed.isBlank()) {
            return false;
        }
        String t = trimmed.trim();
        return t.equals("外送") || t.equals("到店") || t.equals("到店取餐") || t.equals("自取")
                || t.equals("堂食") || t.equals("麦乐送")
                || t.contains("外送") || t.contains("到店取餐");
    }

    /**
     * 是否像麦当劳点餐话术（避免确认态/补槽态误当地名）。
     *
     * @param trimmed 已 trim 的用户消息
     * @return true 表示应让出给麦当劳/LLM
     */
    public static boolean looksLikeMcdOrder(String trimmed) {
        if (trimmed == null || trimmed.isBlank()) {
            return false;
        }
        String t = trimmed.trim();
        if (containsMcdBrand(t)) {
            return t.contains("点") || t.contains("买") || t.contains("要") || t.contains("外卖");
        }
        return t.contains("麦辣") || t.contains("巨无霸") || t.contains("麦乐鸡")
                || t.contains("板烧") || t.contains("麦满分") || t.contains("麦旋风")
                || t.contains("开心乐园") || t.startsWith("点个") || t.startsWith("点一份")
                || t.startsWith("来一份");
    }

    /**
     * 是否为确认类短答。
     *
     * @param message 用户消息
     * @return true 表示确认
     */
    public static boolean isConfirmMessage(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String t = message.trim().toLowerCase(Locale.ROOT);
        return t.equals("确认") || t.equals("确认。") || t.equals("对") || t.equals("是的")
                || t.equals("好") || t.equals("好的") || t.equals("可以") || t.equals("行")
                || t.equals("没错") || t.equals("嗯") || t.equals("对的") || t.equals("yes")
                || t.equals("ok") || t.equals("okay") || t.equals("y") || t.equals("1")
                || t.equals("确认叫车") || t.equals("就这个");
    }

    /**
     * 是否在追问车型/选车（非新开单）。
     *
     * @param message 用户消息
     * @return true 表示车型元问题
     */
    public static boolean isCarTypeMetaQuestion(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String m = message.trim();
        if (!(m.contains("车型") || m.contains("车种") || m.contains("什么车")
                || m.contains("哪种车") || m.contains("哪些车") || m.contains("选车"))) {
            return false;
        }
        return m.contains("没有") || m.contains("怎么") || m.contains("如何")
                || m.contains("吗") || m.contains("呢") || m.contains("？") || m.contains("?");
    }

    /**
     * 是否为进行中会话内的新打车请求（应 clear + ENTER，非 continue）。
     *
     * @param message 用户消息
     * @return true 表示新打车
     */
    public static boolean isNewRideRequest(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String m = message.trim();
        if (isConfirmMessage(m) || isCancelMessage(m) || isCarTypeMetaQuestion(m)
                || isReselectCarTypeMessage(m) || isListOrCancelOrderPhrase(m)
                || isAbortPendingRide(m)) {
            return false;
        }
        if (parseCarType(m).isPresent() && m.length() <= 6) {
            return false;
        }
        if (m.startsWith("怎么") || m.startsWith("为什么")) {
            return false;
        }
        // 显式换单 + 打车域
        if (com.example.demo.agent.routing.SkillNewFlowSignals.explicitRestart(m)
                && (m.contains("打车") || m.contains("叫车") || m.contains("滴滴")
                || m.contains("去") || m.contains("到") || m.startsWith("从"))) {
            return true;
        }
        boolean hasDir = m.contains("去") || m.contains("到") || m.startsWith("从");
        if (!hasDir || m.length() < 5) {
            return false;
        }
        // 叫车意图，或「帮我去机场」类在打车会话中视为新路线
        if (m.contains("打车") || m.contains("叫车") || m.contains("帮我叫") || m.contains("帮我打")
                || m.contains("滴滴")) {
            return true;
        }
        // 有方向词且足够具体（如「去机场」「从城站到萧山」），非纯改点口语
        if (isLocationCorrection(m) && !m.contains("打车") && !m.contains("叫车")) {
            return false;
        }
        return m.length() >= 6 && (m.contains("机场") || m.contains("火车站") || m.contains("站")
                || m.contains("到") && m.contains("从"));
    }

    private static boolean isEstimateIntent(String trimmed, String lower) {
        if (isListOrdersIntent(trimmed) || isCancelIntent(trimmed) || isQueryIntent(trimmed)) {
            return false;
        }
        if (trimmed.contains("滴滴") || trimmed.contains("嘀嘀") || trimmed.contains("打车")
                || trimmed.contains("叫车") || trimmed.contains("网约车") || lower.contains("didi")) {
            return true;
        }
        return trimmed.contains("多少钱") || trimmed.contains("估价") || trimmed.contains("特惠快车");
    }

    private static boolean isListOrdersIntent(String trimmed) {
        if (containsMcdBrand(trimmed)) {
            return false;
        }
        // 「帮我查滴滴订单」「查一下叫车订单」等
        if (trimmed.contains("订单")
                && (trimmed.contains("查") || trimmed.contains("看看") || trimmed.contains("有没有")
                || trimmed.contains("我的"))
                && (mentionsDidiDomain(trimmed) || trimmed.contains("叫车"))) {
            return true;
        }
        if (trimmed.equals("我的订单") || trimmed.equals("看看订单") || trimmed.equals("查订单")) {
            return false;
        }
        if (trimmed.contains("有没有") && trimmed.contains("订单")) {
            return mentionsDidiDomain(trimmed);
        }
        if (!trimmed.contains("订单")) {
            return false;
        }
        return mentionsDidiDomain(trimmed)
                && (trimmed.contains("多少") || trimmed.contains("几个")
                || trimmed.contains("已完成") || trimmed.contains("未完成")
                || trimmed.contains("进行中") || trimmed.contains("我的订单"));
    }

    private static boolean isCancelIntent(String trimmed) {
        if (containsMcdBrand(trimmed)) {
            return false;
        }
        if (trimmed.equals("取消订单") || trimmed.equals("取消支付")) {
            return false;
        }
        if (trimmed.contains("取消叫车") || trimmed.contains("取消交车")
                || trimmed.contains("取消打车") || trimmed.contains("取消滴滴")
                || trimmed.contains("取消嘀嘀") || trimmed.contains("取消网约车")
                || trimmed.contains("取消订单")) {
            return true;
        }
        if (trimmed.contains("不要叫") || trimmed.contains("不叫了") || trimmed.contains("不打了")) {
            return true;
        }
        return trimmed.contains("取消") && trimmed.contains("订单");
    }

    /**
     * 是否为无品牌的模糊「取消订单」（需结合近期滴滴订单消歧）。
     *
     * @param message 用户消息
     * @return true 表示裸取消、无麦当劳品牌
     */
    public static boolean isAmbiguousCancelOrder(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String trimmed = message.trim();
        if (containsMcdBrand(trimmed) || mentionsDidiDomain(trimmed)) {
            return false;
        }
        return trimmed.equals("取消订单") || trimmed.equals("取消支付") || trimmed.equals("不要订单");
    }

    private static boolean mentionsDidiDomain(String trimmed) {
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return trimmed.contains("滴滴") || trimmed.contains("嘀嘀") || trimmed.contains("打车")
                || trimmed.contains("叫车") || trimmed.contains("网约车") || trimmed.contains("出租车")
                || lower.contains("didi");
    }

    private static boolean containsMcdBrand(String trimmed) {
        return trimmed.contains("麦当劳") || trimmed.contains("麦乐送") || trimmed.contains("金拱门");
    }

    /**
     * 是否为取消打车/放弃待下单/取消已有订单类口语（供 WAITING_CAR_TYPE 等分支使用）。
     *
     * <p>合并 {@link #isCancelIntent} 与 {@link #isAbortPendingRide}，避免选车态只认「取消叫车」。</p>
     *
     * @param message 用户消息
     * @return true 表示用户想取消或放弃本次叫车
     */
    public static boolean isCancelMessage(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String trimmed = message.trim();
        return isCancelIntent(trimmed) || isAbortPendingRide(trimmed);
    }

    /**
     * 是否为纠正上下车点口语（WAITING_LOCATION_CONFIRM 使用）。
     *
     * @param message 用户消息
     * @return true 表示用户想修改 POI
     */
    public static boolean isLocationCorrection(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String trimmed = message.trim();
        if (isCancelIntent(trimmed) || isConfirmMessage(trimmed) || looksLikeMcdOrder(trimmed)) {
            return false;
        }
        if (trimmed.contains("改成") || trimmed.contains("改为") || trimmed.contains("不对")
                || trimmed.contains("换") || trimmed.contains("不是")
                || trimmed.contains("错了") || trimmed.contains("搞错")) {
            return true;
        }
        // 「下车点为杭州萧山机场」「目的地是萧山机场」「上车改成城站」
        if (trimmed.contains("下车点") || trimmed.contains("上车点")
                || trimmed.contains("目的地") || trimmed.contains("出发地")
                || trimmed.contains("下车") || trimmed.contains("上车")) {
            return trimmed.length() >= 4;
        }
        return false;
    }

    /**
     * 从改点话术中规则提取新目的地（不依赖 LLM）。
     *
     * @param message 用户消息
     * @return 新目的地；无法解析时 empty
     */
    public static Optional<String> extractCorrectedDestination(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        String t = message.trim();
        String[] patterns = {
                "下车点改为", "下车点改成", "下车点换成",
                "下车点为", "下车点是", "下车点：", "下车点:",
                "下车为", "下车是", "下车改成", "下车改为", "下车换成",
                "目的地为", "目的地是", "目的地：", "目的地:",
                "改成", "改为", "换成"
        };
        for (String p : patterns) {
            int idx = t.indexOf(p);
            if (idx >= 0) {
                // 「改成」仅在含下车/目的地语境时采用，避免误伤
                if (("改成".equals(p) || "改为".equals(p) || "换成".equals(p))
                        && !(t.contains("下车") || t.contains("目的地") || t.contains("终点"))) {
                    continue;
                }
                String rest = t.substring(idx + p.length()).trim();
                rest = stripTrailingPunct(rest);
                if (rest.length() >= 2) {
                    return Optional.of(rest);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * 从改点话术中规则提取新出发地。
     *
     * @param message 用户消息
     * @return 新出发地；无法解析时 empty
     */
    public static Optional<String> extractCorrectedOrigin(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        String t = message.trim();
        String[] patterns = {
                "上车点为", "上车点是", "上车点：", "上车点:",
                "上车为", "上车是", "上车改成", "上车改为", "上车换成",
                "出发地为", "出发地是", "出发地：", "出发地:"
        };
        for (String p : patterns) {
            int idx = t.indexOf(p);
            if (idx >= 0) {
                String rest = t.substring(idx + p.length()).trim();
                rest = stripTrailingPunct(rest);
                if (rest.length() >= 2) {
                    return Optional.of(rest);
                }
            }
        }
        return Optional.empty();
    }

    private static String stripTrailingPunct(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.replaceAll("[。．！!？?，,；;]+$", "").trim();
    }

    private static boolean isQueryIntent(String trimmed) {
        return (trimmed.contains("查") || trimmed.contains("查询")) && trimmed.contains("订单");
    }
}
