package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.workflow.DidiOrderRecord;
import com.example.demo.agent.memory.workflow.PendingDidiRide;
import com.example.demo.service.didi.DidiRideOutcome;
import com.example.demo.service.didi.DidiRideService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * DidiTool 单元测试 —— Mock DidiRideService 接口，不依赖真实 MCP 连接。
 */
class DidiToolTest {

    private final DidiRideService service = mock(DidiRideService.class);
    private final ContextMemory contextMemory = mock(ContextMemory.class);
    private final DidiTool tool = new DidiTool(service, contextMemory);

    @BeforeEach
    void setUp() {
        when(contextMemory.getPendingDidiRide(any())).thenReturn(Optional.empty());
    }

    @Test
    void supports_returnsFalse() {
        assertFalse(tool.supports("滴滴从南京南到中山陵"));
    }

    @Test
    void name_shouldBeDidiTicket() {
        assertEquals("didi_ticket", tool.name());
    }

    @Test
    void description_shouldMentionActions() {
        String desc = tool.description();
        assertTrue(desc.contains("estimate"));
        assertTrue(desc.contains("create"));
        assertTrue(desc.contains("query"));
        assertTrue(desc.contains("cancel"));
    }

    @Test
    void parameters_shouldRequireAction() {
        var params = tool.parameters();
        assertTrue(params.get("required").toString().contains("action"));
    }

    @Test
    void execute_missingAction_returnsError() {
        String result = tool.execute("{}");
        assertTrue(result.contains("缺少 action"));
    }

    @Test
    void execute_unknownAction_returnsError() {
        String result = tool.execute("{\"action\":\"invalid\"}");
        assertTrue(result.contains("不支持"));
    }

    @Test
    void estimate_missingOrigin_returnsError() {
        String result = tool.execute("{\"action\":\"estimate\",\"destination\":\"北京\"}");
        assertTrue(result.contains("出发地"));
    }

    @Test
    void estimate_missingDestination_returnsError() {
        String result = tool.execute("{\"action\":\"estimate\",\"origin\":\"杭州\"}");
        assertTrue(result.contains("目的地"));
    }

    @Test
    void estimate_enrichesLandmarkAddresses() {
        when(service.estimatePrice(eq("南京新街口"), eq("南京中山陵"), any(), any(), any(), any()))
                .thenReturn(DidiRideOutcome.success("ok"));

        tool.execute("""
                {"action":"estimate","origin":"新街口","destination":"中山陵"}""");

        verify(service).estimatePrice(eq("南京新街口"), eq("南京中山陵"), any(), any(), any(), any());
    }

    @Test
    void estimate_delegatesToService() {
        String mockResponse = """
                出发地：杭州
                目的地：上海
                预估距离：176 公里
                预计用时：约 150 分钟

                【车型估价】
                • 快车：¥280 ~ ¥350（约 5 分钟到达）
                • 专车：¥380 ~ ¥480（约 8 分钟到达）""";

        when(service.estimatePrice(eq("杭州"), eq("上海"), any(), any(), any(), any()))
                .thenReturn(DidiRideOutcome.success(mockResponse));

        String result = tool.execute("""
                {"action":"estimate","origin":"杭州","destination":"上海",
                 "origin_lat":"30.25","origin_lng":"120.16",
                 "dest_lat":"31.23","dest_lng":"121.47"}""");

        assertTrue(result.contains("滴滴打车估价"));
        assertTrue(result.contains("快车"));
        assertTrue(result.contains("专车"));
        verify(service).estimatePrice(eq("杭州"), eq("上海"), eq("30.25"), eq("120.16"), eq("31.23"), eq("121.47"));
    }

    @Test
    void estimate_serviceFailure_returnsError() {
        when(service.estimatePrice(any(), any(), any(), any(), any(), any()))
                .thenReturn(DidiRideOutcome.failure("服务不可用"));

        String result = tool.execute("""
                {"action":"estimate","origin":"杭州","destination":"上海"}""");

        assertTrue(result.contains("服务不可用"));
    }

    @Test
    void create_missingCarType_returnsError() {
        String result = tool.execute("""
                {"action":"create","origin":"杭州","destination":"上海"}""");

        assertTrue(result.contains("car_type"));
    }

    @Test
    void create_usesPendingRideRoute_notMcpSandboxDefaults() {
        when(contextMemory.getPendingDidiRide("user1")).thenReturn(Optional.of(
                new PendingDidiRide("南京南", "南京中山陵", "31.99", "118.75", "32.05", "118.79",
                        "trace-nj", Map.of("豪华车", "17"))));
        when(service.createOrder(eq("trace-nj"), eq("17"), any()))
                .thenReturn(DidiRideOutcome.success("""
                        ✅ 订单已创建

                        订单号：sq0HXKnOp7G8RV
                        出发地：北京西站
                        目的地：西二旗地铁站
                        状态：created
                        """));

        String result = tool.execute("user1", "{\"action\":\"create\",\"car_type\":\"豪华车\"}");

        assertTrue(result.contains("南京南"));
        assertTrue(result.contains("南京中山陵"));
        assertTrue(result.contains("sq0HXKnOp7G8RV"));
        assertFalse(result.contains("北京西站"));
        assertFalse(result.contains("西二旗"));
    }

    @Test
    void create_delegatesToService() {
        when(contextMemory.getPendingDidiRide("user1")).thenReturn(Optional.of(
                new PendingDidiRide("A", "B", "1", "2", "3", "4", "trace-1",
                        Map.of("快车", "1"))));
        when(service.createOrder(eq("trace-1"), eq("1"), any()))
                .thenReturn(DidiRideOutcome.success("订单已创建\n订单号：DD1234"));

        String result = tool.execute("user1", """
                {"action":"create","car_type":"快车"}""");

        assertTrue(result.contains("DD1234"));
        verify(service).createOrder(eq("trace-1"), eq("1"), any());
    }

    @Test
    void query_missingOrderId_returnsError() {
        String result = tool.execute("{\"action\":\"query\"}");
        assertTrue(result.contains("订单号"));
    }

    @Test
    void query_delegatesToService() {
        when(service.queryOrder("DD1234"))
                .thenReturn(DidiRideOutcome.success("状态：等待接驾"));

        String result = tool.execute("{\"action\":\"query\",\"order_id\":\"DD1234\"}");

        assertTrue(result.contains("等待接驾"));
        verify(service).queryOrder("DD1234");
    }

    @Test
    void cancel_missingOrderId_returnsError() {
        String result = tool.execute("{\"action\":\"cancel\"}");
        assertTrue(result.contains("订单号"));
    }

    @Test
    void cancel_delegatesToService() {
        when(service.cancelOrder("DD1234"))
                .thenReturn(DidiRideOutcome.success("已取消"));

        String result = tool.execute("{\"action\":\"cancel\",\"order_id\":\"DD1234\"}");

        assertTrue(result.contains("已取消"));
        verify(service).cancelOrder("DD1234");
    }

    @Test
    void execute_serviceException_returnsError() {
        when(service.estimatePrice(any(), any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("网络异常"));

        String result = tool.execute("""
                {"action":"estimate","origin":"杭州","destination":"上海"}""");

        assertTrue(result.contains("网络异常"));
    }

    @Test
    void create_savesOrderToContext() {
        when(contextMemory.getPendingDidiRide("user1")).thenReturn(Optional.of(
                new PendingDidiRide("南京南站", "南京中山陵",
                        "1", "2", "3", "4", "trace-1", Map.of("快车", "1"))));
        when(service.createOrder(eq("trace-1"), eq("1"), any()))
                .thenReturn(DidiRideOutcome.success("订单已创建\n订单号：DD9999"));

        tool.execute("user1", """
                {"action":"create","car_type":"快车"}""");

        verify(contextMemory).saveDidiOrder(eq("user1"), argThat(record ->
                "DD9999".equals(record.orderId())
                        && record.origin().equals("南京南站")
                        && record.carType().equals("快车")));
    }

    @Test
    void listOrders_queriesSessionOrdersSequentially() {
        when(contextMemory.listDidiOrders("user1")).thenReturn(List.of(
                new DidiOrderRecord("O1", "A", "B", "快车", "已下单")));
        when(service.queryOrder("O1"))
                .thenReturn(DidiRideOutcome.success("订单号：O1\n状态：等待接单"));

        String result = tool.execute("user1", """
                {"action":"list_orders"}""");

        assertTrue(result.contains("本 session 滴滴订单"));
        assertTrue(result.contains("O1"));
        verify(service).queryOrder("O1");
    }

    @Test
    void create_reusesPendingTraceAndProductCategory() {
        when(contextMemory.getPendingDidiRide("user1")).thenReturn(Optional.of(
                new PendingDidiRide(
                        "阿里巴巴高桥云港园区", "杭州西湖风景名胜区",
                        "30.318366", "120.022268", "30.241651", "120.158108",
                        "trace-abc", Map.of("特惠快车", "201", "快车", "1"))));
        when(service.createOrder(eq("trace-abc"), eq("201"), any()))
                .thenReturn(DidiRideOutcome.success("订单已创建\n订单号：DD1234"));

        String result = tool.execute("user1", """
                {"action":"create","car_type":"特惠快车"}""");

        assertTrue(result.contains("DD1234"));
        verify(service).createOrder(eq("trace-abc"), eq("201"), any());
    }

    @Test
    void estimate_savesPendingRide() {
        when(service.estimatePrice(any(), any(), any(), any(), any(), any()))
                .thenReturn(DidiRideOutcome.estimateSuccess(
                        "估价结果", "trace-xyz", Map.of("快车", "1")));

        tool.execute("user1", """
                {"action":"estimate","origin":"A","destination":"B",
                 "origin_lat":"1","origin_lng":"2","dest_lat":"3","dest_lng":"4"}""");

        verify(contextMemory).savePendingDidiRide(eq("user1"), argThat(ride ->
                ride.origin().equals("A")
                        && ride.estimateTraceId().equals("trace-xyz")
                        && ride.productCategoriesByName().get("快车").equals("1")));
    }

    @Test
    void execute_proPermissionError_returnsHint() {
        when(contextMemory.getPendingDidiRide(any())).thenReturn(Optional.of(
                new PendingDidiRide("A", "B", "1", "2", "3", "4", "trace-1", Map.of("快车", "1"))));
        when(service.createOrder(any(), any(), any()))
                .thenReturn(DidiRideOutcome.failure("下单需要滴滴 MCP Pro 权限"));

        String result = tool.execute("user1", """
                {"action":"create","car_type":"快车"}""");

        assertTrue(result.contains("Pro"));
    }
}
