package com.example.demo.agent.skill;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.skill.SkillStep.StepImportance;
import com.example.demo.agent.tool.ToolRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.example.demo.service.reply.ReplySender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Skill 执行引擎 —— 槽位提取 → 用户确认 → 分步执行 → LLM 汇总。
 */
@Slf4j
@Component
public class SkillExecutor {

    private final SkillRegistry skillRegistry;
    private final LlmClient llmClient;
    private final ToolRegistry toolRegistry;
    private final ObjectMapper objectMapper;
    private final WeatherCityResolver weatherCityResolver;
    private final TrainStationResolver trainStationResolver;

    /** 等待用户确认的上下文：userId → SkillContext */
    private final Map<String, SkillContext> pendingConfirmations = new ConcurrentHashMap<>();

    private static final Set<String> CONFIRM_WORDS = Set.of(
            "确认", "对", "是的", "好", "可以", "行", "没错", "嗯", "对的",
            "yes", "ok", "okay", "y", "1", "确认。", "好的", "对。", "是的。", "可以。");

    private static final Set<String> CANCEL_WORDS = Set.of(
            "取消", "不", "不对", "错了", "算了", "不用了", "no", "n", "0", "取消。");

    /**
     * @param skillRegistry       Skill 注册表
     * @param llmClient           LLM 客户端
     * @param toolRegistry        工具注册表
     * @param objectMapper        JSON 解析器
     * @param weatherCityResolver  天气城市 LLM 映射
     * @param trainStationResolver   火车票站 LLM 映射
     */
    public SkillExecutor(SkillRegistry skillRegistry, LlmClient llmClient,
                         ToolRegistry toolRegistry, ObjectMapper objectMapper,
                         WeatherCityResolver weatherCityResolver,
                         TrainStationResolver trainStationResolver) {
        this.skillRegistry = skillRegistry;
        this.llmClient = llmClient;
        this.toolRegistry = toolRegistry;
        this.objectMapper = objectMapper;
        this.weatherCityResolver = weatherCityResolver;
        this.trainStationResolver = trainStationResolver;
    }

    // ──────────────────── 入口 ────────────────────

    /**
     * 旅游 Skill 待处理快照（供统一路由器读取上下文）。
     *
     * @param state               状态
     * @param supplementQuestion  上轮追问
     * @param skillName           Skill 名称
     */
    public record PendingSnapshot(
            SkillContext.State state,
            String supplementQuestion,
            String skillName) {
    }

    /**
     * 读取用户是否有进行中的旅游 Skill 会话。
     *
     * @param userId 用户 ID
     * @return 快照；无 pending 时 empty
     */
    public Optional<PendingSnapshot> getPendingSnapshot(String userId) {
        SkillContext pending = pendingConfirmations.get(userId);
        if (pending == null) {
            return Optional.empty();
        }
        return Optional.of(new PendingSnapshot(
                pending.state(), pending.supplementQuestion(), pending.skillName()));
    }

    /**
     * 清除旅游 Skill 待确认/待补槽状态。
     *
     * @param userId 用户 ID
     */
    public void clearPending(String userId) {
        pendingConfirmations.remove(userId);
    }

    /**
     * 继续旅游 Skill 多轮（补槽或确认）。
     *
     * @return true 表示已处理
     */
    public boolean continuePending(String userId, String userMessage, ReplySender sender) throws IOException {
        SkillContext pending = pendingConfirmations.get(userId);
        if (pending == null) {
            return false;
        }
        if (pending.state() == SkillContext.State.WAITING_SUPPLEMENT) {
            return handleSupplementResponse(userId, userMessage, sender, pending);
        }
        return handleConfirmationResponse(userId, userMessage, sender, pending);
    }

    /**
     * 由统一路由器启动旅游 Skill（跳过 embedding 匹配）。
     *
     * @return true 表示已接管
     */
    public boolean startTravel(String userId, String userMessage, ReplySender sender) throws IOException {
        Skill travel = skillRegistry.all().stream()
                .filter(s -> "travel".equals(s.name()))
                .findFirst()
                .orElse(null);
        if (travel == null) {
            log.warn("Travel Skill 未注册");
            return false;
        }
        log.info("Skill 路由启动: travel userId={}", userId);
        return beginSkillFlow(travel, userId, userMessage, sender);
    }

    /**
     * 尝试匹配 Skill 并处理。
     *
     * @return true = Skill 已接管，无需走正常 LLM 流程
     */
    public boolean tryHandle(String userId, String userMessage, ReplySender sender) throws IOException {
        // 1. 检查是否有待确认的上下文
        SkillContext pending = pendingConfirmations.get(userId);
        if (pending != null) {
            if (pending.state() == SkillContext.State.WAITING_SUPPLEMENT) {
                return handleSupplementResponse(userId, userMessage, sender, pending);
            }
            return handleConfirmationResponse(userId, userMessage, sender, pending);
        }

        // 2. 过短的消息不触发新 Skill（但上面已检查过待确认）
        if (userMessage.length() < 2) {
            return false;
        }

        // 3. 语义匹配
        Optional<SkillRegistry.SkillMatchResult> match = skillRegistry.match(userMessage);
        if (match.isEmpty()) {
            return false; // 未命中，走正常流程
        }

        return beginSkillFlow(match.get().skill(), userId, userMessage, sender);
    }

    private boolean beginSkillFlow(Skill skill, String userId, String userMessage, ReplySender sender)
            throws IOException {
        log.info("Skill 命中: {} userId={}", skill.name(), userId);

        SkillContext ctx = new SkillContext(userId, userMessage);
        ctx.setSkillName(skill.name());
        ctx.setSender(sender);

        // Phase A: 槽位提取
        Map<String, String> slots = extractSlots(skill, userMessage);
        slots.forEach(ctx::putSlot);

        List<String> toAsk = skill.missingSlotsToAsk(ctx);

        if (!toAsk.isEmpty()) {
            String question = "请告诉我：" + String.join("、", toAsk);
            log.info("Skill 缺失信息: {} → 一次性反问", toAsk);
            sender.sendText(userId, question);
            ctx.markWaitingSupplement(0, question);
            pendingConfirmations.put(userId, ctx);
            return true;
        }

        // Phase C: 关键信息齐全 → 发送确认/菜单
        String confirmMsg = skill.buildConfirmMessage(ctx);
        if (confirmMsg == null || confirmMsg.isBlank()) {
            confirmMsg = buildConfirmMessage(skill, ctx);
        }
        sender.sendText(userId, confirmMsg);

        // 等待确认
        ctx.markWaiting();
        pendingConfirmations.put(userId, ctx);
        return true;
    }

    // ──────────────────── 确认处理 ────────────────────

    private boolean handleConfirmationResponse(
            String userId, String userMessage, ReplySender sender, SkillContext ctx) throws IOException {

        String trimmed = userMessage.trim().toLowerCase(Locale.ROOT);

        // 取消
        if (CANCEL_WORDS.stream().anyMatch(w -> trimmed.equals(w) || trimmed.startsWith(w))) {
            pendingConfirmations.remove(userId);
            ctx.markAborted();
            sender.sendText(userId, "已取消，有什么其他需要吗？");
            return true;
        }

        Skill skill = skillRegistry.all().stream()
                .filter(s -> s.name().equals(ctx.skillName()))
                .findFirst()
                .orElse(null);
        if (skill != null) {
            Skill.ConfirmPhaseResult custom = skill.onConfirmPhaseMessage(ctx, userMessage);
            if (custom == Skill.ConfirmPhaseResult.HANDLED) {
                pendingConfirmations.put(userId, ctx);
                return true;
            }
            if (custom == Skill.ConfirmPhaseResult.EXECUTE) {
                pendingConfirmations.remove(userId);
                return executeAndReply(ctx);
            }
        }

        // 确认
        if (CONFIRM_WORDS.stream().anyMatch(w -> trimmed.equals(w) || trimmed.startsWith(w))) {
            pendingConfirmations.remove(userId);
            return executeAndReply(ctx);
        }

        // SSO：既非确认也非取消 → 留在确认流程，提示操作，禁止静默清 pending 掉出
        sender.sendText(userId, """
                还在确认中。请回复需要的服务（如攻略/车票/天气），或：
                · 「确认」/「全都要」开始
                · 「取消」放弃本次""");
        return true;
    }

    // ──────────────────── 执行 ────────────────────

    private boolean executeAndReply(SkillContext ctx) throws IOException {
        ctx.markExecuting();
        Skill skill = skillRegistry.all().stream()
                .filter(s -> s.name().equals(ctx.skillName()))
                .findFirst().orElse(null);
        if (skill == null) {
            ctx.sender().sendText(ctx.userId(), "系统错误：Skill 未找到");
            return true;
        }

        // 通知用户开始执行
        ctx.sender().sendText(ctx.userId(), "正在查询，稍后为你整理方案...");

        // Phase B: 分步执行（按步骤名恢复，避免槽位变化导致步骤列表错位）
        List<SkillStep> steps = skill.steps(ctx);
        int startIndex = resolveStartIndex(steps, ctx);
        if (startIndex != ctx.resumeFromStep()) {
            log.info("Skill 恢复执行：resumeFromStep={} 实际从步骤 {} ({}) 开始",
                    ctx.resumeFromStep(), startIndex,
                    startIndex < steps.size() ? steps.get(startIndex).name() : "汇总");
        }

        for (int i = startIndex; i < steps.size(); i++) {
            SkillStep step = steps.get(i);
            if ("weather".equals(step.toolName())) {
                ensureWeatherCityResolved(ctx);
            }
            if ("train_ticket".equals(step.toolName())) {
                ensureTrainStationResolved(ctx);
            }
            String input = ctx.resolve(step.inputExpr());
            log.info("Skill 执行步骤: {} tool={} input={}", step.name(), step.toolName(), input);

            if ("llm".equals(step.toolName())) {
                LlmResponse resp = llmClient.call(input);
                ctx.addStepResult(new SkillContext.StepResult(
                        step.name(), "llm", input, resp.content(), true));
            } else {
                try {
                    String result = toolRegistry.execute(step.toolName(), ctx.userId(), input);
                    boolean success = result != null && !result.startsWith("错误") && !result.startsWith("调用被拒绝");

                    ctx.addStepResult(new SkillContext.StepResult(
                            step.name(), step.toolName(), input,
                            result != null ? result : "失败",
                            success));

                    if (!success && step.importance() == StepImportance.REQUIRED) {
                        ctx.markAborted();
                        String detail = result != null && !result.isBlank()
                                ? result.replaceFirst("^错误：", "")
                                : "暂时无法完成";
                        String errMsg = "抱歉，「" + step.name() + "」未成功：" + detail;
                        ctx.sender().sendText(ctx.userId(), errMsg);
                        return true;
                    }

                    if (!success) {
                        log.warn("Skill 可选步骤失败: {}", step.name());
                    }
                    if (!success && "weather".equals(step.toolName())) {
                        retryWeatherIfFailed(ctx);
                    }
                    if (!success && "train_ticket".equals(step.toolName())) {
                        retryTrainTicketIfFailed(ctx);
                    }

                } catch (Exception e) {
                    log.error("Skill 步骤异常: {} — {}", step.name(), e.getMessage());
                    ctx.addStepResult(new SkillContext.StepResult(
                            step.name(), step.toolName(), input, e.getMessage(), false));

                    if (step.importance() == StepImportance.REQUIRED) {
                        ctx.markAborted();
                        ctx.sender().sendText(ctx.userId(),
                                "抱歉，「" + step.name() + "」执行出错：" + e.getMessage());
                        return true;
                    }
                }
            }

            // ── LLM 中控判断（最后一步无需判断） ──
            if (i < steps.size() - 1) {
                String decision = askLlmToJudge(ctx, steps, i);
                log.info("Skill LLM 中控判断: {} (步骤 {}/{})", decision, i + 1, steps.size());

                if (decision.startsWith("SKIP")) {
                    // 跳过下一步
                    SkillStep skipped = steps.get(i + 1);
                    log.info("Skill LLM 决定跳过: {}", skipped.name());
                    ctx.addStepResult(new SkillContext.StepResult(
                            skipped.name(), skipped.toolName(),
                            ctx.resolve(skipped.inputExpr()),
                            "LLM 判断参数不全或已无需执行，已跳过", false));
                    i++; // 跳过下一步

                } else if (decision.startsWith("FILL:")) {
                    // 推断出缺失值，填入槽位，下一步执行时参数就齐全了
                    String payload = decision.substring(5).trim();
                    Map<String, String> filled = parseFillPayload(payload);
                    for (var entry : filled.entrySet()) {
                        ctx.putSlot(entry.getKey(), entry.getValue());
                        log.info("Skill LLM 推断槽位: {} = {}", entry.getKey(), entry.getValue());
                    }
                    if (filled.containsKey("city") || filled.containsKey("destination")) {
                        ctx.putSlot("weather_city", "");
                        ensureWeatherCityResolved(ctx);
                    }
                    if (filled.containsKey("destination")) {
                        ctx.putSlot("train_to", "");
                        ctx.putSlot("train_from", "");
                        ensureTrainStationResolved(ctx);
                    }
                    if (filled.containsKey("train_to")) {
                        log.info("Skill LLM 推断火车站: train_to = {}", filled.get("train_to"));
                    }
                    retryWeatherIfFailed(ctx);
                    retryTrainTicketIfFailed(ctx);
                    log.info("Skill 参数已补齐，继续执行下一步: {}", steps.get(i + 1).name());

                } else if (decision.startsWith("ASK:")) {
                    String question = decision.substring(4).trim();
                    log.info("Skill LLM 决定反问用户: {}", question);
                    ctx.markWaitingSupplement(i + 1, question);
                    pendingConfirmations.put(ctx.userId(), ctx);
                    // 把当前步骤的输出先发给用户（如目的地推荐的理由），再追问
                    SkillContext.StepResult lastResult = ctx.lastStepResult();
                    if (lastResult != null && lastResult.success() && !lastResult.output().isBlank()) {
                        String contextOutput = lastResult.output().length() > 600
                                ? lastResult.output().substring(0, 600) + "..."
                                : lastResult.output();
                        ctx.sender().sendText(ctx.userId(), contextOutput);
                    }
                    ctx.sender().sendText(ctx.userId(), question);
                    return true; // 暂停，等用户回复
                }
                // CONTINUE: 正常继续下一步
            }
        }

        // Phase C: LLM 汇总
        ctx.markDone();
        pendingConfirmations.remove(ctx.userId());
        String summaryPrompt = skill.summaryPrompt(ctx);
        log.info("Skill 汇总 LLM prompt: {} 字", summaryPrompt.length());
        LlmResponse summaryResp = llmClient.call(summaryPrompt);
        ctx.sender().sendText(ctx.userId(), summaryResp.content());

        return true;
    }

    /**
     * 计算应从哪一步开始：第一个尚未成功完成的步骤。
     *
     * <p>不用 {@link SkillContext#resumeFromStep()} 下标，防止补全 destination 后
     * 步骤列表变化（如去掉「目的地推荐」）导致「查车票」被跳过。</p>
     *
     * @param steps 当前步骤列表
     * @param ctx   执行上下文
     * @return 起始下标；全部完成时返回 {@code steps.size()}
     */
    static int resolveStartIndex(List<SkillStep> steps, SkillContext ctx) {
        Set<String> completed = new HashSet<>();
        for (SkillContext.StepResult result : ctx.stepResults()) {
            if (result.success()) {
                completed.add(result.stepName());
            }
        }
        for (int i = 0; i < steps.size(); i++) {
            if (!completed.contains(steps.get(i).name())) {
                return i;
            }
        }
        return steps.size();
    }

    // ──────────────────── LLM 中控判断 ────────────────────

    /**
     * 每一步执行后，让 LLM 看一眼结果，决定下一步动作。
     *
     * @return "CONTINUE" / "SKIP" / "ASK: <问题>"
     */
    private String askLlmToJudge(SkillContext ctx, List<SkillStep> allSteps, int currentIndex) {
        SkillContext.StepResult lastResult = ctx.stepResults().get(ctx.stepResults().size() - 1);

        StringBuilder remaining = new StringBuilder();
        for (int j = currentIndex + 1; j < allSteps.size(); j++) {
            SkillStep s = allSteps.get(j);
            remaining.append("  - ").append(s.name())
                    .append(" (").append(s.toolName()).append(")")
                    .append(" 参数: ").append(ctx.resolve(s.inputExpr())).append("\n");
        }

        StringBuilder slotsInfo = new StringBuilder();
        for (var entry : ctx.slots().entrySet()) {
            String v = entry.getValue();
            slotsInfo.append("  ").append(entry.getKey()).append(" = ")
                    .append(v.isBlank() ? "(未填写)" : v).append("\n");
        }

        // 补充问答历史
        StringBuilder supplementInfo = new StringBuilder();
        List<String> notes = ctx.supplementNotes();
        if (!notes.isEmpty()) {
            supplementInfo.append("历史问答：\n");
            for (String note : notes) {
                supplementInfo.append("  ").append(note).append("\n");
            }
            supplementInfo.append("\n");
        }

        // 检查 destination 是否为空 → 优先问偏好做推荐
        String destValue = ctx.slot("destination");
        String guidance = "";
        if (destValue.isBlank()) {
            guidance = "⚠用户尚未确定目的地。不要反复追问单条信息，一次问完缺失的：预算、偏好、日期、天数、同伴。";
        }

        SkillStep nextStep = currentIndex + 1 < allSteps.size()
                ? allSteps.get(currentIndex + 1) : null;
        if (nextStep != null && "查天气".equals(nextStep.name())) {
            guidance += "\n⚠下一步是查天气：city 必须填行政区划（县/区级），不能填景区名。"
                    + "例：千岛湖→淳安，庐山→九江，莫干山→德清。勿填 destination 同名景区。";
        }
        if ("查天气".equals(lastResult.stepName()) && !lastResult.success()) {
            guidance += "\n⚠查天气刚失败，请 FILL city=所在行政城市（非景区名），系统会自动重试。";
        }
        if ("查车票".equals(lastResult.stepName()) && !lastResult.success()) {
            guidance += "\n⚠查车票失败（目的地可能不是标准站名）。勿 ASK 用户哪个火车站，"
                    + "请 FILL train_to=最近高铁/火车站名（如 黔东南→凯里南），系统会自动重试；"
                    + "实在无法推断则 SKIP 下一步继续。";
        }
        if (nextStep != null && "train_ticket".equals(nextStep.toolName())) {
            guidance += "\n⚠下一步查车票：到达站必须是具体火车站名，勿用州/地区/景区名。"
                    + "请 FILL train_to=站名，勿 ASK 用户。";
        }

        String prompt = """
                你是出行规划助手的中控。当前执行完一步，请判断下一步动作。
                当前日期：%s

                刚执行的步骤：%s
                执行结果：%s
                输出摘要：%s

                用户原始需求：%s
                %s

                已知信息：
                %s
                %s
                全部待执行步骤：
                %s

                请判断 *下一步* 的动作（只返回以下之一，不要解释）：
                - CONTINUE —— 参数完整，继续执行下一步
                - SKIP —— 参数不全且无法推断，或已有足够信息，跳过下一步
                - FILL: key1=value1, key2=value2 —— 根据上下文（含用户补充回答）推断缺失值并填入，填入后继续
                  （目的地若是景区/山名等非城市，请推断并填入 city=所在行政城市，如千岛湖→淳安、庐山→九江，再执行查天气；
                   查车票需 train_to=具体火车站，如 黔东南→凯里南、武功山→萍乡北，勿反问用户）
                - ASK: <问题> —— 缺少关键信息，一次问完所有缺失项，≤30字（勿询问打车/滴滴/火车站站名）""".formatted(
                java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString(),
                lastResult.stepName(),
                lastResult.success() ? "成功" : "失败",
                lastResult.output().length() > 300
                        ? lastResult.output().substring(0, 300) + "..."
                        : lastResult.output(),
                ctx.userMessage(),
                guidance,
                slotsInfo.toString(),
                supplementInfo.toString(),
                remaining.toString());

        LlmResponse resp = llmClient.call(prompt);
        String decision = resp.content().trim();
        // 清理 LLM 可能多余的输出
        if (decision.contains("\n")) {
            decision = decision.substring(0, decision.indexOf('\n')).trim();
        }
        return decision;
    }

    /**
     * 查车票前将 origin/destination 映射为 12306 站名。
     *
     * @param ctx 执行上下文
     */
    private void ensureTrainStationResolved(SkillContext ctx) {
        String origin = ctx.slot("origin");
        if (!origin.isBlank() && ctx.slot("train_from").isBlank()) {
            String from = trainStationResolver.resolveFromStation(origin, "");
            if (!from.isBlank()) {
                ctx.putSlot("train_from", from);
                log.info("Skill 火车票出发站映射: {} → {}", origin, from);
            }
        }
        String destination = ctx.slot("destination");
        if (destination.isBlank()) {
            return;
        }
        if (!ctx.slot("train_to").isBlank()) {
            return;
        }
        String to = trainStationResolver.resolveToStation(destination, "");
        if (!to.isBlank()) {
            ctx.putSlot("train_to", to);
            log.info("Skill 火车票到达站映射: {} → {}", destination, to);
        }
    }

    /**
     * 查车票失败后，用更新后的 train_to 自动重试一次。
     *
     * @param ctx 执行上下文
     */
    private void retryTrainTicketIfFailed(SkillContext ctx) {
        SkillContext.StepResult train = ctx.findStepResult("查车票").orElse(null);
        if (train == null || train.success()) {
            return;
        }
        ctx.putSlot("train_to", "");
        ensureTrainStationResolved(ctx);
        String input = ctx.resolve(
                "{\"from\":\"{train_from}\",\"to\":\"{train_to}\",\"date\":\"{slots.date}\",\"train_type\":\"GD\",\"limit\":8}");
        if (input.equals(train.input()) || ctx.trainToStation().isBlank() || ctx.slot("date").isBlank()) {
            return;
        }
        log.info("Skill 查车票重试: from={} to={}", ctx.trainFromStation(), ctx.trainToStation());
        try {
            String result = toolRegistry.execute("train_ticket", ctx.userId(), input);
            boolean success = result != null && !result.startsWith("错误") && !result.startsWith("调用被拒绝");
            ctx.replaceStepResult("查车票", new SkillContext.StepResult(
                    "查车票", "train_ticket", input, result != null ? result : "失败", success));
            if (success) {
                log.info("Skill 查车票重试成功");
            } else {
                log.warn("Skill 查车票重试仍失败: {}", result);
            }
        } catch (Exception e) {
            log.warn("Skill 查车票重试异常: {}", e.getMessage());
        }
    }

    /**
     * 调用 LLM 将 destination 映射为 weather_city 槽位（查天气前执行）。
     *
     * @param ctx 执行上下文
     */
    private void ensureWeatherCityResolved(SkillContext ctx) {
        if (!ctx.slot("weather_city").isBlank()) {
            return;
        }
        String resolved = weatherCityResolver.resolve(
                ctx.slot("destination"), ctx.slot("city"));
        if (resolved.isBlank()) {
            return;
        }
        ctx.putSlot("weather_city", resolved);
        if (ctx.slot("city").isBlank()) {
            ctx.putSlot("city", resolved);
        }
    }

    /**
     * 查天气失败后，用更新后的 weather_city 自动重试一次。
     *
     * @param ctx 执行上下文
     */
    private void retryWeatherIfFailed(SkillContext ctx) {
        SkillContext.StepResult weather = ctx.findStepResult("查天气").orElse(null);
        if (weather == null || weather.success()) {
            return;
        }
        ctx.putSlot("weather_city", "");
        ensureWeatherCityResolved(ctx);
        String city = ctx.weatherCity();
        if (city.isBlank()) {
            return;
        }
        String input = "{\"city\":\"" + city + "\"}";
        if (input.equals(weather.input())) {
            return;
        }
        log.info("Skill 查天气重试: city={}", city);
        try {
            String result = toolRegistry.execute("weather", ctx.userId(), input);
            boolean success = result != null && !result.startsWith("错误") && !result.startsWith("调用被拒绝");
            ctx.replaceStepResult("查天气", new SkillContext.StepResult(
                    "查天气", "weather", input, result != null ? result : "失败", success));
            if (success) {
                log.info("Skill 查天气重试成功");
            } else {
                log.warn("Skill 查天气重试仍失败: {}", result);
            }
        } catch (Exception e) {
            log.warn("Skill 查天气重试异常: {}", e.getMessage());
        }
    }

    /** 解析 FILL 的 payload，如 "date=2026-07-30, origin=杭州" */
    private static Map<String, String> parseFillPayload(String payload) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String part : payload.split(",")) {
            String[] kv = part.split("=", 2);
            if (kv.length == 2) {
                String key = kv[0].trim();
                String value = kv[1].trim();
                if (!key.isBlank() && !value.isBlank()) {
                    result.put(key, value);
                }
            }
        }
        return result;
    }

    // ──────────────────── 补充信息处理 ────────────────────

    /**
     * 用户在 LLM 反问后回复了补充信息。
     */
    private boolean handleSupplementResponse(
            String userId, String userMessage, ReplySender sender, SkillContext ctx) throws IOException {

        // 记录问答
        String q = ctx.supplementQuestion();
        ctx.addSupplementNote("Q: " + q + "\nA: " + userMessage.trim());
        log.info("Skill 补充信息: Q={} A={}", q, userMessage.trim());

        // 用 LLM 从简短回答中提取 slot 值（只填空格位，不覆盖已有值）
        Skill skill = skillRegistry.all().stream()
                .filter(s -> s.name().equals(ctx.skillName()))
                .findFirst().orElse(null);
        boolean destinationWasBlank = ctx.slot("destination").isBlank();
        if (skill != null) {
            Map<String, String> filled = extractSlotsFromAnswer(skill, q, userMessage.trim());
            for (var entry : filled.entrySet()) {
                String existing = ctx.slot(entry.getKey());
                if (existing.isBlank()) {
                    ctx.putSlot(entry.getKey(), entry.getValue());
                    log.info("Skill 补充槽位: {} = {}", entry.getKey(), entry.getValue());
                } else {
                    log.info("Skill 补充槽位跳过(已有值): {} 已有={} 忽略新值={}",
                            entry.getKey(), existing, entry.getValue());
                }
            }
            if (destinationWasBlank && !ctx.slot("destination").isBlank()) {
                ctx.putSlot("train_to", "");
                ctx.putSlot("train_from", "");
                ctx.setResumeFromStep(0);
                log.info("Skill 目的地已确定，步骤列表将重建，从查车票等步骤重新执行");
            }
        }

        // 用户被问火车站时，「最近/随便」等模糊回答由 LLM 自动推断站名
        if (q != null && (q.contains("火车") || q.contains("车站") || q.contains("站名"))
                && !ctx.slot("destination").isBlank()) {
            String station = trainStationResolver.resolveToStation(
                    ctx.slot("destination"), userMessage.trim());
            if (!station.isBlank()) {
                ctx.putSlot("train_to", station);
                log.info("Skill 补充推断火车站: train_to = {}", station);
            }
        }

        // 重新检查必填槽位：齐全了发确认，仍缺失则继续问
        List<String> stillMissing = new ArrayList<>();
        if (skill != null) {
            for (SlotSchema.SlotDef def : skill.slotSchema().slots()) {
                if (def.required() && ctx.slot(def.key()).isBlank()) {
                    stillMissing.add(def.label());
                }
            }
        }

        pendingConfirmations.remove(userId);

        if (!stillMissing.isEmpty()) {
            String question = "请补充" + String.join("、", stillMissing);
            log.info("Skill 必填槽位仍缺失: {} → 继续反问", stillMissing);
            ctx.markWaitingSupplement(ctx.resumeFromStep(), question);
            pendingConfirmations.put(userId, ctx);
            sender.sendText(userId, question);
            return true;
        }

        // 执行中补充完毕（如火车站推断），直接继续，无需再次确认
        if (!ctx.stepResults().isEmpty()) {
            log.info("Skill 执行中补充完毕，直接继续执行");
            return executeAndReply(ctx);
        }

        // 首次槽位补齐 → 发送确认/菜单
        if (skill != null) {
            String confirmMsg = skill.buildConfirmMessage(ctx);
            if (confirmMsg == null || confirmMsg.isBlank()) {
                confirmMsg = buildConfirmMessage(skill, ctx);
            }
            sender.sendText(userId, confirmMsg);
            ctx.markWaiting();
            pendingConfirmations.put(userId, ctx);
            return true;
        }

        // fallback: 直接执行
        return executeAndReply(ctx);
    }

    /**
     * 从用户的简短回答中提取 slot 值（不同于 extractSlots 处理完整消息）。
     */
    private Map<String, String> extractSlotsFromAnswer(Skill skill, String question, String answer) {
        StringBuilder slotDesc = new StringBuilder();
        for (SlotSchema.SlotDef def : skill.slotSchema().slots()) {
            slotDesc.append("  - ").append(def.key())
                    .append(": ").append(def.label()).append("\n");
        }

        String prompt = """
                出行规划中，系统问了用户一个问题，用户给出了简短回答。请从回答中提取对应字段。

                系统问的问题：%s

                可提取的字段：
                %s

                用户回答：%s
                当前日期：%s

                重要：仔细看问题问的是什么！例如问题问"从哪里出发"，回答里的城市就是 origin，
                不要把回答里的城市当成 destination。只有回答里明确提到的字段才填写。

                只返回 JSON，没提到的字段填空：
                %s""".formatted(
                question,
                slotDesc.toString(),
                answer,
                java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString(),
                "{" + String.join(", ",
                        skill.slotSchema().slots().stream()
                                .map(d -> "\"" + d.key() + "\": \"\"")
                                .toList()) + "}");

        LlmResponse resp = llmClient.call(prompt);
        String json = extractJson(resp.content());
        log.info("Skill 补充提取 LLM 输出: {}", json);

        try {
            JsonNode root = objectMapper.readTree(json);
            Map<String, String> result = new LinkedHashMap<>();
            for (SlotSchema.SlotDef def : skill.slotSchema().slots()) {
                JsonNode node = root.get(def.key());
                if (node != null && !node.isNull() && node.isTextual()) {
                    String value = node.asText();
                    if (!value.isBlank()) {
                        result.put(def.key(), value);
                    }
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("Skill 补充槽位 JSON 解析失败: {}", e.getMessage());
            return Map.of();
        }
    }

    // ──────────────────── 槽位提取 ────────────────────

    private Map<String, String> extractSlots(Skill skill, String userMessage) {
        StringBuilder slotDesc = new StringBuilder();
        for (SlotSchema.SlotDef def : skill.slotSchema().slots()) {
            slotDesc.append("  - ").append(def.key())
                    .append(": ").append(def.label());
            if (def.required()) {
                slotDesc.append("（必填）");
            }
            slotDesc.append("\n");
        }

        String prompt = """
                从用户消息中提取以下信息。注意：用户可能用口语化方式表达（如"我在杭州"=origin=杭州，"明天"=date=%s，"去广州"=destination=广州），请务必识别并填充所有能提取到的字段。
                严格返回 JSON 对象，字段缺失才填 ""：

                %s
                用户消息：%s

                只返回 JSON，不要其他内容。"""
                .formatted(tomorrowDate(), slotDesc.toString(), userMessage);

        LlmResponse resp = llmClient.call(prompt);
        String rawOutput = resp.content();
        String json = extractJson(rawOutput);
        log.info("Skill 槽位提取 LLM 原始输出: {}", rawOutput);

        try {
            JsonNode root = objectMapper.readTree(json);
            Map<String, String> result = new LinkedHashMap<>();
            for (SlotSchema.SlotDef def : skill.slotSchema().slots()) {
                JsonNode node = root.get(def.key());
                if (node != null && !node.isNull() && node.isTextual()) {
                    String value = node.asText();
                    if (!value.isBlank()) {
                        result.put(def.key(), value);
                        log.info("Skill 槽位: {} = {}", def.key(), value);
                    } else {
                        log.info("Skill 槽位: {} = (空，未提取到)", def.key());
                    }
                } else {
                    log.info("Skill 槽位: {} = (缺失)", def.key());
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("Skill 槽位 JSON 解析失败: {} raw={}", e.getMessage(), json);
            return Map.of();
        }
    }

    /** 返回明天的日期字符串，供槽位提取 prompt 使用 */
    private static String tomorrowDate() {
        return java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))
                .plusDays(1).toString();
    }

    private static String extractJson(String llmOutput) {
        if (llmOutput == null) return "{}";
        int start = llmOutput.indexOf('{');
        int end = llmOutput.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return llmOutput.substring(start, end + 1).trim();
        }
        return "{}";
    }

    // ──────────────────── 确认消息 ────────────────────

    private String buildConfirmMessage(Skill skill, SkillContext ctx) {
        StringBuilder sb = new StringBuilder("已了解：\n");
        for (SlotSchema.SlotDef def : skill.slotSchema().slots()) {
            String value = ctx.slot(def.key());
            if (!value.isBlank()) {
                sb.append("  • ").append(Skill.shortLabel(def.label())).append("：").append(value).append("\n");
            }
        }
        sb.append("\n回复「确认」开始，回复「取消」退出。");
        return sb.toString();
    }
}
