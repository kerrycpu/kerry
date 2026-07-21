package com.example.demo.service.speech.voice;

/**
 * TTS 音色定义，对应百度 per 参数及用户可见名称。
 *
 * @param id          内部标识，如 xiaomei、xiaoyao
 * @param displayName 展示名，如「度小美」
 * @param tag         简短标签，如「女声」「童声」
 * @param baiduPer    百度 TTS per 参数值
 */
public record VoiceProfile(
        String id,
        String displayName,
        String tag,
        int baiduPer) {

    /**
     * 生成用户可读的一行描述。
     *
     * @return 如「度小美（女声）」
     */
    public String describe() {
        return displayName + "（" + tag + "）";
    }
}
