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
                || message.contains("压缩") || message.contains("一页") || message.contains("压成")
                || message.contains("改") || message.contains("分段") || message.contains("排版");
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

    /**
     * 是否像对上一版简历的修订（不必再发文件或粘贴全文；指令可较长）。
     *
     * @param message 用户消息；可为 null
     * @return 点名栏目或排版并要求修改时 true
     */
    public static boolean looksLikeResumeRevision(String message) {
        if (message == null || message.isBlank() || looksLikePastedResume(message)) {
            return false;
        }
        boolean mentionsPart = message.contains("专业技能") || message.contains("教育")
                || message.contains("证书") || message.contains("排版") || message.contains("分段")
                || message.contains("实习") || message.contains("项目") || message.contains("自我评价")
                || message.contains("简历") || message.contains("语言") || message.contains("技术栈")
                || message.contains("头像") || message.contains("证件照");
        boolean wantsChange = message.contains("改") || message.contains("分段") || message.contains("删")
                || message.contains("加") || message.contains("换") || message.contains("优化")
                || message.contains("压缩") || message.contains("排") || message.contains("不要")
                || message.contains("重复") || message.contains("拆") || message.contains("区分")
                || message.contains("贴");
        return mentionsPart && wantsChange;
    }

    /**
     * 是否像给已有简历贴证件照（桌面合成 prompt、微信纯图、或口头说头像）。
     *
     * @param message 用户消息；可为 null
     * @return 本轮应按发图贴头像处理时 true
     */
    public static boolean looksLikeResumePhotoMessage(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        if ("[图片消息]".equals(message.trim())) {
            return true;
        }
        if (message.contains("用户发送了一张图片")) {
            return true;
        }
        return message.contains("头像") || message.contains("证件照")
                || message.contains("大头") || message.contains("一寸")
                || message.contains("两寸") || message.contains("简历照片");
    }

    /**
     * 除贴图外是否还要改文字结构（技能分段、重新生成等）。纯发图则 false。
     *
     * @param message 用户消息；可为 null
     * @return 需要 LLM 重抽结构时 true
     */
    public static boolean needsContentRewrite(String message) {
        if (looksLikePastedResume(message) || looksLikeResumeRequest(message)) {
            return true;
        }
        if (!looksLikeResumeRevision(message)) {
            return false;
        }
        boolean onlyPhoto = looksLikeResumePhotoMessage(message)
                && !message.contains("专业技能") && !message.contains("教育")
                && !message.contains("实习") && !message.contains("项目")
                && !message.contains("分段") && !message.contains("语言")
                && !message.contains("技术栈") && !message.contains("自我评价");
        return !onlyPhoto;
    }
}
