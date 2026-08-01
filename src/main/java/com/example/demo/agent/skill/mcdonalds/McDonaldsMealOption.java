package com.example.demo.agent.skill.mcdonalds;

/**
 * 菜单候选项（选品 Top3 展示用）。
 *
 * @param code  餐品编码
 * @param name  餐品名称
 * @param price 现价文本
 */
public record McDonaldsMealOption(String code, String name, String price) {
}
