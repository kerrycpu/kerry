package com.example.demo.agent.skill;

import com.github.wechat.ilink.sdk.ILinkClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Skill 执行上下文 —— 贯穿整个工作流生命周期的状态。
 *
 * <p>生命周期：IDLE → WAITING_CONFIRMATION → EXECUTING → DONE / ABORTED</p>
 */
public class SkillContext {

    public enum State {
        /** 初始状态 */
        IDLE,
        /** 槽位已提取，等待用户确认 */
        WAITING_CONFIRMATION,
        /** 正在执行步骤 */
        EXECUTING,
        /** 执行完成 */
        DONE,
        /** 执行中断 */
        ABORTED
    }

    private final String userId;
    private final String userMessage;
    private State state = State.IDLE;
    private String skillName;
    private ILinkClient client;
    private final Map<String, String> slots = new LinkedHashMap<>();
    private final List<StepResult> stepResults = new ArrayList<>();

    public SkillContext(String userId, String userMessage) {
        this.userId = userId;
        this.userMessage = userMessage;
    }

    // ── state ──

    public State state() { return state; }
    public void markWaiting() { this.state = State.WAITING_CONFIRMATION; }
    public void markExecuting() { this.state = State.EXECUTING; }
    public void markDone() { this.state = State.DONE; }
    public void markAborted() { this.state = State.ABORTED; }

    // ── basics ──

    public String userId() { return userId; }
    public String userMessage() { return userMessage; }
    public String skillName() { return skillName; }
    public void setSkillName(String name) { this.skillName = name; }
    public ILinkClient client() { return client; }
    public void setClient(ILinkClient client) { this.client = client; }

    // ── slots ──

    public Map<String, String> slots() { return slots; }
    public void putSlot(String key, String value) { slots.put(key, value); }
    public String slot(String key) { return slots.getOrDefault(key, ""); }

    // ── step results ──

    public List<StepResult> stepResults() { return stepResults; }
    public void addStepResult(StepResult r) { stepResults.add(r); }

    // ── convenience ──

    /** 用槽位值解析输入表达式中的 {slots.key} 占位符 */
    public String resolve(String expr) {
        String result = expr;
        for (var entry : slots.entrySet()) {
            result = result.replace("{slots." + entry.getKey() + "}", entry.getValue());
        }
        return result;
    }

    /**
     * 单步执行结果。
     */
    public record StepResult(
            String stepName,
            String toolName,
            String input,
            String output,
            boolean success
    ) {}
}
