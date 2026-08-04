package com.example.demo.service.kaiqiu;

/**
 * 开球网（乒乓球积分赛）查询服务。
 *
 * <p>基于开球网小程序非公开接口，需配置账号做静默登录。</p>
 */
public interface KaiqiuService {

    /**
     * 查询积分赛列表。
     *
     * @param city 城市名，如「杭州」；为空则按默认坐标查询
     * @param page 页码，从 1 开始
     * @return 赛事列表文本
     */
    KaiqiuOutcome listMatches(String city, int page);

    /**
     * 查询赛事详情。
     *
     * @param matchId 赛事 ID（eventid）
     * @return 赛事详情文本
     */
    KaiqiuOutcome getMatchDetail(String matchId);

    /**
     * 按比赛用名搜索选手。
     *
     * @param keyword 选手名关键词
     * @param page    页码
     * @return 选手列表文本
     */
    KaiqiuOutcome searchPlayer(String keyword, int page);

    /**
     * 查询选手 ChinaTT 积分与战绩概要。
     *
     * @param playerName 比赛用名
     * @return 积分详情文本
     */
    KaiqiuOutcome getPlayerScore(String playerName);

    /**
     * 查询选手最近对局战绩。
     *
     * @param playerName 比赛用名
     * @param page       页码
     * @return 对局列表文本
     */
    KaiqiuOutcome getPlayerRecord(String playerName, int page);
}
