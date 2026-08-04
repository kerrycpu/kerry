package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.service.mcdonalds.McDonaldsMealOption;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class McDonaldsMealMatcherTest {

    @Test
    void matchTop3_returnsCandidates() {
        List<McDonaldsMealOption> catalog = List.of(
                new McDonaldsMealOption("1", "麦辣鸡腿堡套餐", "35"),
                new McDonaldsMealOption("2", "麦辣鸡腿堡", "22"),
                new McDonaldsMealOption("3", "巨无霸套餐", "40"));
        List<McDonaldsMealOption> top = McDonaldsMealMatcher.matchTop3("麦辣鸡腿堡", catalog);
        assertFalse(top.isEmpty());
        assertTrue(top.get(0).name().contains("麦辣"));
    }
}
