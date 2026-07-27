package com.example.demo.agent.memory.longterm;

/**
 * 检测用户是否明确要求「记住」某信息。
 */
public final class RememberIntentDetector {

    private RememberIntentDetector() {
    }

    /**
     * @param text 用户消息
     * @return 是否包含记住意图（如「记住」「帮我记」）
     */
    public static boolean matches(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String normalized = text.trim();
        return normalized.contains("记住")
                || normalized.contains("帮我记")
                || normalized.contains("请记")
                || normalized.contains("要记得");
    }
}
