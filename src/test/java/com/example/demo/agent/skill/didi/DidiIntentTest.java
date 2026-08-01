package com.example.demo.agent.skill.didi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DidiIntentTest {

    @Test
    void detect_estimate_fromDidiKeyword() {
        assertEquals(DidiIntent.Type.ESTIMATE,
                DidiIntent.detect("滴滴从南京南到中山陵多少钱", null).orElseThrow());
    }

    @Test
    void detect_selectCar_onlyWhenWaiting() {
        assertTrue(DidiIntent.detect("快车", DidiRideSession.State.WAITING_CAR_TYPE).isPresent());
        assertTrue(DidiIntent.detect("快车", null).isEmpty());
    }

    @Test
    void detect_listOrders() {
        assertEquals(DidiIntent.Type.LIST_ORDERS,
                DidiIntent.detect("我有多少个订单", null).orElseThrow());
    }

    @Test
    void parseCarType_prefersLongerMatch() {
        assertEquals("特惠快车", DidiIntent.parseCarType("特惠快车").orElseThrow());
        assertEquals("快车", DidiIntent.parseCarType("叫快车").orElseThrow());
    }

    @Test
    void detect_listOrders_hasOrderQuestion() {
        assertEquals(DidiIntent.Type.LIST_ORDERS,
                DidiIntent.detect("现在滴滴有没有叫车订单", null).orElseThrow());
    }

    @Test
    void detect_cancelRide_phrases() {
        assertEquals(DidiIntent.Type.CANCEL, DidiIntent.detect("取消叫车", null).orElseThrow());
        assertEquals(DidiIntent.Type.CANCEL, DidiIntent.detect("取消交车", null).orElseThrow());
        assertEquals(DidiIntent.Type.CANCEL, DidiIntent.detect("不要叫了", null).orElseThrow());
    }

    @Test
    void shouldHandle_waitingCarType() {
        assertTrue(DidiIntent.shouldHandle("随便说啥", DidiRideSession.State.WAITING_CAR_TYPE));
    }
}
