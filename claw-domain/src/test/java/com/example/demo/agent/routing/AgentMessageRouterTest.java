package com.example.demo.agent.routing;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.workflow.DidiOrderRecord;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.routing.contributor.DidiRouteContributor;
import com.example.demo.agent.routing.contributor.McDonaldsRouteContributor;
import com.example.demo.agent.routing.contributor.ResumeRouteContributor;
import com.example.demo.agent.routing.contributor.TravelRouteContributor;
import com.example.demo.agent.skill.resume.ResumeWorkflowGraph;
import com.example.demo.agent.skill.SkillContext;
import com.example.demo.agent.skill.SkillExecutor;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.skill.didi.DidiWorkflowGraph;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSession;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSessionStore;
import com.example.demo.agent.skill.mcdonalds.McDonaldsWorkflowGraph;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * LLM-First 路由：active 时仅硬格式不调 LLM；语义 CONTINUE/SWITCH 依赖 mock LLM。
 */
class AgentMessageRouterTest {

    private LlmClient llmClient;
    private DidiRideSessionStore didiSessionStore;
    private McDonaldsSessionStore mcdSessionStore;
    private SkillExecutor skillExecutor;
    private ContextMemory contextMemory;
    private AgentMessageRouter router;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        Clock clock = Clock.fixed(Instant.parse("2026-07-30T06:00:00Z"), ZoneId.of("Asia/Shanghai"));
        didiSessionStore = new DidiRideSessionStore(clock, java.time.Duration.ofHours(2));
        mcdSessionStore = new McDonaldsSessionStore(clock, java.time.Duration.ofHours(2));
        McDonaldsUserBindingStore mcdBindingStore = mock(McDonaldsUserBindingStore.class);
        when(mcdBindingStore.isBound(anyString())).thenReturn(true);
        contextMemory = new ContextMemory(clock, java.time.Duration.ofHours(2), 1000);
        skillExecutor = mock(SkillExecutor.class);

        DidiRouteContributor didiContributor = new DidiRouteContributor(
                didiSessionStore, mock(DidiWorkflowGraph.class), contextMemory);
        TravelRouteContributor travelContributor = new TravelRouteContributor(
                skillExecutor,
                mock(com.example.demo.agent.skill.travel.TravelTaskStore.class),
                mock(com.example.demo.agent.skill.travel.TravelCapabilityExecutor.class),
                true);
        McDonaldsRouteContributor mcdContributor = new McDonaldsRouteContributor(
                mcdSessionStore, mock(McDonaldsWorkflowGraph.class), mcdBindingStore, contextMemory);
        ResumeRouteContributor resumeContributor = new ResumeRouteContributor(
                mock(ResumeWorkflowGraph.class), contextMemory);

        router = new AgentMessageRouter(llmClient, new ObjectMapper(),
                List.of(mcdContributor, travelContributor, didiContributor, resumeContributor));
    }

    private void stubLlm(String json) {
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text(json));
    }

    @Test
    void route_weatherWhileTravelPending_clearsTravel() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.of(
                new SkillExecutor.PendingSnapshot(
                        SkillContext.State.WAITING_SUPPLEMENT,
                        "请告诉我出发地",
                        "travel")));
        stubLlm("""
                {"route":"chat","clear_travel_pending":true,"clear_didi_session":false,
                "didi_intent":"none","mcd_intent":"none","origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "今天天气怎么样");

        assertEquals(AgentRoute.CHAT, decision.route());
        assertTrue(decision.clearTravelPending());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_numericDuringMcdStoreSelection_continuesViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_STORE,
                "ORDER", "", 1, "", "", "",
                "[]", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"continue_mcdonalds","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "1");

        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_phoneDuringMcdBind_continuesWithoutLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_BIND_PHONE,
                "BIND", "", 0, "", "", "",
                "[]", "", "", "", System.currentTimeMillis()));

        RouteDecision decision = router.route("u1", "绑定麦当劳\n[用户追加] 13812345678");

        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_otpDuringMcdBind_continuesWithoutLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_BIND_OTP,
                "BIND", "", 0, "", "", "",
                "[]", "", "", "", System.currentTimeMillis()));

        RouteDecision decision = router.route("u1", "123456");

        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_didiListOrders() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        stubLlm("""
                {"route":"didi","clear_travel_pending":false,"clear_didi_session":false,
                "didi_intent":"list_orders","mcd_intent":"none","origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "现在滴滴有没有叫车订单");

        assertEquals(AgentRoute.DIDI, decision.route());
        assertEquals(DidiRouteIntent.LIST_ORDERS, decision.didiIntent());
    }

    @Test
    void route_cancelOrder_routesToMcDonaldsWhenBound() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "取消订单");

        assertEquals(AgentRoute.MCDONALDS, decision.route());
        assertEquals(McDonaldsRouteIntent.QUERY_ORDER, decision.mcdIntent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_myOrders_routesToMcDonaldsWhenBound() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "我的订单");

        assertEquals(AgentRoute.MCDONALDS, decision.route());
        assertEquals(McDonaldsRouteIntent.QUERY_ORDER, decision.mcdIntent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_didiCancelOrder_usesFastPathWithoutLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "取消滴滴订单");

        assertEquals(AgentRoute.DIDI, decision.route());
        assertEquals(DidiRouteIntent.CANCEL, decision.didiIntent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_didiTyposCancel_doesNotEnterMcdonalds() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "嘀嘀打车取消订单");

        assertEquals(AgentRoute.DIDI, decision.route());
        assertEquals(DidiRouteIntent.CANCEL, decision.didiIntent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_mcdActive_travelIntent_switchesToTravelViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_SCENE,
                "ORDER", "", 1, "", "", "",
                "[]", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"travel","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":true,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "国庆北京5天行程");

        assertEquals(AgentRoute.TRAVEL, decision.route());
        assertTrue(decision.clearMcdSession());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_didiWaitingRouteSlots_continuesOnShortPlaceViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_ROUTE_SLOTS,
                "", "北京", "", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"continue_didi","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "杭州东");

        assertEquals(AgentRoute.CONTINUE_DIDI, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_bareCancel_routesToDidiWhenRecentDidiOrder() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        contextMemory.saveDidiOrder("u1", new DidiOrderRecord(
                "Cw00Xwfi0CwZQS", "城站", "萧山机场", "快车", "已下单"));

        RouteDecision decision = router.route("u1", "取消订单");

        assertEquals(AgentRoute.DIDI, decision.route());
        assertEquals(DidiRouteIntent.CANCEL, decision.didiIntent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_waitingLocationConfirm_continuesViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_LOCATION_CONFIRM,
                "A", "B", "杭州", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"continue_didi","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "确认");

        assertEquals(AgentRoute.CONTINUE_DIDI, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_waitingLocationConfirm_mcdOrderSwitchesViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_LOCATION_CONFIRM,
                "杭州东", "杭州西", "杭州", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"mcdonalds","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"order",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "点个麦辣鸡腿堡");

        assertEquals(AgentRoute.MCDONALDS, decision.route());
        assertEquals(McDonaldsRouteIntent.ORDER, decision.mcdIntent());
        assertFalse(decision.clearDidiSession());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_waitingLocationConfirm_newRideClearsAndEntersViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_LOCATION_CONFIRM,
                "西湖", "杭州东站", "杭州", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"didi","clear_travel_pending":false,"clear_didi_session":true,
                "clear_mcd_session":false,"didi_intent":"estimate","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "帮我叫个车去机场");

        assertEquals(AgentRoute.DIDI, decision.route());
        assertTrue(decision.clearDidiSession());
        assertEquals(DidiRouteIntent.ESTIMATE, decision.didiIntent());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_estimateLimited_restartRideIsNewFlowViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.ESTIMATE_LIMITED,
                "杭州东站", "上海虹桥", "杭州", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"didi","clear_travel_pending":false,"clear_didi_session":true,
                "clear_mcd_session":false,"didi_intent":"estimate","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "重新打车，西湖到城站");

        assertEquals(AgentRoute.DIDI, decision.route());
        assertTrue(decision.clearDidiSession());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_estimateLimited_metaQuestionContinuesViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.ESTIMATE_LIMITED,
                "杭州东站", "上海虹桥", "杭州", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"continue_didi","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "没有车型选择吗");

        assertEquals(AgentRoute.CONTINUE_DIDI, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_estimateLimited_kuaiCheContinuesViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.ESTIMATE_LIMITED,
                "杭州东站", "上海虹桥", "杭州", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"continue_didi","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"select_car","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "快车");

        assertEquals(AgentRoute.CONTINUE_DIDI, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_didiDone_notTreatedAsActive() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.DONE,
                "A", "B", "杭州", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"chat","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "今天天气怎么样");

        assertEquals(AgentRoute.CHAT, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_waitingCarType_continuesViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_CAR_TYPE,
                "A", "B", "杭州", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"continue_didi","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"select_car","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "特惠快车");

        assertEquals(AgentRoute.CONTINUE_DIDI, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_mcdOrder_usesLlmWhenIdle() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        stubLlm("""
                {"route":"mcdonalds","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"order",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "帮我点一个麦辣鸡腿堡套餐");

        assertEquals(AgentRoute.MCDONALDS, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_menu_usesChatFastPathWhenIdle() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "菜单");

        assertEquals(AgentRoute.CHAT, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_mcdPromoInquiry_usesChatFastPath() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "麦当劳有什么优惠");

        assertEquals(AgentRoute.CHAT, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_mcdWaitingScene_restartOrderIsNewFlowViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_SCENE,
                "ORDER", "", 0, "", "", "",
                "{}", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"mcdonalds","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":true,"didi_intent":"none","mcd_intent":"order",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "重新点一份巨无霸");

        assertEquals(AgentRoute.MCDONALDS, decision.route());
        assertTrue(decision.clearMcdSession());
        assertEquals(McDonaldsRouteIntent.ORDER, decision.mcdIntent());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_travelPending_newPlanClearsAndEntersViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.of(
                new SkillExecutor.PendingSnapshot(
                        SkillContext.State.WAITING_CONFIRMATION,
                        "请确认行程",
                        "travel")));
        stubLlm("""
                {"route":"travel","clear_travel_pending":true,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "改成规划去上海玩三天");

        assertEquals(AgentRoute.TRAVEL, decision.route());
        assertTrue(decision.clearTravelPending());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_menuDuringMcdOrdering_continuesViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_ITEMS,
                "ORDER", "", 2, "12345", "67890", "addr1",
                "{}", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"continue_mcdonalds","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "菜单");

        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_trainTicketQuery_usesChatFastPath() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "杭州到广东 8 月 12 日高铁票");

        assertEquals(AgentRoute.CHAT, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_travelPlanning_usesLlmWhenIdle() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        stubLlm("""
                {"route":"travel","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "帮我规划去广东的行程");

        assertEquals(AgentRoute.TRAVEL, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_travelPending_confirmContinuesViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.of(
                new SkillExecutor.PendingSnapshot(
                        SkillContext.State.WAITING_CONFIRMATION,
                        "请确认行程",
                        "travel")));
        stubLlm("""
                {"route":"continue_travel","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "确认");

        assertEquals(AgentRoute.CONTINUE_TRAVEL, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_pointToPointWithDate_usesChatFastPath() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "杭州到广东 2026-08-12");

        assertEquals(AgentRoute.CHAT, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_unrelatedTopicDuringMcdOrdering_exitsToChatViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_ITEMS,
                "ORDER", "", 2, "12345", "67890", "addr1",
                "{}", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"chat","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":true,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "每天晚上8点汇报今日新闻");

        assertEquals(AgentRoute.CHAT, decision.route());
        assertTrue(decision.clearMcdSession());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_pastedResumeWithOrderStatus_entersResumeNotMcdonalds() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        String paste = "帮我生成一页版的简历，这是简历内容：柯政\n"
                + "实现订单状态更新、拼团进度统计\n针对打车、点餐等强流程业务\n"
                + "教育经历 南京工业大学\n项目经历 拼团营销";

        RouteDecision decision = router.route("u1", paste);

        assertEquals(AgentRoute.RESUME, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_resumeViaLlm_parsesResumeRoute() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        stubLlm("""
                {"route":"resume","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        RouteDecision decision = router.route("u1", "整理我的求职材料成 PDF");

        assertEquals(AgentRoute.RESUME, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_promptIncludesStepCardsWhenActive() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_CAR_TYPE,
                "A", "B", "杭州", "", "", "", System.currentTimeMillis()));
        stubLlm("""
                {"route":"continue_didi","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"select_car","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}""");

        router.route("u1", "快车");

        verify(llmClient).call(argThat(prompt ->
                prompt.contains("Step Cards")
                        && prompt.contains("WAITING_CAR_TYPE")
                        && prompt.contains("LLM-First")));
    }
}
