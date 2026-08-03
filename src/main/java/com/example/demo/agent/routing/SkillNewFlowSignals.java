package com.example.demo.agent.routing;

import java.util.Locale;

/**
 * 进行中会话的「显式换单」共用信号。
 *
 * <p>与各 Skill 实体新开（新路线、新点餐、新规划）配合；短答续聊不得命中。</p>
 */
public final class SkillNewFlowSignals {

    private SkillNewFlowSignals() {
    }

    /**
     * 是否含显式换单词（重新/换一单/不要这个了等）。
     *
     * @param message 用户消息
     * @return true 表示用户在换任务
     */
    public static boolean explicitRestart(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String m = message.trim().toLowerCase(Locale.ROOT);
        return containsAny(m,
                "重新", "重来", "换一单", "换一个", "不要这个了",
                "另外叫", "另外点", "另外规划", "新的一单", "新开一单",
                "改成规划", "改去", "重新打车", "重新叫车", "重新点餐", "重新点",
                "重新规划", "重规划");
    }

    private static boolean containsAny(String text, String... keys) {
        for (String k : keys) {
            if (text.contains(k)) {
                return true;
            }
        }
        return false;
    }
}
