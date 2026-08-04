package com.example.demo.service.didi;

/**
 * 滴滴打车服务接口。
 *
 * <p>当前使用 {@code DidiMockService} 对接滴滴 MCP；
 * 后续可切换为其他实现。</p>
 */
public interface DidiRideService {

    /**
     * 查询打车估价（多车型）。
     *
     * @param origin      出发地地址
     * @param destination 目的地地址
     * @param originLat   出发地纬度（可选）
     * @param originLng   出发地经度（可选）
     * @param destLat     目的地纬度（可选）
     * @param destLng     目的地经度（可选）
     * @return 各车型预估价格和时间
     */
    DidiRideOutcome estimatePrice(String origin, String destination,
                                  String originLat, String originLng,
                                  String destLat, String destLng);

    /**
     * 解析上下车 POI，供用户确认后再估价。
     *
     * @param origin      用户口述出发地
     * @param destination 用户口述目的地
     * @param city        城市（可选）
     * @return POI 候选与确认文案
     */
    DidiResolveOutcome resolvePoi(String origin, String destination, String city);

    /**
     * 创建打车订单。
     *
     * @param estimateTraceId  预估 traceId（来自 estimate 返回）
     * @param productCategory  车型 productCategory（来自 estimate 返回，字符串）
     * @param phone            联系电话（可选）
     * @return 订单信息
     */
    DidiRideOutcome createOrder(String estimateTraceId, String productCategory, String phone);

    /**
     * 查询订单状态。
     *
     * @param orderId 订单号
     * @return 订单状态信息
     */
    DidiRideOutcome queryOrder(String orderId);

    /**
     * 取消订单。
     *
     * @param orderId 订单号
     * @return 取消结果
     */
    DidiRideOutcome cancelOrder(String orderId);
}
