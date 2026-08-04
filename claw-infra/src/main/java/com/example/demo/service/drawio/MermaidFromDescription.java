package com.example.demo.service.drawio;

/**
 * 将自然语言步骤描述快速转为简单 Mermaid 流程图（无 LLM 调用）。
 */
public final class MermaidFromDescription {

    private MermaidFromDescription() {}

    /**
     * 从「A→B→C」类描述生成 flowchart TD。
     *
     * @param description 步骤描述
     * @return Mermaid 源码；无法解析时返回 {@code null}
     */
    public static String toFlowchart(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        String normalized = description
                .replace("开始", "")
                .replace("结束", "")
                .replace("→", "->");
        String[] parts = normalized.split("->|、|，|,|;|；|\\n");
        java.util.List<String> steps = java.util.Arrays.stream(parts)
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .limit(12)
                .toList();
        if (steps.size() < 2) {
            return null;
        }
        StringBuilder sb = new StringBuilder("flowchart TD\n");
        for (int i = 0; i < steps.size(); i++) {
            char id = (char) ('A' + i);
            sb.append("    ").append(id).append("[\"").append(escapeLabel(steps.get(i))).append("\"]\n");
        }
        for (int i = 0; i < steps.size() - 1; i++) {
            sb.append("    ").append((char) ('A' + i)).append(" --> ")
                    .append((char) ('A' + i + 1)).append("\n");
        }
        return sb.toString();
    }

    private static String escapeLabel(String text) {
        return text.replace("\"", "'");
    }
}
