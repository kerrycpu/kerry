package com.example.demo.agent.skill;

import com.example.demo.service.reply.ReplySender;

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
        /** 执行中被 LLM 中断，等待用户补充信息 */
        WAITING_SUPPLEMENT,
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
    private ReplySender sender;
    private final Map<String, String> slots = new LinkedHashMap<>();
    private final List<StepResult> stepResults = new ArrayList<>();
    /** LLM 反问用户时收集的问答记录 */
    private final List<String> supplementNotes = new ArrayList<>();
    /** 当 LLM 中断等待用户补充信息时，从哪一步恢复 */
    private int resumeFromStep = 0;
    /** LLM 中断时要问用户的问题 */
    private String supplementQuestion = "";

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
    public void markWaitingSupplement(int resumeFrom, String question) {
        this.state = State.WAITING_SUPPLEMENT;
        this.resumeFromStep = resumeFrom;
        this.supplementQuestion = question;
    }

    // ── basics ──

    public String userId() { return userId; }
    public String userMessage() { return userMessage; }
    public String skillName() { return skillName; }
    public void setSkillName(String name) { this.skillName = name; }
    public ReplySender sender() { return sender; }
    public void setSender(ReplySender sender) { this.sender = sender; }

    // ── slots ──

    public Map<String, String> slots() { return slots; }
    public void putSlot(String key, String value) { slots.put(key, value); }
    public String slot(String key) { return slots.getOrDefault(key, ""); }

    // ── step results ──

    public List<StepResult> stepResults() { return stepResults; }
    public void addStepResult(StepResult r) { stepResults.add(r); }

    /**
     * 替换同名步骤的最近一次结果；不存在则追加。
     *
     * @param stepName   步骤名
     * @param newResult  新结果
     */
    public void replaceStepResult(String stepName, StepResult newResult) {
        for (int i = stepResults.size() - 1; i >= 0; i--) {
            if (stepResults.get(i).stepName().equals(stepName)) {
                stepResults.set(i, newResult);
                return;
            }
        }
        stepResults.add(newResult);
    }

    /**
     * 查找指定步骤的最近一次结果。
     *
     * @param stepName 步骤名
     * @return 结果；未执行过则 empty
     */
    public java.util.Optional<StepResult> findStepResult(String stepName) {
        for (int i = stepResults.size() - 1; i >= 0; i--) {
            if (stepResults.get(i).stepName().equals(stepName)) {
                return java.util.Optional.of(stepResults.get(i));
            }
        }
        return java.util.Optional.empty();
    }
    /** 最近一次步骤结果，无结果时返回 null */
    public StepResult lastStepResult() {
        return stepResults.isEmpty() ? null : stepResults.get(stepResults.size() - 1);
    }

    // ── convenience ──

    /** 用槽位值解析输入表达式中的 {slots.key}、{weather_city} 等占位符 */
    public String resolve(String expr) {
        String result = expr;
        for (var entry : slots.entrySet()) {
            result = result.replace("{slots." + entry.getKey() + "}", entry.getValue());
        }
        result = result.replace("{weather_city}", weatherCity());
        result = result.replace("{train_from}", trainFromStation());
        result = result.replace("{train_to}", trainToStation());
        result = result.replaceAll("\\{slots\\.\\w+}", "");
        return result;
    }

    /**
     * 火车票到达站：优先 train_to，否则 destination。
     *
     * @return 站名或地区名
     */
    public String trainToStation() {
        if (!slot("train_to").isBlank()) {
            return slot("train_to");
        }
        return slot("destination");
    }

    /**
     * 火车票出发站：优先 train_from，否则 origin。
     *
     * @return 站名或城市名
     */
    public String trainFromStation() {
        if (!slot("train_from").isBlank()) {
            return slot("train_from");
        }
        return slot("origin");
    }

    /**
     * 天气查询用的城市名：优先已解析的 weather_city，其次 city，最后 destination。
     *
     * @return 城市名；可能为空
     */
    public String weatherCity() {
        if (!slot("weather_city").isBlank()) {
            return slot("weather_city");
        }
        if (!slot("city").isBlank()) {
            return slot("city");
        }
        return slot("destination");
    }

    // ── supplement / resume ──

    public int resumeFromStep() { return resumeFromStep; }
    public void setResumeFromStep(int i) { this.resumeFromStep = i; }
    public String supplementQuestion() { return supplementQuestion; }
    public void addSupplementNote(String note) { supplementNotes.add(note); }
    public List<String> supplementNotes() { return supplementNotes; }

    // ── step result ──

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
