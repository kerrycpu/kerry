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
    void detect_listOrders_helpCheckDidiOrders() {
        assertEquals(DidiIntent.Type.LIST_ORDERS,
                DidiIntent.detect("帮我查滴滴订单", null).orElseThrow());
        assertFalse(DidiIntent.isNewRideRequest("帮我查滴滴订单"));
        assertTrue(DidiIntent.isListOrCancelOrderPhrase("帮我查滴滴订单"));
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
    void locationCorrection_destAsPhrase() {
        assertEquals(DidiIntent.LocationConfirmKind.CORRECT,
                DidiIntent.classifyLocationConfirm("下车点为杭州萧山机场"));
        assertEquals("杭州萧山机场",
                DidiIntent.extractCorrectedDestination("下车点为杭州萧山机场").orElseThrow());
        assertTrue(DidiIntent.isActiveFlowReply(
                "下车点为杭州萧山机场", DidiRideSession.State.WAITING_LOCATION_CONFIRM));
        assertEquals("杭州西",
                DidiIntent.extractCorrectedDestination("下车点改为杭州西").orElseThrow());
        assertEquals(DidiIntent.LocationConfirmKind.PLACE,
                DidiIntent.classifyLocationConfirm("杭州西"));
        assertTrue(DidiIntent.isActiveFlowReply(
                "杭州西", DidiRideSession.State.WAITING_LOCATION_CONFIRM));
        assertEquals(DidiIntent.LocationConfirmKind.OTHER,
                DidiIntent.classifyLocationConfirm("点个麦辣鸡腿堡"));
        assertFalse(DidiIntent.isActiveFlowReply(
                "点个麦辣鸡腿堡", DidiRideSession.State.WAITING_LOCATION_CONFIRM));
        assertTrue(DidiIntent.looksLikeMcdOrder("点个麦辣鸡腿堡"));
        assertFalse(DidiIntent.isLikelyPlaceReply("点个麦辣鸡腿堡"));
    }

    @Test
    void detect_cancelRide_phrases() {
        assertEquals(DidiIntent.Type.CANCEL, DidiIntent.detect("取消叫车", null).orElseThrow());
        assertEquals(DidiIntent.Type.CANCEL, DidiIntent.detect("取消交车", null).orElseThrow());
        assertEquals(DidiIntent.Type.CANCEL, DidiIntent.detect("不要叫了", null).orElseThrow());
        assertEquals(DidiIntent.Type.CANCEL, DidiIntent.detect("嘀嘀打车取消订单", null).orElseThrow());
        assertTrue(DidiIntent.detect("取消订单", null).isEmpty());
        assertTrue(DidiIntent.isAmbiguousCancelOrder("取消订单"));
    }

    @Test
    void abortPendingRide_coversResumeCancelPhrases() {
        assertTrue(DidiIntent.isAbortPendingRide("取消"));
        assertTrue(DidiIntent.isAbortPendingRide("也取消"));
        assertTrue(DidiIntent.isAbortPendingRide("选车取消"));
        assertTrue(DidiIntent.isAbortPendingRide("取消选车"));
        assertTrue(DidiIntent.isAbortPendingRide("取消吧"));
        assertTrue(DidiIntent.isCancelMessage("也取消"));
        assertTrue(DidiIntent.isCancelMessage("选车取消"));
        assertFalse(DidiIntent.isAbortPendingRide("取消订单"));
        assertFalse(DidiIntent.isAbortPendingRide("快车"));
        assertEquals(DidiIntent.LocationConfirmKind.ABORT,
                DidiIntent.classifyLocationConfirm("也取消"));
    }

    @Test
    void shouldHandle_waitingCarType() {
        assertTrue(DidiIntent.shouldHandle("随便说啥", DidiRideSession.State.WAITING_CAR_TYPE));
        assertTrue(DidiIntent.isActiveFlowReply("确认", DidiRideSession.State.WAITING_LOCATION_CONFIRM));
        assertTrue(DidiIntent.isActiveFlowReply("没有车型选择吗", DidiRideSession.State.ESTIMATE_LIMITED));
        assertTrue(DidiIntent.isActiveFlowReply("快车", DidiRideSession.State.ESTIMATE_LIMITED));
        assertTrue(DidiIntent.isCarTypeMetaQuestion("没有车型选择吗"));
        assertTrue(DidiIntent.isActiveFlowReply("确认", DidiRideSession.State.WAITING_ORDER_CONFIRM));
        assertTrue(DidiIntent.isActiveFlowReply("换车型", DidiRideSession.State.WAITING_ORDER_CONFIRM));
        assertTrue(DidiIntent.isReselectCarTypeMessage("重选车型"));
    }
}
