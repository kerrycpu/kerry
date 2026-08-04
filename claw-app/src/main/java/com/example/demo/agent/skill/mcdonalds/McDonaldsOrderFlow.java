package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.service.mcdonalds.McDonaldsOrderContext;

import com.example.demo.service.mcdonalds.McDonaldsMealOption;

import com.example.demo.service.mcdonalds.McDonaldsCartItem;

import com.example.demo.service.mcdonalds.McDonaldsCartState;

import com.example.demo.service.mcdonalds.DeliveryAddressRequest;
import com.example.demo.service.mcdonalds.McDonaldsMcpParsers;
import com.example.demo.service.mcdonalds.McDonaldsOrderService;
import com.example.demo.service.mcdonalds.McDonaldsOutcome;
import com.example.demo.service.mcdonalds.McDonaldsUserReplyFormatter;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 麦当劳点餐主流程：选店、选品、算价、下单。
 */
@Component
public class McDonaldsOrderFlow {

    private final McDonaldsOrderService orderService;
    private final McDonaldsChoiceResolver choiceResolver;
    private final ObjectMapper objectMapper;

    /**
     * @param orderService   写操作 MCP
     * @param choiceResolver 自然语言选项解析
     * @param objectMapper   JSON
     */
    public McDonaldsOrderFlow(
            McDonaldsOrderService orderService,
            McDonaldsChoiceResolver choiceResolver,
            ObjectMapper objectMapper) {
        this.orderService = orderService;
        this.choiceResolver = choiceResolver;
        this.objectMapper = objectMapper;
    }

    /**
     * 处理外送地址与配送门店选择（WAITING_ADDRESS）。
     *
     * @param userId  用户 ID
     * @param msg     用户消息
     * @param session 当前会话
     * @param now     时间戳
     * @return 步骤结果
     */
    public FlowStep handleAddressFlow(String userId, String msg, McDonaldsSession session, long now) {
        McDonaldsCartState cart = McDonaldsCartState.fromJson(session.cartJson(), objectMapper);

        if (!cart.stores().isEmpty()) {
            int storeIdx = resolveStoreChoice(msg, cart.stores());
            if (storeIdx < 0) {
                return new FlowStep(session, formatStoreList(cart.stores()) + "\n请直接说门店名或序号。");
            }
            McDonaldsCartState.StoreOption store = cart.stores().get(storeIdx - 1);
            McDonaldsSession next = session
                    .withStore(store.storeCode(), store.beCode(), 2, now)
                    .withCartJson(cart.withStores(List.of()).toJson(objectMapper), now)
                    .withState(McDonaldsSession.State.WAITING_ITEMS, now);
            try {
                return loadMenuAndPromptItems(userId, next, cart.withStores(List.of()), now);
            } catch (IOException e) {
                return new FlowStep(session, "加载菜单失败：" + e.getMessage());
            }
        }

        if (cart.addresses().isEmpty() && !cart.addressListLoaded()) {
            McDonaldsOutcome listed = orderService.call(userId, "delivery-query-addresses", objectMapper.createObjectNode());
            if (!listed.success()) {
                return new FlowStep(session, "获取地址失败：" + listed.errorMessage());
            }
            String display = McDonaldsUserReplyFormatter.stripTechnicalNoise(listed.text());
            List<McDonaldsCartState.AddressOption> addresses =
                    McDonaldsMcpParsers.parseAddresses(listed.rawJson(), display, objectMapper);
            cart = cart.withAddresses(addresses).withAddressListLoaded(true);
            if (addresses.isEmpty()) {
                return new FlowStep(session.withCartJson(cart.toJson(objectMapper), now),
                        (display == null || display.isBlank() ? "暂无配送地址。" : display)
                                + "\n若需新建，直接说「新建地址」并描述：城市、联系人、手机号、地址、门牌号。");
            }
            return new FlowStep(session.withCartJson(cart.toJson(objectMapper), now),
                    formatAddressList(addresses) + "\n请直接说地址名或序号；也可说「新建地址」。");
        }

        if (cart.addresses().isEmpty()) {
            Optional<FlowStep> created = tryCreateAddressFromMessage(userId, msg, session, cart, now);
            if (created.isPresent()) {
                return created.get();
            }
            return new FlowStep(session,
                    "未能识别可选地址。请说「新建地址」并描述收货信息，或说「取消」改选到店取餐。");
        }

        Optional<FlowStep> created = tryCreateAddressFromMessage(userId, msg, session, cart, now);
        if (created.isPresent()) {
            return created.get();
        }

        int addrIdx = resolveAddressChoice(msg, cart.addresses());
        if (addrIdx < 0) {
            return new FlowStep(session, "没太听懂选哪个地址，请再说一次地址名或序号（1-"
                    + cart.addresses().size() + "）。");
        }
        McDonaldsCartState.AddressOption chosen = cart.addresses().get(addrIdx - 1);
        McDonaldsOutcome storesOutcome = orderService.queryDeliveryStores(userId, chosen.addressId());
        if (!storesOutcome.success()) {
            return new FlowStep(session, "查询配送门店失败：" + storesOutcome.errorMessage());
        }
        List<McDonaldsCartState.StoreOption> stores =
                McDonaldsMcpParsers.parseStores(storesOutcome.rawJson(), storesOutcome.text(), objectMapper);
        if (stores.isEmpty()) {
            return new FlowStep(session, "该地址暂无可配送门店，请换地址或选到店取餐。");
        }
        cart = cart.withStores(stores);
        McDonaldsSession next = session
                .withAddressId(chosen.addressId(), now)
                .withCartJson(cart.toJson(objectMapper), now);
        return new FlowStep(next, formatStoreList(stores) + "\n请直接说门店名或序号。");
    }

    private Optional<FlowStep> tryCreateAddressFromMessage(
            String userId, String msg, McDonaldsSession session, McDonaldsCartState cart, long now) {
        if (!choiceResolver.looksLikeNewAddressIntent(msg)) {
            if (msg != null && msg.contains("新建")) {
                return Optional.of(new FlowStep(session,
                        "好的，请一次性告诉我：城市、联系人、手机号、详细地址和门牌号。"));
            }
            return Optional.empty();
        }
        Optional<McDonaldsChoiceResolver.NewAddress> extracted = choiceResolver.extractNewAddress(msg);
        if (extracted.isEmpty()) {
            if (msg != null && msg.contains("新建")) {
                return Optional.of(new FlowStep(session,
                        "请补充完整收货信息：城市、联系人、手机号、地址、门牌号。"));
            }
            return Optional.empty();
        }
        McDonaldsChoiceResolver.NewAddress na = extracted.get();
        McDonaldsOutcome created = orderService.createDeliveryAddress(userId, new DeliveryAddressRequest(
                na.city(), na.contactName(), na.phone(), na.address(), na.addressDetail()));
        if (!created.success()) {
            return Optional.of(new FlowStep(session, "新建地址失败：" + created.errorMessage()));
        }
        McDonaldsOutcome listed = orderService.call(userId, "delivery-query-addresses", objectMapper.createObjectNode());
        if (!listed.success()) {
            return Optional.of(new FlowStep(session, "地址已创建，但刷新列表失败：" + listed.errorMessage()));
        }
        String display = McDonaldsUserReplyFormatter.stripTechnicalNoise(listed.text());
        List<McDonaldsCartState.AddressOption> addresses =
                McDonaldsMcpParsers.parseAddresses(listed.rawJson(), display, objectMapper);
        McDonaldsCartState refreshed = cart.withAddresses(addresses).withAddressListLoaded(true);
        McDonaldsSession next = session.withCartJson(refreshed.toJson(objectMapper), now);
        if (addresses.isEmpty()) {
            return Optional.of(new FlowStep(next, "地址已创建。请再说一次想用的地址。"));
        }
        return Optional.of(new FlowStep(next,
                "地址已创建。\n" + formatAddressList(addresses) + "\n请直接说地址名或序号。"));
    }

    private int resolveAddressChoice(String msg, List<McDonaldsCartState.AddressOption> addresses) {
        List<String> labels = addresses.stream()
                .map(McDonaldsCartState.AddressOption::fullAddress)
                .collect(Collectors.toList());
        return choiceResolver.resolveChoiceIndex(msg, labels, "选择配送地址");
    }

    private int resolveStoreChoice(String msg, List<McDonaldsCartState.StoreOption> stores) {
        List<String> labels = stores.stream()
                .map(McDonaldsCartState.StoreOption::storeName)
                .collect(Collectors.toList());
        return choiceResolver.resolveChoiceIndex(msg, labels, "选择麦当劳门店");
    }

    private int resolveMealChoice(String msg, List<McDonaldsMealOption> options) {
        List<String> labels = options.stream()
                .map(McDonaldsMealOption::name)
                .collect(Collectors.toList());
        return choiceResolver.resolveChoiceIndex(msg, labels, "选择餐品");
    }

    /**
     * 处理到店选门店。
     */
    public FlowStep handleStoreSelection(String userId, String msg, McDonaldsSession session, long now) {
        try {
            return handleStoreSelectionInternal(userId, msg, session, now);
        } catch (IOException e) {
            return new FlowStep(session, "选店失败：" + e.getMessage());
        }
    }

    private FlowStep handleStoreSelectionInternal(String userId, String msg, McDonaldsSession session, long now)
            throws IOException {
        McDonaldsCartState cart = McDonaldsCartState.fromJson(session.cartJson(), objectMapper);
        if (cart.stores().isEmpty()) {
            String[] cityKeyword = splitCityKeyword(msg);
            McDonaldsOutcome outcome = orderService.queryNearbyStores(userId, cityKeyword[0], cityKeyword[1]);
            if (!outcome.success()) {
                return new FlowStep(session, "查询附近门店失败：" + outcome.errorMessage());
            }
            List<McDonaldsCartState.StoreOption> stores =
                    McDonaldsMcpParsers.parseStores(outcome.rawJson(), outcome.text(), objectMapper);
            if (stores.isEmpty()) {
                return new FlowStep(session, "附近未找到麦当劳门店，请发送更具体的位置，如「杭州西湖」。");
            }
            cart = cart.withStores(stores);
            McDonaldsSession updated = session.withCartJson(cart.toJson(objectMapper), now);
            return new FlowStep(updated, formatStoreList(stores) + "\n请直接说门店名或序号，或发送位置如「杭州西湖」。");
        }
        int idx = resolveStoreChoice(msg, cart.stores());
        if (idx < 0) {
            return new FlowStep(session, "没太听懂选哪家店，请再说门店名或序号（1-"
                    + cart.stores().size() + "）。");
        }
        McDonaldsCartState.StoreOption store = cart.stores().get(idx - 1);
        McDonaldsSession next = session
                .withStore(store.storeCode(), store.beCode(), 1, now)
                .withCartJson(cart.withStores(List.of()).toJson(objectMapper), now)
                .withState(McDonaldsSession.State.WAITING_ITEMS, now);
        return loadMenuAndPromptItems(userId, next, cart, now);
    }

    /**
     * 处理选品与购物车。
     */
    public FlowStep handleItems(String userId, String msg, McDonaldsSession session, long now) {
        try {
            return handleItemsInternal(userId, msg, session, now);
        } catch (IOException e) {
            return new FlowStep(session, "选品失败：" + e.getMessage());
        }
    }

    private FlowStep handleItemsInternal(String userId, String msg, McDonaldsSession session, long now)
            throws IOException {
        McDonaldsCartState cart = McDonaldsCartState.fromJson(session.cartJson(), objectMapper);
        if (cart.menuRawJson().isBlank()) {
            return loadMenuAndPromptItems(userId, session, cart, now);
        }
        if (!cart.pendingCandidates().isEmpty()) {
            return resolvePendingChoice(msg, session, cart, now);
        }
        if (McDonaldsCartState.isDoneSelecting(msg)) {
            return calculateAndConfirm(userId, session, cart, now);
        }
        if (isMenuBrowseIntent(msg)) {
            return showMenuPreview(session, cart, now);
        }
        if (isChangeIntent(msg)) {
            return matchProductQuery(userId, session, cart, extractProductQuery(msg), now);
        }
        if (isBareChoiceNumber(msg)) {
            return new FlowStep(session, describeCart(cart)
                    + "\n请直接说餐品名，例如「可乐」「麦辣鸡腿堡」；说「菜单」可查看商品。");
        }
        String query = msg == null || msg.isBlank() ? cart.seedQuery() : msg.trim();
        if (query.isBlank()) {
            return new FlowStep(session, describeCart(cart) + "\n请告诉我要点的餐品，或回复「就这些」去结算。");
        }
        return matchProductQuery(userId, session, cart, query, now);
    }

    /**
     * 确认下单并进入支付。
     */
    public FlowStep createOrderAndPay(String userId, McDonaldsSession session, long now) {
        try {
            return createOrderInternal(userId, session, now);
        } catch (IOException e) {
            return new FlowStep(session, "下单失败：" + e.getMessage());
        }
    }

    private FlowStep createOrderInternal(String userId, McDonaldsSession session, long now) throws IOException {
        McDonaldsCartState cart = McDonaldsCartState.fromJson(session.cartJson(), objectMapper);
        if (cart.items().isEmpty()) {
            return new FlowStep(session.withState(McDonaldsSession.State.WAITING_ITEMS, now),
                    "购物车为空，请先选择餐品。");
        }
        McDonaldsOutcome outcome = orderService.createOrder(
                userId, toOrderContext(session), cart.items(), cart.takeWayCode());
        if (!outcome.success()) {
            return new FlowStep(session, "下单失败：" + outcome.errorMessage());
        }
        Optional<McDonaldsMcpParsers.CreatedOrder> created =
                McDonaldsMcpParsers.parseCreatedOrder(outcome.rawJson(), objectMapper);
        if (created.isEmpty()) {
            return new FlowStep(session, "下单响应异常，请稍后重试。");
        }
        McDonaldsSession next = session
                .withOrderPayment(created.get().orderId(), created.get().payH5Url(), now)
                .withState(McDonaldsSession.State.WAITING_PAYMENT, now);
        String text = "✅ 订单已创建\n订单号：" + created.get().orderId()
                + "\n请扫描下方二维码完成支付，完成后回复「我已支付」。";
        return new FlowStep(next, text);
    }

    /**
     * 初始化 ORDER 会话购物车（保存入口商品词）。
     *
     * @param message 用户首句
     * @return cartJson
     */
    public String initialCartJson(String message) {
        McDonaldsCartState cart = McDonaldsCartState.empty();
        String seed = extractProductQuery(message);
        if (!seed.isBlank()) {
            cart = cart.withSeedQuery(seed);
        }
        return cart.toJson(objectMapper);
    }

    private FlowStep loadMenuAndPromptItems(
            String userId, McDonaldsSession session, McDonaldsCartState cart, long now) throws IOException {
        McDonaldsOutcome menu = orderService.queryMeals(userId, toOrderContext(session));
        if (!menu.success()) {
            return new FlowStep(session, "获取菜单失败：" + menu.errorMessage());
        }
        cart = cart.withMenuRawJson(menu.rawJson() == null ? "" : menu.rawJson());
        McDonaldsSession next = session.withCartJson(cart.toJson(objectMapper), now);
        if (!cart.seedQuery().isBlank()) {
            return matchProductQuery(userId, next, cart, cart.seedQuery(), now);
        }
        return new FlowStep(next, "已选好门店。请告诉我想点的餐品，例如「麦辣鸡腿堡套餐」。");
    }

    private FlowStep matchProductQuery(
            String userId, McDonaldsSession session, McDonaldsCartState cart, String query, long now)
            throws IOException {
        List<McDonaldsMealOption> catalog = McDonaldsMealCatalog.loadAll(cart.menuRawJson(), objectMapper);
        if (catalog.isEmpty()) {
            String preview = McDonaldsMealCatalog.displayText(cart.menuRawJson(), objectMapper);
            if (!preview.isBlank()) {
                return new FlowStep(session, trimMenuPreview(preview)
                        + "\n\n请直接说想点的餐品名称。");
            }
            return new FlowStep(session, "菜单加载异常，请说「菜单」重试，或换个门店。");
        }

        Optional<McDonaldsMealOption> llmHit = choiceResolver.resolveMealFromCatalog(query, catalog);
        if (llmHit.isPresent()) {
            cart = cart.withSeedQuery("");
            return addItemToCart(session, cart, llmHit.get(), now);
        }

        List<McDonaldsMealOption> top = McDonaldsMealMatcher.matchTop3(query, catalog);
        if (top.isEmpty()) {
            cart = cart.withSeedQuery("");
            return new FlowStep(session, "未在菜单中找到「" + query + "」。"
                    + "请换个说法，或说「菜单」查看可选商品。");
        }
        if (top.size() == 1) {
            cart = cart.withSeedQuery("");
            return addItemToCart(session, cart, top.get(0), now);
        }
        cart = cart.withPendingCandidates(top).withSeedQuery("");
        McDonaldsSession next = session.withCartJson(cart.toJson(objectMapper), now);
        return new FlowStep(next, formatCandidates(top));
    }

    private FlowStep showMenuPreview(McDonaldsSession session, McDonaldsCartState cart, long now) {
        String preview = McDonaldsMealCatalog.displayText(cart.menuRawJson(), objectMapper);
        if (preview.isBlank()) {
            List<McDonaldsMealOption> catalog = McDonaldsMealCatalog.loadAll(cart.menuRawJson(), objectMapper);
            if (catalog.isEmpty()) {
                return new FlowStep(session, "暂时无法展示菜单，请直接说想点的餐品名称。");
            }
            preview = formatCatalogPreview(catalog);
        }
        McDonaldsSession next = session.withCartJson(cart.toJson(objectMapper), now);
        return new FlowStep(next, trimMenuPreview(preview)
                + "\n\n请直接说想点的餐品，例如「可乐」「麦辣鸡腿堡」。");
    }

    private static String formatCatalogPreview(List<McDonaldsMealOption> catalog) {
        StringBuilder sb = new StringBuilder("当前门店菜单（部分）：");
        for (int i = 0; i < Math.min(catalog.size(), 15); i++) {
            McDonaldsMealOption o = catalog.get(i);
            sb.append('\n').append(i + 1).append(". ").append(o.name());
            if (!o.price().isBlank()) {
                sb.append(" ￥").append(o.price());
            }
        }
        return sb.toString();
    }

    private static String trimMenuPreview(String text) {
        if (text.length() <= 1800) {
            return text;
        }
        return text.substring(0, 1800) + "\n…（菜单较长，已截断）";
    }

    private static boolean isMenuBrowseIntent(String msg) {
        if (msg == null || msg.isBlank()) {
            return false;
        }
        String m = msg.trim();
        return m.equals("菜单") || m.equals("看看菜单") || m.contains("有什么商品")
                || m.contains("有什么吃的") || m.contains("有哪些") && m.contains("商品")
                || m.contains("卖什么");
    }

    private static boolean isBareChoiceNumber(String msg) {
        return msg != null && msg.trim().matches("^[1-9]\\d*$");
    }

    private FlowStep resolvePendingChoice(
            String msg, McDonaldsSession session, McDonaldsCartState cart, long now) throws IOException {
        int idx = resolveMealChoice(msg, cart.pendingCandidates());
        if (idx < 0) {
            return new FlowStep(session, formatCandidates(cart.pendingCandidates()) + "\n请直接说餐品名或序号。");
        }
        McDonaldsMealOption chosen = cart.pendingCandidates().get(idx - 1);
        cart = cart.clearPending();
        return addItemToCart(session, cart, chosen, now);
    }

    private FlowStep addItemToCart(
            McDonaldsSession session, McDonaldsCartState cart, McDonaldsMealOption option, long now)
            throws IOException {
        List<McDonaldsCartItem> items = new ArrayList<>(cart.items());
        boolean merged = false;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).productCode().equals(option.code())) {
                items.set(i, new McDonaldsCartItem(option.code(), option.name(), items.get(i).quantity() + 1));
                merged = true;
                break;
            }
        }
        if (!merged) {
            items.add(new McDonaldsCartItem(option.code(), option.name(), 1));
        }
        cart = cart.withItems(items).clearPending();
        McDonaldsSession next = session
                .withCartJson(cart.toJson(objectMapper), now)
                .withState(McDonaldsSession.State.WAITING_ITEMS, now);
        return new FlowStep(next, "已加入购物车：「" + option.name() + "」\n"
                + describeCart(cart) + "\n继续加点或回复「就这些」结算。");
    }

    private FlowStep calculateAndConfirm(String userId, McDonaldsSession session, McDonaldsCartState cart, long now)
            throws IOException {
        if (cart.items().isEmpty()) {
            return new FlowStep(session, "购物车还是空的，请先选择餐品。");
        }
        McDonaldsOutcome outcome = orderService.calculatePrice(userId, toOrderContext(session), cart.items());
        if (!outcome.success()) {
            return new FlowStep(session, "算价失败：" + outcome.errorMessage());
        }
        McDonaldsMcpParsers.PriceSummary summary =
                McDonaldsMcpParsers.parsePriceSummary(outcome.rawJson(), objectMapper);
        String display = summary.text();
        if (display.isBlank() || display.contains("为空")) {
            display = McDonaldsUserReplyFormatter.stripTechnicalNoise(outcome.text());
        }
        cart = cart.withTakeWayCode(summary.takeWayCode());
        McDonaldsSession next = session
                .withCartJson(cart.toJson(objectMapper), now)
                .withPriceSummary(display, now)
                .withState(McDonaldsSession.State.WAITING_ORDER_CONFIRM, now);
        return new FlowStep(next, display + "\n\n请回复「确认下单」创建订单，或说明要修改的商品。");
    }


    /**
     * 将会话履约字段投影为 service 层下单上下文。
     *
     * @param session 麦当劳会话
     * @return 门店/地址上下文
     */
    private static McDonaldsOrderContext toOrderContext(McDonaldsSession session) {
        return new McDonaldsOrderContext(
                session.storeCode(), session.beCode(), session.beType(), session.addressId());
    }

    private static String formatAddressList(List<McDonaldsCartState.AddressOption> addresses) {
        StringBuilder sb = new StringBuilder("可选配送地址：");
        for (int i = 0; i < addresses.size(); i++) {
            sb.append('\n').append(i + 1).append(". ").append(addresses.get(i).fullAddress());
        }
        return sb.toString();
    }

    private static String formatStoreList(List<McDonaldsCartState.StoreOption> stores) {
        StringBuilder sb = new StringBuilder("附近麦当劳门店：");
        for (int i = 0; i < Math.min(stores.size(), 5); i++) {
            McDonaldsCartState.StoreOption s = stores.get(i);
            sb.append('\n').append(i + 1).append(". ").append(s.storeName());
        }
        return sb.toString();
    }

    private static String formatCandidates(List<McDonaldsMealOption> options) {
        StringBuilder sb = new StringBuilder("找到多个相关商品，请直接说餐品名或序号：");
        for (int i = 0; i < options.size(); i++) {
            McDonaldsMealOption o = options.get(i);
            sb.append('\n').append(i + 1).append(". ").append(o.name());
            if (!o.price().isBlank()) {
                sb.append(" ￥").append(o.price());
            }
        }
        return sb.toString();
    }

    private static String describeCart(McDonaldsCartState cart) {
        if (cart.items().isEmpty()) {
            return "当前购物车为空。";
        }
        StringBuilder sb = new StringBuilder("当前购物车：");
        for (McDonaldsCartItem item : cart.items()) {
            sb.append("\n· ").append(item.productName()).append(" x").append(item.quantity());
        }
        return sb.toString();
    }

    private static boolean isChangeIntent(String msg) {
        if (msg == null) {
            return false;
        }
        return msg.contains("换") || msg.contains("改成") || msg.contains("改为");
    }

    private static String extractProductQuery(String message) {
        if (message == null) {
            return "";
        }
        String m = message.trim();
        for (String prefix : List.of("帮我点", "我要点", "来一个", "来一份", "点一个", "想要")) {
            if (m.startsWith(prefix)) {
                m = m.substring(prefix.length()).trim();
            }
        }
        for (String brand : List.of("麦当劳", "麦乐送", "金拱门")) {
            m = m.replace(brand, "").trim();
        }
        return m;
    }

    private static String[] splitCityKeyword(String msg) {
        if (msg == null || msg.isBlank()) {
            return new String[]{"杭州", "市中心"};
        }
        String text = msg.trim();
        if (text.contains(" ")) {
            String[] parts = text.split("\\s+", 2);
            return new String[]{parts[0], parts[1]};
        }
        if (text.endsWith("市") || text.endsWith("区") || text.endsWith("县")) {
            return new String[]{text, text};
        }
        return new String[]{"杭州", text};
    }

    /**
     * 单步执行结果。
     *
     * @param session 更新后会话
     * @param message 回复用户文案
     */
    public record FlowStep(McDonaldsSession session, String message) {
    }
}
