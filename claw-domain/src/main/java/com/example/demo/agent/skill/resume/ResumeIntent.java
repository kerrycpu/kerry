package com.example.demo.agent.skill.resume;

/**
 * 一页简历意图判定：生成/压缩动作，或用户直接粘贴完整简历正文。
 *
 * <p>长正文里常出现「订单状态」「打车」「点餐」等词，必须在麦当劳/出行快路之前
 * 识别，否则会误进 Chat 并把上一份 PDF 再发一遍。</p>
 */
public final class ResumeIntent {

    private ResumeIntent() {
    }

    /**
     * 是否应进入简历 Workflow。
     *
     * @param message 用户消息；可为 null
     * @return 含生成类动作，或像完整粘贴正文时 true
     */
    public static boolean looksLikeResumeRequest(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        if (looksLikePastedResume(message)) {
            return true;
        }
        if (!message.contains("简历")) {
            return false;
        }
        return message.contains("生成") || message.contains("做") || message.contains("优化")
                || message.contains("压缩") || message.contains("一页") || message.contains("压成");
    }

    /**
     * 是否像用户粘贴的完整简历正文（应优先于上传文件/旧 PDF）。
     *
     * @param message 用户消息；可为 null
     * @return 含「这是简历内容」或同时具备多个简历栏目时 true
     */
    public static boolean looksLikePastedResume(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        if (message.contains("这是简历内容") && message.length() >= 50) {
            return true;
        }
        if (message.length() < 300) {
            return false;
        }
        int sections = 0;
        if (message.contains("教育经历")) {
            sections++;
        }
        if (message.contains("实习经历") || message.contains("工作经历")) {
            sections++;
        }
        if (message.contains("项目经历")) {
            sections++;
        }
        if (message.contains("个人总结")) {
            sections++;
        }
        return sections >= 2;
    }
}
