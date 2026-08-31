package com.example.demo.agent.memory.workflow;

/**
 * 用户确认前的上下车 POI（含已解析坐标）。
 *
 * @param userOrigin           用户口述出发地
 * @param userDestination      用户口述目的地
 * @param city                 城市
 * @param resolvedOrigin       MCP 解析的上车点名称
 * @param resolvedDestination  MCP 解析的下车点名称
 * @param originLat            上车纬度
 * @param originLng            上车经度
 * @param destLat              下车纬度
 * @param destLng              下车经度
 */
public record PendingDidiLocation(
        String userOrigin,
        String userDestination,
        String city,
        String resolvedOrigin,
        String resolvedDestination,
        String originLat,
        String originLng,
        String destLat,
        String destLng) {

    /**
     * @return 是否具备完整起终点坐标
     */
    public boolean hasCoordinates() {
        return !isBlank(originLat) && !isBlank(originLng) && !isBlank(destLat) && !isBlank(destLng);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
