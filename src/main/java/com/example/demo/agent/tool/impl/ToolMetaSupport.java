package com.example.demo.agent.tool.impl;

import java.util.Locale;
import java.util.regex.Pattern;

/** 识别用户在询问 Tool 本身（有哪些工具 / 有没有某 tool），而非要使用某功能。 */
final class ToolMetaSupport {

    private static final Pattern META_TOOL_INQUIRY = Pattern.compile(
            "(?:有没有|是否有|有没有|存在|支持).{0,12}(?:tool|工具)|"
                    + "(?:tool|工具).{0,12}(?:吗|么|\\?)|"
                    + "(?:有哪些|有什么|列出|能用|可用).{0,12}(?:tool|工具)|"
                    + "(?:系统|现在|当前).{0,8}(?:里|中)?.{0,6}(?:有哪些|有什么).{0,8}(?:tool|工具)",
            Pattern.CASE_INSENSITIVE);

    private ToolMetaSupport() {}

    static boolean isMetaToolInquiry(String message) {
        if (message == null || message.isBlank()) return false;
        String normalized = message.toLowerCase(Locale.ROOT);
        if (!normalized.contains("tool") && !normalized.contains("工具")) {
            return false;
        }
        return META_TOOL_INQUIRY.matcher(message).find();
    }
}
