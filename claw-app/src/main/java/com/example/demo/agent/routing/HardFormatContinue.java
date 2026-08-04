package com.example.demo.agent.routing;

import com.example.demo.agent.skill.mcdonalds.McDonaldsIntent;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSession;

/**
 * 方案 B：仅硬格式输入可规则 CONTINUE（手机号 / OTP / Token）。
 */
public final class HardFormatContinue {

    private HardFormatContinue() {
    }

    /**
     * 麦当劳绑定态下是否命中硬格式续聊。
     *
     * @param userMessage     用户消息
     * @param mcdSessionState 麦当劳状态名
     * @return true 应 continue_mcdonalds 且不调路由 LLM
     */
    public static boolean matchesMcdonaldsBind(String userMessage, String mcdSessionState) {
        if (userMessage == null || userMessage.isBlank() || mcdSessionState == null) {
            return false;
        }
        McDonaldsSession.State state;
        try {
            state = McDonaldsSession.State.valueOf(mcdSessionState);
        } catch (IllegalArgumentException e) {
            return false;
        }
        String trimmed = userMessage.trim();
        return switch (state) {
            case WAITING_BIND_PHONE -> McDonaldsIntent.isPhone(trimmed);
            case WAITING_BIND_OTP -> McDonaldsIntent.isOtpCode(trimmed);
            case WAITING_BIND_TOKEN -> McDonaldsIntent.looksLikeMcpToken(trimmed);
            default -> false;
        };
    }
}
