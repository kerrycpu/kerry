package com.example.demo.service.mcdonalds;

/**
 * 麦当劳门店引用（附近门店查询结果摘要）。
 *
 * @param storeCode 门店编码
 * @param beCode    BE 编码
 * @param storeName 门店名称
 */
public record McDonaldsStoreRef(String storeCode, String beCode, String storeName) {
}
