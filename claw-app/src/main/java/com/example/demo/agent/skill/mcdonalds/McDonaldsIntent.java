package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.service.mcdonalds.McDonaldsCartState;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 麦当劳 Skill 意图识别（规则快路）。
 */
public final class McDonaldsIntent {

    private static final Pattern PHONE = Pattern.compile("^1\\d{10}$");
    private static final Pattern OTP = Pattern.compile("^\\d{6}$");
    private static final Pattern PHONE_IN_TEXT = Pattern.compile("(?<!\\d)(1\\d{10})(?!\\d)");
    private static final Pattern OTP_IN_TEXT = Pattern.compile("(?<!\\d)(\\d{6})(?!\\d)");
    private static final String USER_APPEND_MARKER = "[用户追加]";

    private McDonaldsIntent() {
    }

    /** 麦当劳子意图类型。 */
    public enum Type {
        ORDER,
        BIND_COUPONS,
        POINTS_REDEEM,
        BIND_ACCOUNT,
        /** 查单/取消订单（只读或取消，不重新点餐） */
        QUERY_ORDER
    }

    /**
     * 是否为麦当劳相关新意图（非进行中会话）。
     *
     * @param message 用户消息
     * @return 命中时返回意图类型
     */
    public static Optional<Type> detectNewIntent(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        String m = message.trim().toLowerCase(Locale.ROOT);
        // 先判只读：问优惠/活动 ≠ 领券/点餐
        if (isReadOnlyQuery(message)) {
            return Optional.empty();
        }
        // 领券需明确领取动作；单说「有什么优惠」算只读查询
        if (containsAny(m, "领券", "一键领", "麦麦省")
                || (containsAny(m, "领", "领取") && containsAny(m, "券", "优惠券"))) {
            return Optional.of(Type.BIND_COUPONS);
        }
        if (containsAny(m, "积分兑换", "积分换", "用积分")) {
            return Optional.of(Type.POINTS_REDEEM);
        }
        if (isOrderInquiry(message)) {
            return Optional.of(Type.QUERY_ORDER);
        }
        if (isOrderIntent(m) || isMcdProductMention(m)) {
            return Optional.of(Type.ORDER);
        }
        return Optional.empty();
    }

    /**
     * 进行中会话是否应 clear + 新开（点餐/领券），而非 continue。
     *
     * @param message 用户消息
     * @param state   当前麦当劳状态
     * @return true 表示新开
     */
    public static boolean isNewOrderRequest(String message, McDonaldsSession.State state) {
        if (message == null || message.isBlank() || state == null) {
            return false;
        }
        if (state == McDonaldsSession.State.IDLE || state == McDonaldsSession.State.DONE) {
            return false;
        }
        String m = message.trim();
        if (isReadOnlyQuery(m)) {
            return false;
        }
        boolean explicit = com.example.demo.agent.routing.SkillNewFlowSignals.explicitRestart(m);
        if (explicit) {
            Optional<Type> intent = detectNewIntent(m);
            if (intent.isPresent() && intent.get() != Type.QUERY_ORDER) {
                return true;
            }
            return containsAny(m.toLowerCase(Locale.ROOT), "点", "餐", "券", "麦当劳", "巨无霸", "麦辣");
        }
        // 进行中短答态：禁止 NEW（「外送」绝不能 clear + 重开点餐）
        // 显式「重新点…」已在上方 explicitRestart 处理
        if (state == McDonaldsSession.State.WAITING_ITEMS
                || state == McDonaldsSession.State.WAITING_STORE
                || state == McDonaldsSession.State.WAITING_SCENE
                || state == McDonaldsSession.State.WAITING_ADDRESS
                || state == McDonaldsSession.State.WAITING_ORDER_CONFIRM
                || state == McDonaldsSession.State.WAITING_PAYMENT
                || state == McDonaldsSession.State.WAITING_BIND_PHONE
                || state == McDonaldsSession.State.WAITING_BIND_OTP
                || state == McDonaldsSession.State.WAITING_BIND_TOKEN) {
            return false;
        }
        Optional<Type> intent = detectNewIntent(m);
        if (intent.isEmpty()) {
            return false;
        }
        Type t = intent.get();
        return t == Type.ORDER || t == Type.BIND_COUPONS || t == Type.POINTS_REDEEM;
    }

    /**
     * 是否为只读查询（走 Chat + {@code mcdonalds_query}，不进 Skill）。
     *
     * @param message 用户消息
     * @return true 表示应路由 chat
     */
    public static boolean isReadOnlyQuery(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String m = message.trim().toLowerCase(Locale.ROOT);
        // 明确领取/点餐动作时不算只读
        boolean claimCoupons = containsAny(m, "领券", "一键领")
                || (containsAny(m, "领", "领取") && containsAny(m, "券", "优惠券"));
        boolean orderAction = containsAny(m, "帮我点", "我要点", "下单", "来一份");
        if (containsAny(m, "活动日历", "麦麦日历", "营销活动", "有什么活动")) {
            return true;
        }
        // 「有什么优惠/促销」→ Chat + mcdonalds_query，禁止误进点餐
        if (!claimCoupons && !orderAction
                && containsAny(m, "优惠", "促销", "打折", "特价", "满减", "便宜", "活动")
                && (containsMcdBrand(m)
                || containsAny(m, "有什么", "哪些", "什么", "有没有"))) {
            return true;
        }
        if (containsAny(m, "营养", "热量", "卡路里")) {
            return true;
        }
        if (containsAny(m, "附近") && containsAny(m, "麦当劳", "麦乐送", "金拱门")) {
            return true;
        }
        if (containsAny(m, "门店", "店在哪") && containsAny(m, "麦当劳", "麦乐送", "金拱门")) {
            return true;
        }
        if (containsAny(m, "我的券", "我的优惠券", "有哪些券", "有什么券", "可领券")
                && !containsAny(m, "领券", "一键领")) {
            return true;
        }
        if (containsAny(m, "我的积分", "积分余额", "多少积分") && !containsAny(m, "兑换", "换")) {
            return true;
        }
        if (containsAny(m, "查订单", "订单状态", "订单进度") && containsAny(m, "麦当劳", "麦乐送", "金拱门")) {
            return true;
        }
        if (containsAny(m, "麦当劳", "麦乐送", "金拱门")
                && containsAny(m, "菜单") && !containsAny(m, "点", "买", "要", "来一份")) {
            return true;
        }
        if (m.equals("菜单") || m.equals("看看菜单") || m.equals("有什么吃的")) {
            return true;
        }
        return false;
    }

    /**
     * 是否为麦当劳查单/取消类口语（不含新开点餐）。
     *
     * @param message 用户消息
     * @return true 表示查单或取消已有订单
     */
    public static boolean isOrderInquiry(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String m = message.trim();
        String lower = m.toLowerCase(Locale.ROOT);
        // 明确打车域且无麦当劳品牌 → 不归麦当劳（避免「嘀嘀打车取消订单」误进）
        if (containsDidiBrand(lower) && !containsMcdBrand(lower)) {
            return false;
        }
        if (lower.equals("我的订单") || lower.equals("看看订单") || lower.equals("查订单")) {
            return true;
        }
        if (lower.contains("我的订单") || lower.contains("订单列表")) {
            return true;
        }
        if ((lower.contains("查") || lower.contains("查询")) && lower.contains("订单")) {
            return true;
        }
        if (lower.contains("订单状态") || lower.contains("订单进度")) {
            return true;
        }
        if (lower.contains("取消订单") || lower.contains("取消支付") || lower.contains("不要订单")) {
            return true;
        }
        return lower.contains("取消") && lower.contains("订单") && containsMcdBrand(lower);
    }

    /**
     * 是否为无品牌的模糊「取消订单」（需结合近期订单归属消歧）。
     *
     * @param message 用户消息
     * @return true 表示裸取消、无麦当劳/滴滴品牌
     */
    public static boolean isAmbiguousCancelOrder(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String lower = message.trim().toLowerCase(Locale.ROOT);
        if (containsMcdBrand(lower) || containsDidiBrand(lower)) {
            return false;
        }
        return lower.equals("取消订单") || lower.equals("取消支付") || lower.equals("不要订单");
    }

    /**
     * 是否明确提到麦当劳品牌。
     *
     * @param message 用户消息
     * @return true 含麦当劳相关词
     */
    public static boolean containsMcdBrand(String message) {
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return containsAny(lower, "麦当劳", "麦乐送", "金拱门", "mcd");
    }

    /**
     * 是否提到打车/滴滴域（含常见错别字「嘀嘀」）。
     *
     * @param message 用户消息
     * @return true 含打车相关词
     */
    public static boolean containsDidiBrand(String message) {
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return containsAny(lower, "滴滴", "嘀嘀", "打车", "叫车", "网约车", "出租车", "didi");
    }

    /**
     * 是否为取消麦当劳订单意图。
     *
     * @param message 用户消息
     * @return true 表示要取消订单/支付
     */
    public static boolean isCancelOrderInquiry(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String lower = message.trim().toLowerCase(Locale.ROOT);
        return lower.contains("取消订单") || lower.contains("取消支付")
                || lower.contains("不要订单") || lower.equals("取消");
    }

    /**
     * 是否为只读查询（走 Chat + {@code mcdonalds_query}，不进 Skill）。
     */
    public static boolean isPriceOrOrderQuery(String message) {
        if (message == null || message.isBlank() || isReadOnlyQuery(message)) {
            return false;
        }
        String m = message.trim().toLowerCase(Locale.ROOT);
        return isOrderIntent(m) || isMcdProductMention(m)
                || (containsAny(m, "麦当劳", "麦乐送", "金拱门")
                && containsAny(m, "多少钱", "价格", "菜单"));
    }

    /**
     * 校验手机号格式（支持合并消息中取最后一段或全文搜索）。
     *
     * @param text 用户输入
     * @return true 为 11 位手机号
     */
    public static boolean isPhone(String text) {
        return findPhone(text).isPresent();
    }

    /**
     * 从用户输入中提取 11 位手机号（含「[用户追加]」合并消息）。
     *
     * @param text 用户输入
     * @return 手机号；未找到时 empty
     */
    public static Optional<String> findPhone(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String last = lastUserSegment(text);
        if (PHONE.matcher(last).matches()) {
            return Optional.of(last);
        }
        Matcher matcher = PHONE_IN_TEXT.matcher(text);
        String found = null;
        while (matcher.find()) {
            found = matcher.group(1);
        }
        return found == null ? Optional.empty() : Optional.of(found);
    }

    /**
     * 校验 6 位验证码（支持合并消息）。
     *
     * @param text 用户输入
     * @return true 为 6 位数字
     */
    public static boolean isOtpCode(String text) {
        return findOtpCode(text).isPresent();
    }

    /**
     * 从用户输入中提取 6 位短信验证码。
     *
     * @param text 用户输入
     * @return 验证码；未找到时 empty
     */
    public static Optional<String> findOtpCode(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String last = lastUserSegment(text);
        if (OTP.matcher(last).matches()) {
            return Optional.of(last);
        }
        Matcher matcher = OTP_IN_TEXT.matcher(text);
        String found = null;
        while (matcher.find()) {
            found = matcher.group(1);
        }
        return found == null ? Optional.empty() : Optional.of(found);
    }

    /**
     * 是否像 MCP Token（启发式；优先取合并消息最后一段）。
     *
     * @param text 用户输入
     * @return true 可能为 Token
     */
    public static boolean looksLikeMcpToken(String text) {
        return findMcpToken(text).isPresent();
    }

    /**
     * 从用户输入中提取 MCP Token。
     *
     * @param text 用户输入
     * @return Token 文本；未找到时 empty
     */
    public static Optional<String> findMcpToken(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String last = lastUserSegment(text);
        if (last.length() >= 16 && !last.contains(" ")) {
            return Optional.of(last);
        }
        for (String line : text.split("\\R")) {
            String t = line.trim();
            if (t.length() >= 16 && !t.contains(" ") && !t.startsWith(USER_APPEND_MARKER)) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }

    /**
     * 取合并消息中最后一段用户追加内容；无标记时返回 trim 后全文。
     *
     * @param text 原始消息
     * @return 最后一段用户输入
     */
    public static String lastUserSegment(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        int idx = text.lastIndexOf(USER_APPEND_MARKER);
        if (idx >= 0) {
            return text.substring(idx + USER_APPEND_MARKER.length()).trim();
        }
        return text.trim();
    }

    private static boolean isOrderIntent(String m) {
        if (containsAny(m, "麦当劳", "麦乐送", "金拱门")
                && containsAny(m, "点", "买", "要", "来一份", "套餐", "外卖", "到店")) {
            return true;
        }
        return containsAny(m, "帮我点", "我要点", "来一个", "来一份")
                && isMcdProductMention(m);
    }

    /**
     * 进行中会话是否应暂停，把消息交给 Chat/其他 Skill 处理。
     *
     * @param message 用户消息
     * @param state   当前麦当劳会话状态
     * @return true 表示应退出麦当劳多轮
     */
    public static boolean shouldPauseForOtherTopic(String message, McDonaldsSession.State state) {
        if (message == null || message.isBlank() || state == null) {
            return false;
        }
        if (state == McDonaldsSession.State.IDLE || state == McDonaldsSession.State.DONE) {
            return false;
        }
        // 绑定/支付中的"防死循环"：只挡住绑定相关输入（手机号/验证码/确认），
        // 其他任何话题都允许退出，解决"卡在麦当劳出不来"问题
        if (state == McDonaldsSession.State.WAITING_PAYMENT
                || state == McDonaldsSession.State.WAITING_BIND_PHONE
                || state == McDonaldsSession.State.WAITING_BIND_OTP
                || state == McDonaldsSession.State.WAITING_BIND_TOKEN) {
            return !isBindingOrPaymentReply(message);
        }

        String m = message.trim();
        if (isExplicitCancel(m) || isExplicitConfirm(m)) {
            return false;
        }
        if (containsMcdBrand(m) || isMcdProductMention(m.toLowerCase(Locale.ROOT))) {
            return false;
        }
        if (isOrderingFlowReply(m, state)) {
            return false;
        }
        if (containsAny(m.toLowerCase(Locale.ROOT),
                "新闻", "汇报", "播报", "定时", "每天", "每周", "每月", "提醒", "闹钟", "schedule", "cron")) {
            return true;
        }
        if (containsAny(m.toLowerCase(Locale.ROOT),
                "天气", "气温", "下雨", "下雪")) {
            return true;
        }
        if (containsAny(m.toLowerCase(Locale.ROOT),
                "滴滴", "打车", "叫车", "出租车", "网约车")) {
            return true;
        }
        if (containsAny(m.toLowerCase(Locale.ROOT),
                "火车", "高铁", "机票", "航班", "出行规划", "旅游", "攻略", "行程",
                "日游", "出去玩", "去哪玩", "自由行")) {
            return true;
        }
        if (containsAny(m.toLowerCase(Locale.ROOT),
                "猎聘", "简历", "招聘", "快递", "物流", "翻译", "写代码", "编程")) {
            return true;
        }
        if (m.length() > 12 && !isLikelyShortFoodName(m)) {
            return true;
        }
        return false;
    }

    private static boolean isExplicitCancel(String m) {
        return "取消".equals(m) || "算了".equals(m) || "不用了".equals(m);
    }

    private static boolean isExplicitConfirm(String m) {
        return containsAny(m, "确认下单", "我已支付", "就这些", "确认");
    }

    /**
     * 是否为麦当劳进行中流程的自然回复（选序号、选餐、确认等）。
     *
     * @param message   用户消息
     * @param stateName 会话状态名
     * @return true 表示应 continue_mcdonalds
     */
    public static boolean isActiveFlowReply(String message, String stateName) {
        if (message == null || message.isBlank()) {
            return false;
        }
        McDonaldsSession.State state = parseSessionState(stateName);
        if (state == McDonaldsSession.State.IDLE || state == McDonaldsSession.State.DONE) {
            return false;
        }
        if (state == McDonaldsSession.State.WAITING_BIND_PHONE
                || state == McDonaldsSession.State.WAITING_BIND_OTP
                || state == McDonaldsSession.State.WAITING_BIND_TOKEN) {
            return !shouldPauseForOtherTopic(message, state);
        }
        return isOrderingFlowReply(message.trim(), state);
    }

    private static McDonaldsSession.State parseSessionState(String stateName) {
        if (stateName == null || stateName.isBlank()) {
            return McDonaldsSession.State.IDLE;
        }
        try {
            return McDonaldsSession.State.valueOf(stateName);
        } catch (IllegalArgumentException e) {
            return McDonaldsSession.State.IDLE;
        }
    }

    private static boolean isOrderingFlowReply(String m, McDonaldsSession.State state) {
        String t = m.trim();
        if (com.example.demo.agent.routing.SkillNewFlowSignals.explicitRestart(t)) {
            return false;
        }
        if (t.equals("菜单") || t.contains("有什么") || t.contains("卖什么")) {
            return true;
        }
        if (McDonaldsCartState.isDoneSelecting(t)) {
            return true;
        }
        if (state == McDonaldsSession.State.WAITING_SCENE
                && (t.contains("外送") || t.contains("到店") || t.contains("自取"))) {
            return true;
        }
        if (t.matches("^[1-9]\\d*$") && t.length() <= 2) {
            return true;
        }
        return t.length() <= 8 && isLikelyShortFoodName(t);
    }

    private static boolean isLikelyShortFoodName(String m) {
        if (m == null || m.isBlank() || m.length() > 20) {
            return false;
        }
        String lower = m.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "新闻", "汇报", "天气", "滴滴", "火车", "每天", "定时")) {
            return false;
        }
        return true;
    }

    private static boolean isMcdProductMention(String m) {
        // 只保留麦当劳专属产品名，剔除"咖啡""可乐"等通用词，避免劫持其他工具的路由
        return containsAny(m, "麦辣", "巨无霸", "麦乐鸡", "薯条", "麦旋风", "板烧", "麦满分",
                "麦咖啡", "开心乐园", "麦辣鸡腿堡", "麦麦", "麦乐送", "金拱门");
    }

    /**
     * 是否仍与绑定/支付流程相关（手机号 / 验证码 / 确认 / Token）。
     * 不匹配时允许退出当前 Skill 会话，解决"卡死"问题。
     */
    private static boolean isBindingOrPaymentReply(String message) {
        if (message == null || message.isBlank()) return false;
        String m = message.trim();
        // 手机号（11位纯数字，或夹在追加文案中）
        if (m.matches("\\d{11}") || m.matches("(?s).*1\\d{10}.*")) return true;
        // 验证码（4-6位数字）
        if (m.matches("\\d{4,6}")) return true;
        // 确认类回复
        if (isExplicitConfirm(m)) return true;
        // Token 长度（64位hex）
        if (m.matches("[A-Za-z0-9]{64}")) return true;
        // 支付确认
        if (containsAny(m, "支付", "付款", "买单", "结账")) return true;
        return false;
    }

    private static boolean containsAny(String text, String... keywords) {
        for (String k : keywords) {
            if (text.contains(k)) {
                return true;
            }
        }
        return false;
    }
}
