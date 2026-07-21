package com.example.demo.service.speech.voice;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 可选 TTS 音色目录，内置百度发音人及别名映射。
 *
 * <p>支持通过 id、展示名、标签或口语别名（如「女声」「童声」）查找音色。</p>
 */
@Component
public class VoiceCatalog {

    private final Map<String, VoiceProfile> byId = new LinkedHashMap<>();
    private final Map<String, VoiceProfile> byAlias = new LinkedHashMap<>();
    private final VoiceProfile defaultProfile;

    /**
     * 初始化内置音色列表，并读取默认音色配置。
     *
     * @param defaultVoiceId 默认音色 id，对应 {@code baidu.tts.default-voice}，无效时回退 xiaoyao
     */
    public VoiceCatalog(@Value("${baidu.tts.default-voice:xiaoyao}") String defaultVoiceId) {
        register(new VoiceProfile("xiaomei", "度小美", "女声", 0),
                "女声", "女", "小美", "度小美");
        register(new VoiceProfile("xiaoyu", "度小宇", "男声", 1),
                "男声", "男", "小宇", "度小宇");
        register(new VoiceProfile("xiaoyao", "度逍遥", "男声", 5003),
                "逍遥", "度逍遥", "默认");
        register(new VoiceProfile("yaya", "度丫丫", "童声", 4),
                "童声", "儿童", "童", "丫丫", "度丫丫");

        defaultProfile = byId.getOrDefault(defaultVoiceId, byId.get("xiaoyao"));
    }

    /** 注册一个音色及其可识别别名。 */
    private void register(VoiceProfile profile, String... aliases) {
        byId.put(profile.id(), profile);
        byAlias.put(normalize(profile.id()), profile);
        byAlias.put(normalize(profile.displayName()), profile);
        byAlias.put(normalize(profile.tag()), profile);
        for (String alias : aliases) {
            byAlias.put(normalize(alias), profile);
        }
    }

    /**
     * 返回系统默认音色。
     *
     * @return 配置的默认 {@link VoiceProfile}
     */
    public VoiceProfile defaultProfile() {
        return defaultProfile;
    }

    /**
     * 返回所有可选音色（不可变列表）。
     *
     * @return 内置音色列表
     */
    public List<VoiceProfile> all() {
        return List.copyOf(byId.values());
    }

    /**
     * 按关键词或别名查找音色。
     *
     * @param keyword 用户输入，如「女声」「reset」「默认」
     * @return 匹配的音色；空关键词未匹配时返回 empty；reset/默认 返回系统默认音色
     */
    public Optional<VoiceProfile> find(String keyword) {
        if (keyword == null || keyword.isBlank()) return Optional.empty();
        String key = normalize(keyword);
        if ("default".equals(key) || "reset".equals(key) || "默认".equals(key)) {
            return Optional.of(defaultProfile);
        }
        VoiceProfile byIdHit = byId.get(key);
        if (byIdHit != null) return Optional.of(byIdHit);
        return Optional.ofNullable(byAlias.get(key));
    }

    /**
     * 按内部 id 精确查找音色。
     *
     * @param profileId 音色 id，如 xiaomei
     * @return 对应音色，不存在时 empty
     */
    public Optional<VoiceProfile> findById(String profileId) {
        return Optional.ofNullable(byId.get(profileId));
    }

    /**
     * 格式化音色列表文本，供 voice / voice_list 命令展示。
     *
     * @param current 当前用户使用的音色，用于标记「← 当前」
     * @return 多行可读列表字符串
     */
    public String formatList(VoiceProfile current) {
        StringBuilder sb = new StringBuilder("语音回复可选音色：\n");
        for (VoiceProfile profile : all()) {
            sb.append("  ").append(profile.id())
                    .append(" - ").append(profile.describe());
            if (profile.id().equals(current.id())) sb.append("  ← 当前");
            sb.append("\n");
        }
        sb.append("\n切换：voice 女声 / 音色 童声\n");
        sb.append("恢复默认：voice reset\n");
        sb.append("也可说：以后用女声、用童声告诉我…");
        return sb.toString().trim();
    }

    /**
     * 未识别音色时的简短提示。
     *
     * @return 包含可用标签示例的提示文字
     */
    public String unknownHint() {
        List<String> samples = new ArrayList<>();
        for (VoiceProfile profile : all()) {
            samples.add(profile.tag());
        }
        return "未识别的音色，可以说：" + String.join("、", samples)
                + "。发送 voice 查看完整列表。";
    }

    /** 规范化查找键：trim + 小写。 */
    private static String normalize(String text) {
        return text.trim().toLowerCase(Locale.ROOT);
    }
}
