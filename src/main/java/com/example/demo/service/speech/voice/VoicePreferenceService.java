package com.example.demo.service.speech.voice;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 用户 TTS 音色偏好的业务门面。
 *
 * <p>供 {@code VoiceHandler}、{@code voice_set} / {@code voice_list} 等 Tool 调用，
 * 负责读写偏好、格式化列表与切换反馈文案。</p>
 */
@Service
@RequiredArgsConstructor
public class VoicePreferenceService {

    private final VoiceCatalog catalog;
    private final UserVoicePreferenceStore preferenceStore;
    private final VoicePreferenceResolver resolver;

    /**
     * 获取用户当前生效的音色。
     *
     * @param userId 微信用户 id
     * @return 已解析的 {@link VoiceProfile}
     */
    public VoiceProfile currentProfile(String userId) {
        return resolver.resolve(userId);
    }

    /**
     * 格式化完整音色列表（含当前标记）。
     *
     * @param userId 微信用户 id
     * @return 多行文本，可直接回复用户
     */
    public String formatList(String userId) {
        return catalog.formatList(currentProfile(userId));
    }

    /**
     * 格式化当前音色一行说明。
     *
     * @param userId 微信用户 id
     * @return 含是否已自定义的提示文字
     */
    public String formatCurrent(String userId) {
        VoiceProfile current = currentProfile(userId);
        boolean customized = preferenceStore.getProfileId(userId).isPresent();
        if (customized) {
            return "当前音色：" + current.describe() + "（已自定义，发送 voice reset 恢复默认）";
        }
        return "当前音色：" + current.describe() + "（系统默认）";
    }

    /**
     * 按关键词切换音色或执行列表/重置/查询当前。
     *
     * @param userId  微信用户 id
     * @param keyword 命令参数，空则列出音色；reset/默认 恢复默认；否则按别名查找
     * @return 含待回复文案的 {@link SwitchResult}
     */
    public SwitchResult switchByKeyword(String userId, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return SwitchResult.message(formatList(userId));
        }
        String trimmed = keyword.trim();
        if (isResetKeyword(trimmed)) {
            preferenceStore.clear(userId);
            return SwitchResult.message("已恢复默认音色：" + catalog.defaultProfile().describe());
        }
        if (isCurrentKeyword(trimmed)) {
            return SwitchResult.message(formatCurrent(userId));
        }
        Optional<VoiceProfile> profile = catalog.find(trimmed);
        if (profile.isEmpty()) {
            return SwitchResult.message(catalog.unknownHint());
        }
        preferenceStore.set(userId, profile.get().id());
        return SwitchResult.message("已切换为 " + profile.get().describe() + "，后续语音回复将使用该音色。");
    }

    /**
     * 持久保存用户音色（供 voice_set Tool 调用）。
     *
     * @param userId  微信用户 id
     * @param profile 要保存的音色
     */
    public void applyPersistent(String userId, VoiceProfile profile) {
        preferenceStore.set(userId, profile.id());
    }

    /**
     * 清除用户自定义音色。
     *
     * @param userId 微信用户 id
     */
    public void reset(String userId) {
        preferenceStore.clear(userId);
    }

    /**
     * 生成持久切换成功的确认文案。
     *
     * @param profile 已切换的音色
     * @return 可直接回复用户的文字
     */
    public String confirmPersistent(VoiceProfile profile) {
        return "已切换为 " + profile.describe() + "，后续语音回复将使用该音色。";
    }

    /**
     * 按别名查找音色。
     *
     * @param alias 用户说的音色名，如「童声」「小宇」
     * @return 匹配到的音色；空别名时 empty
     */
    public Optional<VoiceProfile> findProfile(String alias) {
        if (alias == null || alias.isBlank()) return Optional.empty();
        return catalog.find(alias.trim());
    }

    /**
     * 返回未识别音色时的提示。
     *
     * @return 简短引导文案
     */
    public String unknownHint() {
        return catalog.unknownHint();
    }

    /** 判断是否为恢复默认关键词。 */
    private boolean isResetKeyword(String keyword) {
        return "reset".equalsIgnoreCase(keyword) || "default".equalsIgnoreCase(keyword)
                || "默认".equals(keyword);
    }

    /** 判断是否为查询当前音色关键词。 */
    private boolean isCurrentKeyword(String keyword) {
        return "current".equalsIgnoreCase(keyword) || "now".equalsIgnoreCase(keyword)
                || "当前".equals(keyword);
    }

    /**
     * voice 命令切换结果。
     *
     * @param message 应回复给用户的文字
     */
    public record SwitchResult(String message) {
        /**
         * 构造仅含回复文案的结果。
         *
         * @param text 回复内容
         * @return {@link SwitchResult} 实例
         */
        static SwitchResult message(String text) {
            return new SwitchResult(text);
        }
    }
}
