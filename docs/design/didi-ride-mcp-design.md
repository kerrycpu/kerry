# 滴滴打车 MCP 服务设计

## 一、背景

为 Bot 增加滴滴打车能力，用户可通过对话完成：
- 查询打车估价（多车型比价）
- 创建打车订单
- 查询订单状态
- 取消订单

当前阶段先用 **Mock 实现**（返回模拟数据），后续替换为滴滴开放平台真实 API。

## 二、核心需求

| 能力 | 说明 |
|------|------|
| 估价 | 输入起终点 + 经纬度，返回各车型预估价格和时间 |
| 下单 | 确认车型后创建订单，返回订单 ID |
| 查单 | 按订单 ID 查询状态（等待接驾/行程中/已完成/已取消） |
| 取消 | 取消进行中的订单 |

## 三、设计方案

### 3.1 架构分层

```
agent/tool/impl/DidiTool.java         ← Tool 适配层
service/didi/
├── DidiRideOutcome.java              ← 结果封装
├── DidiRideService.java              ← 业务接口
└── impl/
    ├── DidiApiClient.java            ← MCP JSON-RPC 2.0 HTTP 客户端
    └── DidiMockService.java          ← 业务实现（调用 DidiApiClient）
```

**调用链：** LLM → `DidiTool` → `DidiRideService` → `DidiApiClient` → 滴滴 MCP Server

### 3.2 MCP 通信协议

- **协议：** Streamable HTTP + JSON-RPC 2.0
- **沙箱：** `https://mcp.didichuxing.com/mcp-servers-sandbox?key=KEY`
- **正式：** `https://mcp.didichuxing.com/mcp-servers?key=KEY`
- **调用方式：** `POST` JSON-RPC `tools/call` 请求

### 3.2 Service 层

**DidiRideOutcome** — 与 `TrainQueryOutcome` 一致的结果封装：

```java
public record DidiRideOutcome(String text, String errorMessage) {
    static DidiRideOutcome success(String text);
    static DidiRideOutcome failure(String message);
    boolean ok();
}
```

**DidiRideService** — 业务接口：

```java
public interface DidiRideService {
    DidiRideOutcome estimatePrice(String origin, String destination,
            String originLat, String originLng,
            String destLat, String destLng);
    DidiRideOutcome createOrder(String origin, String destination,
            String carType, String originLat, String originLng,
            String destLat, String destLng, String phone);
    DidiRideOutcome queryOrder(String orderId);
    DidiRideOutcome cancelOrder(String orderId);
}
```

**DidiMockService（现为 DidiMcpService）** — 对接滴滴 MCP Server：
- `estimatePrice`: 先 `maps_textsearch` 解析地址→经纬度，再 `taxi_estimate` 估价
- `createOrder`: `taxi_create_order`（Pro 权限）
- `queryOrder`: `taxi_query_order`（Pro 权限）
- `cancelOrder`: `taxi_cancel_order`（Pro 权限）

### 3.3 Tool 层

**DidiTool** — 单 Tool + action 参数模式（与 `LiepinTool` 一致）：

```
name: "didi_ticket"
description: "滴滴打车：查询估价、下单、查订单、取消订单。"
parameters:
  - action (必填): estimate / create / query / cancel
  - origin: 出发地地址
  - destination: 目的地地址
  - origin_lat / origin_lng: 出发地经纬度（估价时可选）
  - dest_lat / dest_lng: 目的地经纬度（估价时可选）
  - car_type: 车型快车/专车/拼车/豪华车（下单时必填）
  - order_id: 订单号（查单/取消时必填）
  - phone: 联系电话（下单时可选）
```

### 3.4 配置项

```properties
# 滴滴打车
didi.enabled=true
didi.mode=mock                       # mock / api
didi.api.key=${DIDI_API_KEY:}
didi.api.secret=${DIDI_API_SECRET:}
didi.api.base-url=https://openapi.didiglobal.com
didi.http.connect-timeout=3s
didi.http.read-timeout=10s
```

### 3.5 后续替换为真实 API

当需要对接真实滴滴 API 时：
1. 新增 `DidiOpenPlatformService implements DidiRideService`
2. 新增 `DidiApiClient`（HTTP 客户端，处理鉴权签名）
3. 修改配置 `didi.mode=api`
4. `DidiTool` 无需改动（依赖接口 `DidiRideService`）

## 四、影响范围

| 模块 | 操作 | 说明 |
|------|------|------|
| `service/didi/` | 新增 | 4 个文件 |
| `agent/tool/impl/DidiTool.java` | 新增 | Tool 适配 |
| `application.properties` | 修改 | 新增配置项 |
| `TravelSkill` | 不改 | 本次仅做独立 Tool，后续考虑集成 |

## 五、测试策略

- 单元测试：`DidiToolTest` — Mock Service 注入，验证各 action 的输入输出
- 集成测试：无需（Mock 阶段）
- 端到端：发送微信消息「帮我叫个车」验证 LLM 能否正确调用 `didi_ticket`
