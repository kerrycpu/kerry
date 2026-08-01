package com.example.demo.service.mcdonalds;

/**
 * 新建外送地址请求（对应 MCP {@code delivery-create-address}）。
 *
 * @param city          城市
 * @param contactName   联系人
 * @param phone         手机号
 * @param address       地址
 * @param addressDetail 门牌号
 */
public record DeliveryAddressRequest(
        String city, String contactName, String phone, String address, String addressDetail) {
}
