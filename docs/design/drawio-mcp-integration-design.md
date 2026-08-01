# Draw.io MCP 接入设计文档

> **2026-07-31 修订**：已改为 stdio `@drawio/mcp`；MCP 工具名为 `open_drawio_mermaid`（参数 `content`）。见 `mcp-integration-fix-design.md`。

## 1. 背景与目标

### 1.1 业务价值
用户通过微信向机器人描述需求，AI 自动生成：
- 系统架构图（"帮我画一下这个项目的架构"）
- 流程图（"用户注册流程怎么走，画出来"）
- 时序图（"下单到支付的时序图"）
- ER 图（"数据库表关系图画一下"）
- 思维导图（"把今天的讨论整理成思维导图"）
- 网络拓扑图（"画一下服务器网络结构"）

### 1.2 技术选型
选择 **Draw.io 官方 MCP**（jgraph/drawio-mcp）：
- 官方维护，10,000+ 图形库
- 支持 **26 种** Mermaid 图表类型
- 托管 URL `https://mcp.draw.io/mcp`，无需本地安装
- 返回可交互的 HTML 图表（缩放、拖拽、编辑）

## 2. 传输层选型

### 2.1 为什么不用 LangChain4j HttpMcpTransport

LangChain4j 1.0.0-beta2 的 `HttpMcpTransport` 基于 **MCP 2024-11-05 SSE 规范**（已废弃）。Draw.io 托管 MCP 使用 **MCP 2025-03-26 Streamable HTTP 规范**。两者不兼容。

### 2.2 选定方案：手工 JSON-RPC 2.0 over HTTP

复用项目已验证的 `DidiApiClient` 模式：

```
DrawioTool (Tool 接口)
  → DrawioApiClient.callTool(name, args)
    → RestTemplate POST → https://mcp.draw.io/mcp
      → JSON-RPC 2.0: {"method":"tools/call","params":{"name":"create_diagram","arguments":{...}}}
        → 解析响应 result.content[].text
```

代码量约 90 行，零试错成本（跟滴滴完全一样的模式，已踩过坑）。

## 3. MCP Tools 详细说明

### 3.1 `create_diagram` — 核心工具，渲染图表

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `xml` | string | xml/mermaid 二选一 | draw.io XML 格式 (mxGraphModel) |
| `mermaid` | string | xml/mermaid 二选一 | Mermaid.js 图表代码 |
| `postLayout` | enum | 否 | 仅 `"elk"`，自动布局优化 |
| `direction` | enum | 否 | `"vertical"` 或 `"horizontal"`，XML 模式下的流向 |

**关键规则**：`xml` 和 `mermaid` 必须传**纯字符串**，不能是对象或数组。

### 3.2 其他工具

| 工具 | 用途 | 参数 |
|------|------|------|
| `open_drawio_mermaid` | 在浏览器编辑器中打开 Mermaid 图表 | `code` (string) |
| `open_drawio_xml` | 在浏览器编辑器中打开 XML 图表 | `xml` (string) |
| `open_drawio_csv` | 从 CSV 数据生成图表 | `csv` (string) |
| `search_shapes` | 搜索 10,000+ 图形库 | `query` (string) |

## 4. Tool 接口设计

### 4.1 Tool 定义

```java
Tool name: "drawio"
Tool description: "使用 Draw.io 生成图表。支持流程图、时序图、类图、ER图、架构图、思维导图、网络拓扑图。"
```

### 4.2 LLM 函数调用参数

```json
{
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "enum": ["create", "search"],
      "description": "create=生成图表, search=搜索图形库"
    },
    "diagram_type": {
      "type": "string",
      "enum": ["flowchart", "sequence", "class", "er", "architecture", "mindmap", "network"],
      "description": "图表类型（create 时必填）"
    },
    "description": {
      "type": "string",
      "description": "图表内容描述，越详细越好"
    },
    "query": {
      "type": "string",
      "description": "搜索关键词（search 时必填）"
    }
  },
  "required": ["action"]
}
```

### 4.3 执行流程

```
用户: "画一下用户登录的流程图"
  ↓
LLM 理解意图 → 调用 drawio tool:
  action=create, diagram_type=flowchart, description="用户输入账号密码→验证→登录成功/失败"
  ↓
DrawioTool.createDiagram():
  1. 根据 diagram_type 生成 Mermaid 代码模板
  2. 调用 DrawioApiClient.callTool("create_diagram", {mermaid: code})
  3. 从响应中提取图表 URL
  4. 返回给用户: "✅ 流程图已生成：用户登录流程\n🔗 查看: https://..."
```

### 4.4 Mermaid 代码生成映射

| diagram_type | Mermaid 语法 | 示例 |
|-------------|-------------|------|
| flowchart | `graph TD\n...` | `graph TD\n A[开始]-->B[验证]\n B-->|成功|C[首页]` |
| sequence | `sequenceDiagram\n...` | `sequenceDiagram\n 用户->>服务器: 请求\n 服务器-->>用户: 响应` |
| class | `classDiagram\n...` | `classDiagram\n class User{\n +String name\n +login()\n }` |
| er | `erDiagram\n...` | `erDiagram\n USER ||--o{ ORDER : places` |
| architecture | `graph TD\n...` | 同 flowchart，标题注明"架构图" |
| mindmap | `mindmap\n...` | `mindmap\n root((主题))\n 分支1\n 分支2` |
| network | `graph TD\n...` | 同 flowchart，标题注明"网络拓扑" |

## 5. 新增文件

### 5.1 `service/drawio/DrawioApiClient.java`
**职责**：JSON-RPC 2.0 HTTP 客户端，封装与 draw.io MCP 的通信。

**关键方法**：
- `callTool(toolName, arguments)` — 通用 MCP 工具调用，返回 `JsonNode`
- `createDiagram(xml)` — 渲染图表
- `openMermaid(code)` — 打开 Mermaid 图表
- `searchShapes(query)` — 搜索图形库
- `discoverTools()` — 启动时调用 tools/list 验证连接

**构造参数**（从配置文件注入）：
- `drawio.mcp.url` — MCP 服务地址，默认 `https://mcp.draw.io/mcp`
- `drawio.mcp.enabled` — 是否启用，默认 `true`
- `drawio.http.connect-timeout` — 连接超时，默认 `5s`
- `drawio.http.read-timeout` — 读取超时，默认 `30s`（图表渲染可能慢）

**错误处理**：
- `DrawioMcpException` — 自定义异常，包装 MCP error 和网络异常
- 参考 `DidiApiClient.DidiMcpException` 模式

**代码量**：~90 行（参考 DidiApiClient，去掉 geocode 等复杂逻辑）

### 5.2 `agent/tool/impl/DrawioTool.java`
**职责**：实现 `Tool` 接口，暴露给 LLM。

**关键方法**：
- `name()` → `"drawio"`
- `description()` → 工具描述
- `parameters()` → OpenAI Function Calling 格式的参数定义
- `execute(userId, input)` → 根据 action 分发：
  - `create` → 生成 Mermaid 代码 → 调 `create_diagram` → 格式化返回
  - `search` → 调 `search_shapes` → 截断返回

**代码量**：~120 行

## 6. 配置文件新增

```properties
# Draw.io 图表 MCP（官方托管，无需认证）
drawio.mcp.enabled=true
drawio.mcp.url=https://mcp.draw.io/mcp
drawio.http.connect-timeout=5s
drawio.http.read-timeout=30s
```

## 7. 使用场景示例

### 场景 1：画架构图
```
用户: "帮我画一下这个 Spring Boot 项目的系统架构图"
LLM 调用: drawio(action=create, diagram_type=architecture, description="Spring Boot + LLM + Redis + PostgreSQL 架构")
返回: "✅ 架构图已生成...\n```mermaid\ngraph TD\n A[微信用户]-->B[Spring Boot]\n B-->C[DeepSeek LLM]\n...```"
```

### 场景 2：画流程图
```
用户: "用户注册登录的流程画出来"
LLM 调用: drawio(action=create, diagram_type=flowchart, description="注册→验证邮箱→登录→进入首页")
返回: 流程图
```

### 场景 3：搜索图形
```
用户: "draw.io 有没有 AWS 的图标"
LLM 调用: drawio(action=search, query="AWS")
返回: "🔍 图形库搜索结果（关键词：AWS）：..."
```

## 8. 风险与边界

| 风险 | 等级 | 缓解 |
|------|------|------|
| draw.io 托管服务不可用 | 低 | 托管在 draw.io 官方，SLA 高 |
| 图表渲染超时 | 中 | read-timeout 设 30s，返回超时提示而非崩溃 |
| Mermaid 语法 LLM 生成不标准 | 中 | 提供标准模板，LLM 只需填描述，框架生成语法 |
| 大响应超出微信消息限制 | 低 | 返回链接而非完整 HTML，截断长文本 |

## 9. 验证方式

1. 启动应用，日志中看到 `Draw.io MCP 客户端初始化` 和 tool 列表
2. 微信发"帮我画一个用户登录的流程图"
3. 确认收到图表 URL 或 Mermaid 代码
4. 微信发"drawio 有没有 Kubernetes 图标"
5. 确认收到搜索结果

## 10. 踩坑记录

### 坑 1：Server not initialized

**现象**：调用 `tools/call` 返回 `Bad Request: Server not initialized`

**根因**：标准 MCP 协议要求客户端先发送 `initialize` 请求建立会话，再发送 `notifications/initialized` 通知，之后才能使用 `tools/list` 和 `tools/call`。滴滴 MCP 不走标准协议所以没暴露这个问题。

**解决**：在构造函数中先调用 `initialize()`，成功后再 `discoverTools()`。

---

### 坑 2：Mcp-Session-Id 缺失

**现象**：加了 `initialize` 后仍然失败

**根因**：通过 `curl -v` 抓响应头发现，`initialize` 返回的 HTTP 头中有 `mcp-session-id: 06bcf5d9-...`，后续所有请求都必须携带 `Mcp-Session-Id` 头。这个 ID 在 HTTP Header 里，不在 JSON Body 里，容易忽略。

**解决**：
1. 重写 `postJson` → `restTemplate.exchange()`，从 `ResponseEntity` 的 Headers 中提取 `mcp-session-id`
2. 存储在 `AtomicReference<String>` 中
3. 后续所有请求通过 `mcpHeaders()` 自动带上 `Mcp-Session-Id`

---

### 坑 3：协议版本不匹配

**现象**：用 `protocolVersion: "2024-11-05"` 发起 initialize

**根因**：draw.io 使用的是 MCP 2025-03-26 Streamable HTTP 规范，不是已废弃的 2024-11-05 SSE 规范。

**解决**：使用 `protocolVersion: "2025-03-26"`。

---

### 坑 4：HTTP vs stdio 选型反复

**过程**：HTTP 遇到会话问题 → 想切换到 stdio（npx 本地进程）→ 用户指出不应加重本机负担

**最终决策**：draw.io 有官方托管 URL，走 HTTP 是正确的。问题不在方案选型，在于 HTTP 实现不够完善（缺少会话管理）。不应遇到问题就改方案，应该把当前方案做扎实。

---

### 经验总结

| 经验 | 说明 |
|------|------|
| 先用 `curl -v` 调通再写代码 | 能看见响应头，避免猜测 |
| MCP ≠ 简单 JSON-RPC | 有 `initialize` 握手和会话管理 |
| 有托管 URL 优先用 HTTP | 不占本机资源，部署更轻 |
| 统一传输层不意味着统一到 stdio | 应该统一到 langchain4j，但用各自合适的 transport |
