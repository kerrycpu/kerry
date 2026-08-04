package com.example.demo.service.didi;

/**
 * maps_textsearch 返回的 POI 候选。
 *
 * @param displayName  POI 名称
 * @param address      详细地址（可为空）
 * @param lng          经度
 * @param lat          纬度
 * @param score        与搜索词的匹配分（越高越优先）
 */
public record DidiPoiCandidate(
        String displayName,
        String address,
        double lng,
        double lat,
        int score) {

    /**
     * @return 纬度字符串，供 estimate 参数使用
     */
    public String latText() {
        return String.valueOf(lat);
    }

    /**
     * @return 经度字符串，供 estimate 参数使用
     */
    public String lngText() {
        return String.valueOf(lng);
    }
}
