package com.example.demo.agent.routing;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 方案 B：仅硬格式输入可规则 CONTINUE（手机号 / OTP / Token）。
 *
 * <p>解析逻辑与域内麦当劳绑定输入兼容（含「[用户追加]」合并消息），但不依赖 claw-domain。</p>
 */
public final class HardFormatContinue {

    private static final Pattern PHONE = Pattern.compile("^1\\d{10}$");
    private static final Pattern PHONE_IN_TEXT = Pattern.compile("(1\\d{10})");
    private static final Pattern OTP = Pattern.compile("^\\d{6}$");
    private static final Pattern OTP_IN_TEXT = Pattern.compile("(?<!\\d)(\\d{6})(?!\\d)");
    private static final String USER_APPEND_MARKER = "[用户追加]";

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
        return switch (mcdSessionState) {
            case "WAITING_BIND_PHONE" -> findPhone(userMessage).isPresent();
            case "WAITING_BIND_OTP" -> findOtpCode(userMessage).isPresent();
            case "WAITING_BIND_TOKEN" -> findMcpToken(userMessage).isPresent();
            default -> false;
        };
    }

    private static Optional<String> findPhone(String text) {
        String last = lastUserSegment(text);
        if (PHONE.matcher(last).matches()) {
            return Optional.of(last);
        }
        Matcher matcher = PHONE_IN_TEXT.matcher(text);
        String found = null;
        while (matcher.find()) {
            found = matcher.group(1);
        }
        return found == null ? Optional.empty() : Optional.of(found);
    }

    private static Optional<String> findOtpCode(String text) {
        String last = lastUserSegment(text);
        if (OTP.matcher(last).matches()) {
            return Optional.of(last);
        }
        Matcher matcher = OTP_IN_TEXT.matcher(text);
        String found = null;
        while (matcher.find()) {
            found = matcher.group(1);
        }
        return found == null ? Optional.empty() : Optional.of(found);
    }

    private static Optional<String> findMcpToken(String text) {
        String last = lastUserSegment(text);
        if (last.length() >= 16 && !last.contains(" ")) {
            return Optional.of(last);
        }
        for (String line : text.split("\\R")) {
            String t = line.trim();
            if (t.length() >= 16 && !t.contains(" ") && !t.startsWith(USER_APPEND_MARKER)) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }

    private static String lastUserSegment(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        int idx = text.lastIndexOf(USER_APPEND_MARKER);
        if (idx >= 0) {
            return text.substring(idx + USER_APPEND_MARKER.length()).trim();
        }
        return text.trim();
    }
}
