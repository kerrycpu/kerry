package com.example.demo.service.culture;

/**
 * 文化关系图中的一个点：文明圈或文化区。
 *
 * <p>{@code parentId} 为空表示世界层节点。</p>
 *
 * @param id          稳定标识，如 {@code zhonghua}
 * @param parentId    父节点 id；空表示世界层
 * @param kind        类型，如 {@code sphere} 或 {@code region}
 * @param name        规范名，如「中华文明」
 * @param displayName 当前层显示名，如「中国」
 * @param wikidataId  可选 Wikidata 对齐 id
 * @param existFrom   大约起始年，负数为公元前；空表示未知
 * @param existTo     大约结束年；空表示仍延续或未知
 * @param lng         布局用大致经度
 * @param lat         布局用大致纬度
 */
public record CultureNode(
        String id,
        String parentId,
        String kind,
        String name,
        String displayName,
        String wikidataId,
        Integer existFrom,
        Integer existTo,
        Double lng,
        Double lat) {
}
