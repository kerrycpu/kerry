package com.example.demo.agent.skill.culture;

import java.util.List;

/**
 * 结构化非遗/传统文化知识条目。
 *
 * @param name      名称
 * @param aliases   别名
 * @param category  门类
 * @param region    地域
 * @param history   历史背景
 * @param features  艺术特点
 * @param process   制作工艺
 * @param culture   文化意义
 * @param related   相关文化
 * @param modern    现代发展
 */
public record HeritageEntry(
        String name,
        List<String> aliases,
        String category,
        String region,
        String history,
        String features,
        String process,
        String culture,
        String related,
        String modern) {

    /**
     * @return 别名列表（永不 null）
     */
    public List<String> aliasesOrEmpty() {
        return aliases == null ? List.of() : aliases;
    }
}
