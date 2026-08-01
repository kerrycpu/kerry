package com.example.demo.agent.skill;

import com.example.demo.agent.memory.longterm.EmbeddingService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Skill 注册中心 —— 持有全部 Skill，提供语义意图匹配。
 *
 * <p>启动时对所有 Skill.description 做 embedding，收到用户消息时计算余弦相似度，
 * 超过阈值则返回匹配的 Skill。</p>
 */
@Slf4j
@Component
public class SkillRegistry {

    private final List<Skill> skills;
    private final EmbeddingService embeddingService;
    private final double matchThreshold;

    /** skill名称 → 预计算 description embedding */
    private final Map<String, float[]> skillEmbeddings = new LinkedHashMap<>();

    /**
     * @param skills          所有 Skill 实现（Spring 自动注入）
     * @param embeddingService 向量化服务
     * @param matchThreshold   匹配阈值（0~1）
     */
    public SkillRegistry(
            List<Skill> skills,
            EmbeddingService embeddingService,
            @Value("${agent.skill.match-threshold:0.60}") double matchThreshold) {
        this.skills = skills;
        this.embeddingService = embeddingService;
        this.matchThreshold = matchThreshold;
    }

    @PostConstruct
    void init() {
        for (Skill skill : skills) {
            Optional<float[]> emb = embeddingService.embed(skill.description());
            emb.ifPresentOrElse(
                    e -> {
                        skillEmbeddings.put(skill.name(), e);
                        log.info("Skill 注册: {} (desc={})", skill.name(), skill.description());
                    },
                    () -> log.warn("Skill {} embedding 失败，将无法匹配", skill.name())
            );
        }
    }

    /**
     * 语义匹配：对用户消息做 embedding，与所有 Skill 描述比较余弦相似度。
     *
     * @param userMessage 用户消息
     * @return 最佳匹配的 Skill；无匹配时返回 empty
     */
    public Optional<SkillMatchResult> match(String userMessage) {
        if (userMessage == null || userMessage.isBlank() || skillEmbeddings.isEmpty()) {
            return Optional.empty();
        }

        // 关键词预过滤：如果 skill 定义了 triggerKeywords，用户消息必须包含至少一个
        String msgLower = userMessage.toLowerCase(Locale.ROOT);
        List<Skill> candidates = skills.stream()
                .filter(s -> {
                    List<String> keywords = s.triggerKeywords();
                    if (keywords.isEmpty()) return true; // 无关键词 → 通过
                    return keywords.stream().anyMatch(k -> msgLower.contains(k.toLowerCase(Locale.ROOT)));
                })
                .toList();

        if (candidates.isEmpty()) {
            log.info("Skill 匹配：关键词预过滤无命中 msg={}", userMessage);
            return Optional.empty();
        }

        Optional<float[]> queryEmb = embeddingService.embed(userMessage);
        if (queryEmb.isEmpty()) {
            log.warn("Skill 匹配：用户消息 embedding 失败");
            return Optional.empty();
        }

        String matchedSkill = null;
        double bestScore = 0;

        for (var entry : skillEmbeddings.entrySet()) {
            // 再次确认候选（skillEmbeddings 的 key 是 skillName）
            boolean inCandidates = candidates.stream().anyMatch(s -> s.name().equals(entry.getKey()));
            if (!inCandidates) continue;
            double score = cosineSimilarity(queryEmb.get(), entry.getValue());
            if (score > bestScore) {
                bestScore = score;
                matchedSkill = entry.getKey();
            }
        }

        if (matchedSkill != null && bestScore >= matchThreshold) {
            final String name = matchedSkill;
            Skill skill = skills.stream()
                    .filter(s -> s.name().equals(name))
                    .findFirst()
                    .orElse(null);
            if (skill != null) {
                log.info("Skill 匹配: {} (score={})", name, String.format("%.2f", bestScore));
                return Optional.of(new SkillMatchResult(skill, bestScore));
            }
        }

        log.info("Skill 匹配：未命中 (best={} score={})",
                matchedSkill, String.format("%.2f", bestScore));
        return Optional.empty();
    }

    /** 获取全部已注册 Skill */
    public List<Skill> all() {
        return List.copyOf(skills);
    }

    private static double cosineSimilarity(float[] a, float[] b) {
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) return 0;
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    /**
     * 匹配结果。
     */
    public record SkillMatchResult(Skill skill, double score) {}
}
