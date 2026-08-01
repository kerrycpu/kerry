package com.example.demo.agent.skill.mcdonalds;

/**
 * 购物车餐品行。
 *
 * @param productCode 餐品编码
 * @param productName 餐品名称
 * @param quantity    数量
 */
public record McDonaldsCartItem(String productCode, String productName, int quantity) {
}
