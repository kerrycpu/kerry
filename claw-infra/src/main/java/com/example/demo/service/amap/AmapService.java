package com.example.demo.service.amap;

/**
 * 高德地图 Web 服务。
 */
public interface AmapService {

    /**
     * 关键词搜索 POI（地点）。
     *
     * @param keywords 搜索关键词
     * @param city     城市范围，可为空
     * @param limit    最多返回条数
     * @return 查询结果
     */
    AmapOutcome searchPoi(String keywords, String city, int limit);

    /**
     * 地址解析为经纬度与行政区划。
     *
     * @param address 结构化地址
     * @param city    城市提示，可为空
     * @return 解析结果
     */
    AmapOutcome geocode(String address, String city);

    /**
     * 驾车路线规划（地址或「经度,纬度」均可）。
     *
     * @param origin      起点
     * @param destination 终点
     * @return 路线摘要
     */
    AmapOutcome drivingRoute(String origin, String destination);
}
