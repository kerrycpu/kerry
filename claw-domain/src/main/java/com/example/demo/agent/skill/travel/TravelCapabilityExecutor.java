package com.example.demo.agent.skill.travel;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.skill.TrainStationResolver;
import com.example.demo.agent.skill.WeatherCityResolver;
import com.example.demo.agent.tool.ToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/**
 * Travel Capability 执行器：按规划调用 Tool 并回复，不跑固定步骤链。
 */
@Slf4j
@Component
public class TravelCapabilityExecutor {

    private final TravelTaskStore taskStore;
    private final TravelCapabilityPlanner planner;
    private final ToolRegistry toolRegistry;
    private final LlmClient llmClient;
    private final TrainStationResolver trainStationResolver;
    private final WeatherCityResolver weatherCityResolver;
    private final Clock clock;

    /**
     * @param taskStore             任务存储
     * @param planner               规划器
     * @param toolRegistry          工具注册表
     * @param llmClient             LLM
     * @param trainStationResolver  站名映射
     * @param weatherCityResolver   天气城市映射
     * @param clock                 时钟
     */
    public TravelCapabilityExecutor(
            TravelTaskStore taskStore,
            TravelCapabilityPlanner planner,
            ToolRegistry toolRegistry,
            LlmClient llmClient,
            TrainStationResolver trainStationResolver,
            WeatherCityResolver weatherCityResolver,
            Clock clock) {
        this.taskStore = taskStore;
        this.planner = planner;
        this.toolRegistry = toolRegistry;
        this.llmClient = llmClient;
        this.trainStationResolver = trainStationResolver;
        this.weatherCityResolver = weatherCityResolver;
        this.clock = clock;
    }

    /**
     * 处理 Travel 新开或续聊。
     *
     * @param userId  用户 ID
     * @param message 用户消息
     * @param sender  回复出口
     * @return true 已处理
     * @throws IOException 发送失败
     */
    public boolean handle(String userId, String message, ReplySender sender) throws IOException {
        long now = clock.millis();
        TravelTaskContext ctx = taskStore.get(userId).orElse(TravelTaskContext.empty(now));
        TravelPlan plan = planner.plan(message, ctx);
        log.info("Travel Capability 规划 userId={} caps={} ask={} menu={}",
                userId, plan.capabilities(), plan.askUser(), plan.showMenu());

        TravelTaskContext updated = mergePlan(ctx, plan, now);

        if (plan.showMenu()) {
            updated = updated.withSlot("pendingAsk", "menu", now);
            taskStore.save(userId, updated);
            sender.sendText(userId, buildMenu(updated));
            return true;
        }

        if (plan.askUser() != null && !plan.askUser().isBlank()) {
            String askType = plan.askUser().contains("出发") ? "origin" : "slot";
            updated = updated.withSlot("pendingAsk", askType, now);
            if (!plan.capabilities().isEmpty()) {
                updated = updated.withSlot("capabilities", capsToCsv(plan.capabilities()), now);
            }
            taskStore.save(userId, updated);
            sender.sendText(userId, plan.askUser());
            return true;
        }

        if (plan.capabilities().isEmpty()) {
            sender.sendText(userId, "暂时无法理解出行需求，请再说一次目的地或选服务。");
            return true;
        }

        updated = updated
                .withSlot("capabilities", capsToCsv(plan.capabilities()), now)
                .withSlot("pendingAsk", "", now);
        taskStore.save(userId, updated);

        List<CapabilityResult> results = new ArrayList<>();
        for (TravelCapability cap : plan.capabilities()) {
            results.add(executeOne(userId, cap, updated));
        }

        // 仅车票且失败：直接回错误，不模糊
        if (plan.capabilities().size() == 1
                && plan.capabilities().getFirst() == TravelCapability.TICKET
                && !results.getFirst().success()) {
            sender.sendText(userId, "抱歉，查车票未成功：" + stripError(results.getFirst().text()));
            return true;
        }

        if (plan.capabilities().size() == 1 && results.getFirst().success()
                && plan.capabilities().getFirst() == TravelCapability.TICKET) {
            sender.sendText(userId, results.getFirst().text());
            return true;
        }

        sender.sendText(userId, summarize(message, updated, results));
        return true;
    }

    private TravelTaskContext mergePlan(TravelTaskContext ctx, TravelPlan plan, long now) {
        TravelTaskContext u = ctx.normalized(now);
        if (plan.origin() != null && !plan.origin().isBlank()) {
            u = u.withSlot("origin", plan.origin(), now);
        }
        if (plan.destination() != null && !plan.destination().isBlank()) {
            u = u.withSlot("destination", plan.destination(), now);
        }
        if (plan.date() != null && !plan.date().isBlank()) {
            u = u.withSlot("date", plan.date(), now);
        }
        if (plan.duration() != null && !plan.duration().isBlank()) {
            u = u.withSlot("duration", plan.duration(), now);
        }
        return u;
    }

    private CapabilityResult executeOne(String userId, TravelCapability cap, TravelTaskContext ctx) {
        try {
            return switch (cap) {
                case TICKET -> runTicket(userId, ctx);
                case WEATHER -> runTool(TravelCapability.WEATHER, userId, "weather", weatherJson(ctx));
                case GUIDE -> runTool(TravelCapability.GUIDE, userId, "web_search",
                        "{\"query\":\"" + escape(destOr(ctx, "旅游")) + " 旅游攻略\"}");
                case POI -> runTool(TravelCapability.POI, userId, "amap",
                        "{\"action\":\"search\",\"keywords\":\"旅游景点\",\"city\":\""
                                + escape(destOr(ctx, "")) + "\"}");
                case HOTEL -> runTool(TravelCapability.HOTEL, userId, "amap",
                        "{\"action\":\"search\",\"keywords\":\"酒店\",\"city\":\""
                                + escape(destOr(ctx, "")) + "\"}");
                case FOOD -> runTool(TravelCapability.FOOD, userId, "amap",
                        "{\"action\":\"search\",\"keywords\":\"美食\",\"city\":\""
                                + escape(destOr(ctx, "")) + "\"}");
                case ROUTE -> runTool(TravelCapability.ROUTE, userId, "amap",
                        "{\"action\":\"route\",\"origin\":\"" + escape(ctx.origin())
                                + "\",\"destination\":\"" + escape(ctx.destination()) + "\"}");
            };
        } catch (Exception e) {
            log.warn("Travel Capability {} 失败: {}", cap, e.getMessage());
            return new CapabilityResult(cap, false, "错误：" + e.getMessage());
        }
    }

    private CapabilityResult runTicket(String userId, TravelTaskContext ctx) {
        String from = trainStationResolver.resolveFromStation(ctx.origin(), "");
        if (from.isBlank()) {
            from = ctx.origin();
        }
        String to = trainStationResolver.resolveToStation(ctx.destination(), "");
        if (to.isBlank()) {
            to = ctx.destination();
        }
        String date = ctx.date();
        if (date.isBlank()) {
            return new CapabilityResult(TravelCapability.TICKET, false, "错误：缺少出发日期");
        }
        String input = "{\"from\":\"" + escape(from) + "\",\"to\":\"" + escape(to)
                + "\",\"date\":\"" + escape(date) + "\",\"train_type\":\"GD\",\"limit\":8}";
        return runTool(TravelCapability.TICKET, userId, "train_ticket", input);
    }

    private String weatherJson(TravelTaskContext ctx) {
        String city = weatherCityResolver.resolve(ctx.destination(), ctx.city());
        if (city.isBlank()) {
            city = destOr(ctx, ctx.city());
        }
        return "{\"city\":\"" + escape(city) + "\"}";
    }

    private CapabilityResult runTool(TravelCapability cap, String userId, String tool, String input) {
        log.info("Travel Capability 调用 tool={} input={}", tool, input);
        String result = toolRegistry.execute(tool, userId, input);
        boolean ok = result != null && !result.startsWith("错误") && !result.startsWith("调用被拒绝");
        return new CapabilityResult(cap, ok, result == null ? "错误：空结果" : result);
    }

    private String summarize(String userMessage, TravelTaskContext ctx, List<CapabilityResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是出行助手。根据下列工具结果简洁回答，不要编造。");
        sb.append("若某步失败，须说明失败原因，禁止改写成「暂未查到」。\n");
        sb.append("用户：").append(userMessage).append("\n");
        sb.append("目的地：").append(ctx.destination()).append("\n");
        for (CapabilityResult r : results) {
            sb.append("\n【").append(r.capability() == null ? "结果" : r.capability().name()).append("】");
            if (!r.success()) {
                sb.append("失败：");
            }
            sb.append(r.text()).append("\n");
        }
        sb.append("\n总字数≤400。");
        try {
            LlmResponse resp = llmClient.call(sb.toString());
            if (resp != null && resp.content() != null && !resp.content().isBlank()) {
                return resp.content().trim();
            }
        } catch (Exception e) {
            log.warn("Travel 汇总失败: {}", e.getMessage());
        }
        StringBuilder fallback = new StringBuilder();
        for (CapabilityResult r : results) {
            fallback.append(r.text()).append("\n\n");
        }
        return fallback.toString().trim();
    }

    private static String buildMenu(TravelTaskContext ctx) {
        StringBuilder sb = new StringBuilder("已了解");
        if (!ctx.destination().isBlank()) {
            sb.append("：").append(ctx.destination());
        }
        if (!ctx.duration().isBlank()) {
            sb.append(" · ").append(ctx.duration());
            if (!ctx.duration().contains("天")) {
                sb.append("天");
            }
        }
        sb.append("""

                你需要我帮你做什么？直接回复即可：
                1. 攻略行程
                2. 查天气
                3. 查车票
                4. 景点 / 酒店 / 美食
                5. 全都要

                也可直接说，例如「先看攻略和天气」。""");
        return sb.toString();
    }

    private static String capsToCsv(List<TravelCapability> caps) {
        List<String> tokens = new ArrayList<>();
        for (TravelCapability c : caps) {
            tokens.add(c.name().toLowerCase());
        }
        return String.join(",", tokens);
    }

    private static String destOr(TravelTaskContext ctx, String fallback) {
        return ctx.destination().isBlank() ? fallback : ctx.destination();
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String stripError(String text) {
        if (text == null) {
            return "未知错误";
        }
        return text.replaceFirst("^错误：", "").trim();
    }

    private record CapabilityResult(TravelCapability capability, boolean success, String text) {
    }
}
