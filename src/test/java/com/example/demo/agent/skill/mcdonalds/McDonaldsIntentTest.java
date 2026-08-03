package com.example.demo.agent.skill.mcdonalds;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class McDonaldsIntentTest {

    @Test
    void detectOrderIntent() {
        assertTrue(McDonaldsIntent.detectNewIntent("帮我点一个麦辣鸡腿堡套餐").isPresent());
    }

    @Test
    void priceQueryForcesSkill() {
        assertTrue(McDonaldsIntent.isPriceOrOrderQuery("麦辣鸡腿堡多少钱"));
    }

    @Test
    void readOnlyCalendar_notOrderIntent() {
        assertTrue(McDonaldsIntent.isReadOnlyQuery("麦当劳活动日历"));
        assertFalse(McDonaldsIntent.isPriceOrOrderQuery("麦当劳活动日历"));
        assertTrue(McDonaldsIntent.detectNewIntent("麦当劳活动日历").isEmpty());
    }

    @Test
    void readOnlyPromoInquiry_notOrderOrBindCoupons() {
        assertTrue(McDonaldsIntent.isReadOnlyQuery("麦当劳有什么优惠"));
        assertTrue(McDonaldsIntent.detectNewIntent("麦当劳有什么优惠").isEmpty());
        assertTrue(McDonaldsIntent.isReadOnlyQuery("有什么优惠活动"));
        assertEquals(McDonaldsIntent.Type.BIND_COUPONS,
                McDonaldsIntent.detectNewIntent("帮我领麦当劳券").orElseThrow());
    }

    @Test
    void readOnlyStandaloneMenu() {
        assertTrue(McDonaldsIntent.isReadOnlyQuery("菜单"));
    }

    @Test
    void shouldPauseForNewsWhileOrdering() {
        assertTrue(McDonaldsIntent.shouldPauseForOtherTopic(
                "每天晚上8点汇报今日新闻", McDonaldsSession.State.WAITING_ITEMS));
    }

    @Test
    void detectOrderInquiry_brandedMessage() {
        assertEquals(McDonaldsIntent.Type.QUERY_ORDER,
                McDonaldsIntent.detectNewIntent("麦当劳，我的订单").orElseThrow());
        assertFalse(McDonaldsIntent.detectNewIntent("麦当劳，我的订单").orElseThrow() == McDonaldsIntent.Type.ORDER);
    }

    @Test
    void orderInquiry_excludesDidiDomainCancel() {
        assertTrue(McDonaldsIntent.detectNewIntent("取消订单").isPresent());
        assertTrue(McDonaldsIntent.detectNewIntent("嘀嘀打车取消订单").isEmpty());
        assertTrue(McDonaldsIntent.detectNewIntent("滴滴取消订单").isEmpty());
        assertTrue(McDonaldsIntent.isAmbiguousCancelOrder("取消订单"));
        assertFalse(McDonaldsIntent.isAmbiguousCancelOrder("嘀嘀打车取消订单"));
    }

    @Test
    void findPhone_fromMergedAppend() {
        assertEquals("13812345678",
                McDonaldsIntent.findPhone("绑定麦当劳\n[用户追加] 13812345678").orElseThrow());
    }

    @Test
    void bindState_isActiveFlowReply_withoutLlm() {
        assertTrue(McDonaldsIntent.isActiveFlowReply(
                "13812345678", McDonaldsSession.State.WAITING_BIND_PHONE.name()));
        assertTrue(McDonaldsIntent.isActiveFlowReply(
                "绑定麦当劳\n[用户追加] 13812345678",
                McDonaldsSession.State.WAITING_BIND_PHONE.name()));
    }
}
