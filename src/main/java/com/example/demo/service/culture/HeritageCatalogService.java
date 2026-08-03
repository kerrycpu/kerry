package com.example.demo.service.culture;

import com.example.demo.agent.skill.culture.HeritageEntry;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 非遗种子目录：从 classpath 加载结构化条目并按名称/别名查找。
 *
 * <p>供 Culture LOOKUP 使用；未命中时由上层降级搜索。</p>
 */
@Slf4j
@Service
public class HeritageCatalogService {

    private final ObjectMapper objectMapper;
    private final List<HeritageEntry> entries = new ArrayList<>();

    /**
     * @param objectMapper JSON 解析
     */
    public HeritageCatalogService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 启动时加载种子数据。
     */
    @PostConstruct
    public void loadSeed() {
        try (InputStream in = new ClassPathResource("culture/heritage-seed.json").getInputStream()) {
            JsonNode root = objectMapper.readTree(in);
            if (!root.isArray()) {
                log.warn("heritage-seed.json 根节点不是数组");
                return;
            }
            for (JsonNode n : root) {
                entries.add(parseEntry(n));
            }
            log.info("非遗种子目录加载完成：{} 条", entries.size());
        } catch (Exception e) {
            log.error("加载非遗种子失败: {}", e.getMessage());
        }
    }

    /**
     * 按名称或别名查找条目（忽略大小写与首尾空白）。
     *
     * @param nameOrAlias 名称或别名
     * @return 命中条目
     */
    public Optional<HeritageEntry> findByNameOrAlias(String nameOrAlias) {
        if (nameOrAlias == null || nameOrAlias.isBlank()) {
            return Optional.empty();
        }
        String key = normalize(nameOrAlias);
        for (HeritageEntry e : entries) {
            if (normalize(e.name()).equals(key)) {
                return Optional.of(e);
            }
            for (String alias : e.aliasesOrEmpty()) {
                if (normalize(alias).equals(key)) {
                    return Optional.of(e);
                }
            }
        }
        // 包含匹配：查询「苏绣技艺」命中「苏绣」
        for (HeritageEntry e : entries) {
            if (key.contains(normalize(e.name())) || normalize(e.name()).contains(key)) {
                return Optional.of(e);
            }
            for (String alias : e.aliasesOrEmpty()) {
                String a = normalize(alias);
                if (key.contains(a) || a.contains(key)) {
                    return Optional.of(e);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * @return 已加载条目数（测试用）
     */
    public int size() {
        return entries.size();
    }

    /**
     * 测试用：清空并注入条目。
     *
     * @param seeded 条目列表
     */
    public void replaceAllForTests(List<HeritageEntry> seeded) {
        entries.clear();
        if (seeded != null) {
            entries.addAll(seeded);
        }
    }

    private HeritageEntry parseEntry(JsonNode n) {
        List<String> aliases = new ArrayList<>();
        if (n.path("aliases").isArray()) {
            n.path("aliases").forEach(a -> aliases.add(a.asText("").trim()));
        }
        return new HeritageEntry(
                n.path("name").asText("").trim(),
                List.copyOf(aliases),
                n.path("category").asText("").trim(),
                n.path("region").asText("").trim(),
                n.path("history").asText("").trim(),
                n.path("features").asText("").trim(),
                n.path("process").asText("").trim(),
                n.path("culture").asText("").trim(),
                n.path("related").asText("").trim(),
                n.path("modern").asText("").trim());
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }
}
