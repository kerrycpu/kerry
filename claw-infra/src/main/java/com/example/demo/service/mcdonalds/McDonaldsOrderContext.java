package com.example.demo.service.mcdonalds;

/**
 * 麦当劳下单/算价所需的门店与履约上下文（与 Skill 会话解耦）。
 *
 * @param storeCode 门店编码
 * @param beCode    BE 编码，可空
 * @param beType    业务类型：1 到店，2 外送；null 视为 1
 * @param addressId 外送地址 ID；到店可空
 */
public record McDonaldsOrderContext(
        String storeCode,
        String beCode,
        Integer beType,
        String addressId) {
}
