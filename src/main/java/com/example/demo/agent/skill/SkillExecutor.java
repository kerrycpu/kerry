package com.example.demo.agent.skill;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.skill.SkillStep.StepImportance;
import com.example.demo.agent.tool.ToolRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.github.wechat.ilink.sdk.ILinkClient;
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

    /** 等待用户确认的上下文：userId → SkillContext */
    private final Map<String, SkillContext> pendingConfirmations = new ConcurrentHashMap<>();

    private static final Set<String> CONFIRM_WORDS = Set.of(
            "确认", "对", "是的", "好", "可以", "行", "没错", "嗯", "对的",
            "yes", "ok", "okay", "y", "1", "确认。", "好的", "对。", "是的。", "可以。");

    private static final Set<String> CANCEL_WORDS = Set.of(
            "取消", "不", "不对", "错了", "算了", "不用了", "no", "n", "0", "取消。");

    public SkillExecutor(SkillRegistry skillRegistry, LlmClient llmClient,
                         ToolRegistry toolRegistry, ObjectMapper objectMapper) {
        this.skillRegistry = skillRegistry;
        this.llmClient = llmClient;
        this.toolRegistry = toolRegistry;
        this.objectMapper = objectMapper;
    }

    // ──────────────────── 入口 ────────────────────

    /**
     * 尝试匹配 Skill 并处理。
     *
     * @return true = Skill 已接管，无需走正常 LLM 流程
     */
    public boolean tryHandle(String userId, String userMessage, ILinkClient client) throws IOException {
        // 1. 检查是否有待确认的上下文
        SkillContext pending = pendingConfirmations.get(userId);
        if (pending != null) {
            return handleConfirmationResponse(userId, userMessage, client, pending);
        }

        // 2. 语义匹配
        Optional<SkillRegistry.SkillMatchResult> match = skillRegistry.match(userMessage);
        if (match.isEmpty()) {
            return false; // 未命中，走正常流程
        }

        // 3. 命中 → 开始新的 Skill 流程
        Skill skill = match.get().skill();
        log.info("Skill 命中: {} userId={}", skill.name(), userId);

        SkillContext ctx = new SkillContext(userId, userMessage);
        ctx.setSkillName(skill.name());
        ctx.setClient(client);

        // Phase A: 槽位提取
        Map<String, String> slots = extractSlots(skill, userMessage);
        slots.forEach(ctx::putSlot);

        // 发送确认消息
        String confirmMsg = buildConfirmMessage(skill, ctx);
        client.sendText(userId, confirmMsg);

        // 等待确认
        ctx.markWaiting();
        pendingConfirmations.put(userId, ctx);
        return true;
    }

    // ──────────────────── 确认处理 ────────────────────

    private boolean handleConfirmationResponse(
            String userId, String userMessage, ILinkClient client, SkillContext ctx) throws IOException {

        String trimmed = userMessage.trim().toLowerCase(Locale.ROOT);

        // 取消
        if (CANCEL_WORDS.stream().anyMatch(w -> trimmed.equals(w) || trimmed.startsWith(w))) {
            pendingConfirmations.remove(userId);
            ctx.markAborted();
            client.sendText(userId, "已取消，有什么其他需要吗？");
            return true;
        }

        // 确认
        if (CONFIRM_WORDS.stream().anyMatch(w -> trimmed.equals(w) || trimmed.startsWith(w))) {
            pendingConfirmations.remove(userId);
            return executeAndReply(ctx);
        }

        // 既不是确认也不是取消 → 可能是补充信息，走正常流程
        pendingConfirmations.remove(userId);
        return false;
    }

    // ──────────────────── 执行 ────────────────────

    private boolean executeAndReply(SkillContext ctx) throws IOException {
        ctx.markExecuting();
        Skill skill = skillRegistry.all().stream()
                .filter(s -> s.name().equals(ctx.skillName()))
                .findFirst().orElse(null);
        if (skill == null) {
            ctx.client().sendText(ctx.userId(), "系统错误：Skill 未找到");
            return true;
        }

        // 通知用户开始执行
        ctx.client().sendText(ctx.userId(), "正在为你规划，请稍候...");

        // Phase B: 分步执行
        List<SkillStep> steps = skill.steps(ctx);
        for (SkillStep step : steps) {
            String input = ctx.resolve(step.inputExpr());
            log.info("Skill 执行步骤: {} tool={} input={}", step.name(), step.toolName(), input);

            if ("llm".equals(step.toolName())) {
                // LLM 步骤：用于中间处理
                LlmResponse resp = llmClient.call(input);
                ctx.addStepResult(new SkillContext.StepResult(
                        step.name(), "llm", input, resp.content(), true));
                continue;
            }

            try {
                String result = toolRegistry.execute(step.toolName(), ctx.userId(), input);
                boolean success = result != null && !result.startsWith("错误") && !result.startsWith("调用被拒绝");

                ctx.addStepResult(new SkillContext.StepResult(
                        step.name(), step.toolName(), input,
                        result != null ? result : "失败",
                        success));

                if (!success && step.importance() == StepImportance.REQUIRED) {
                    ctx.markAborted();
                    String errMsg = "抱歉，「" + step.name() + "」执行失败，暂时无法完成规划。";
                    ctx.client().sendText(ctx.userId(), errMsg);
                    return true;
                }

                if (!success) {
                    log.warn("Skill 可选步骤失败，跳过: {}", step.name());
                }

            } catch (Exception e) {
                log.error("Skill 步骤异常: {} — {}", step.name(), e.getMessage());
                ctx.addStepResult(new SkillContext.StepResult(
                        step.name(), step.toolName(), input, e.getMessage(), false));

                if (step.importance() == StepImportance.REQUIRED) {
                    ctx.markAborted();
                    ctx.client().sendText(ctx.userId(),
                            "抱歉，「" + step.name() + "」执行出错：" + e.getMessage());
                    return true;
                }
            }
        }

        // Phase C: LLM 汇总
        ctx.markDone();
        String summaryPrompt = skill.summaryPrompt(ctx);
        log.info("Skill 汇总 LLM prompt: {} 字", summaryPrompt.length());
        LlmResponse summaryResp = llmClient.call(summaryPrompt);
        ctx.client().sendText(ctx.userId(), summaryResp.content());

        return true;
    }

    // ──────────────────── 槽位提取 ────────────────────

    private Map<String, String> extractSlots(Skill skill, String userMessage) {
        String prompt = """
                从用户消息中提取以下信息，严格返回 JSON 对象，字段缺失填 ""：

                %s

                用户消息：%s

                只返回 JSON，不要其他内容。"""
                .formatted(skill.slotSchema().toPromptSnippet(), userMessage);

        LlmResponse resp = llmClient.call(prompt);
        String json = extractJson(resp.content());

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
                    }
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("Skill 槽位 JSON 解析失败: {} raw={}", e.getMessage(), json);
            return Map.of();
        }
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
        StringBuilder sb = new StringBuilder("已为你分析需求：\n");
        for (SlotSchema.SlotDef def : skill.slotSchema().slots()) {
            String value = ctx.slot(def.key());
            if (!value.isBlank()) {
                sb.append("  • ").append(def.label()).append("：").append(value).append("\n");
            }
        }
        sb.append("\n回复「确认」开始规划，回复「取消」退出。");
        return sb.toString();
    }
}
