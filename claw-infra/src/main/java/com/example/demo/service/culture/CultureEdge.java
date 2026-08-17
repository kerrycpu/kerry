package com.example.demo.service.culture;

/**
 * 文化关系图中的一条带出处的传播边。
 *
 * <p>边写在最具体的两点上；视野汇总时再提升到当前层。</p>
 *
 * @param id          边标识（内存库自增；PostgreSQL 为序列）
 * @param fromId      起点节点 id
 * @param toId        终点节点 id
 * @param medium      被传播物，如「汉字」「佛教」
 * @param timeFrom    大约起始年；空表示开区间
 * @param timeTo      大约结束年；空表示开区间
 * @param timeLabel   给人看的时间，如「5–9 世纪」
 * @param confidence  {@code certain}、{@code likely} 或 {@code disputed}
 * @param sourceTitle 出处标题，必填
 * @param sourceUrl   可打开的出处链接；可与 {@code sourceCite} 二选一
 * @param sourceCite  无 URL 时的文献信息；可与 {@code sourceUrl} 二选一
 * @param note        争议说明等
 */
public record CultureEdge(
        long id,
        String fromId,
        String toId,
        String medium,
        Integer timeFrom,
        Integer timeTo,
        String timeLabel,
        String confidence,
        String sourceTitle,
        String sourceUrl,
        String sourceCite,
        String note) {
}
