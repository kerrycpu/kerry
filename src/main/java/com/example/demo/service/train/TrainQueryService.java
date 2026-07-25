package com.example.demo.service.train;

/**
 * 火车票余票查询服务。
 */
public interface TrainQueryService {

    /**
     * 查询指定日期、区间的火车余票。
     *
     * @param from        出发城市或车站名（如 北京、北京南）
     * @param to          到达城市或车站名
     * @param date        出发日期 yyyy-MM-dd
     * @param trainFilter 车次筛选，如 G/D；空表示不限
     * @param limit       最多返回条数；0 表示不限制
     * @return 查询结果
     */
    TrainQueryOutcome query(String from, String to, String date, String trainFilter, int limit);
}
