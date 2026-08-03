package com.example.demo.agent.skill.culture;

/**
 * Culture 探索型任务上下文（挂在 Agent 侧会话，非固定步骤锁）。
 *
 * @param topic            当前主题
 * @param category         门类（识图后可填）
 * @param lastVisualDesc   最近视觉描述
 * @param pendingAsk       上轮追问类型：topic / empty
 * @param updatedAtMillis  更新时间
 */
public record CultureTaskContext(
        String topic,
        String category,
        String lastVisualDesc,
        String pendingAsk,
        long updatedAtMillis) {

    /**
     * @param now 当前时间毫秒
     * @return 空任务上下文
     */
    public static CultureTaskContext empty(long now) {
        return new CultureTaskContext("", "", "", "", now);
    }

    /**
     * @param now 当前时间
     * @return trim 后的副本
     */
    public CultureTaskContext normalized(long now) {
        return new CultureTaskContext(
                nullToEmpty(topic),
                nullToEmpty(category),
                nullToEmpty(lastVisualDesc),
                nullToEmpty(pendingAsk),
                now);
    }

    /**
     * @param field 槽位名
     * @param value 值
     * @param now   时间
     * @return 更新后的上下文
     */
    public CultureTaskContext withSlot(String field, String value, long now) {
        String v = value == null ? "" : value.trim();
        return switch (field == null ? "" : field.toLowerCase()) {
            case "topic" -> new CultureTaskContext(v, category, lastVisualDesc, pendingAsk, now);
            case "category" -> new CultureTaskContext(topic, v, lastVisualDesc, pendingAsk, now);
            case "lastvisualdesc", "visualdesc" ->
                    new CultureTaskContext(topic, category, v, pendingAsk, now);
            case "pendingask" -> new CultureTaskContext(topic, category, lastVisualDesc, v, now);
            default -> this;
        };
    }

    /**
     * @return 是否像进行中任务
     */
    public boolean isActive() {
        return (topic != null && !topic.isBlank())
                || (pendingAsk != null && !pendingAsk.isBlank())
                || (lastVisualDesc != null && !lastVisualDesc.isBlank());
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v.trim();
    }
}
