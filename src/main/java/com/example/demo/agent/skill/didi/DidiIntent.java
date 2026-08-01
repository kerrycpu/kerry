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

        if (state == DidiRideSession.State.WAITING_CAR_TYPE) {
            return parseCarType(trimmed).map(ignored -> Type.SELECT_CAR);
        }

        if (parseCarType(trimmed).isPresent() && state != DidiRideSession.State.WAITING_CAR_TYPE) {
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
                || state == DidiRideSession.State.WAITING_LOCATION_CONFIRM
                || state == DidiRideSession.State.WAITING_CANCEL_CONFIRM) {
            return true;
        }
        return detect(message, state).isPresent();
    }

    private static boolean isEstimateIntent(String trimmed, String lower) {
        if (isListOrdersIntent(trimmed) || isCancelIntent(trimmed) || isQueryIntent(trimmed)) {
            return false;
        }
        if (trimmed.contains("滴滴") || trimmed.contains("打车") || trimmed.contains("叫车")
                || trimmed.contains("网约车") || lower.contains("didi")) {
            return true;
        }
        return trimmed.contains("多少钱") || trimmed.contains("估价") || trimmed.contains("特惠快车");
    }

    private static boolean isListOrdersIntent(String trimmed) {
        if (containsMcdBrand(trimmed)) {
            return false;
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
                || trimmed.contains("取消网约车") || trimmed.contains("取消订单")) {
            return true;
        }
        if (trimmed.contains("不要叫") || trimmed.contains("不叫了") || trimmed.contains("不打了")) {
            return true;
        }
        return trimmed.contains("取消") && trimmed.contains("订单");
    }

    private static boolean mentionsDidiDomain(String trimmed) {
        return trimmed.contains("滴滴") || trimmed.contains("打车") || trimmed.contains("叫车")
                || trimmed.contains("网约车") || trimmed.contains("出租车")
                || trimmed.toLowerCase(Locale.ROOT).contains("didi");
    }

    private static boolean containsMcdBrand(String trimmed) {
        return trimmed.contains("麦当劳") || trimmed.contains("麦乐送") || trimmed.contains("金拱门");
    }

    /**
     * 是否为取消打车/订单类口语（供 WAITING_CAR_TYPE 等分支使用）。
     *
     * @param message 用户消息
     * @return true 表示用户想取消
     */
    public static boolean isCancelMessage(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        return isCancelIntent(message.trim());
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
        if (isCancelIntent(trimmed)) {
            return false;
        }
        return trimmed.contains("改成") || trimmed.contains("改为") || trimmed.contains("不对")
                || trimmed.contains("换") || trimmed.contains("不是")
                || (trimmed.contains("下车") && (trimmed.contains("改") || trimmed.contains("去")))
                || (trimmed.contains("上车") && trimmed.contains("改"));
    }

    private static boolean isQueryIntent(String trimmed) {
        return (trimmed.contains("查") || trimmed.contains("查询")) && trimmed.contains("订单");
    }
}
