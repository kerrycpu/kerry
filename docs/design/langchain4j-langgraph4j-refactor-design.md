# LangChain4j + LangGraph4j 渐进重构设计

> 状态：**一期 Chat 循环已落地；二期 Workflow 图（简历 / 滴滴 / 麦当劳）已落地**（2026-08-31）
> 分支：`refactor/langchain4j-langgraph4j`
> 决策：渐进替换，不整图重写 Master，不双轨新模块
> 关联：`架构规范.md`、`agent-capability-workflow-design.md`、`multi-mcp-integration-design.md`

---

## 1. 目标与非目标

### 1.1 目标

1. 用 **LangChain4j** 替换自研 Function Calling 循环（`LlmService` 手写 ≤7 轮 tool_calls）。
2. 用 **LangGraph4j `StateGraph`** 承接 **Workflow**（滴滴 / 麦当劳 / 一页简历），把强约束步骤从命令式 FSM 收成图。
3. **Capability**（Travel / Culture）继续由 Agent 规划、单点或组合调用，不做成固定步骤表。
4. 升级现有 LangChain4j **`1.0.0-beta2` → 1.18.x 稳定线**（MCP / RAG 分块一并跟上），消除 beta2 对现代 JSON Schema 的解析缺陷。
5. 保持现有分层：接入 → Dispatcher / Router → Handler → LLM/Tool/Memory → `service/`。

### 1.2 非目标（本期不做）

- 不上多进程多 Agent 运行时。
- 不把微信 iLink / 桌面 NDJSON 改成 LangGraph 节点。
- 不把 `service/` 第三方 HTTP 迁进 LangChain4j（天气、12306、百度等仍在 infra）。
- 不一次改完所有历史文档措辞；以本文 + `架构规范.md` 为准。
- 不做「新旧 Agent 双模块并行」长期双轨。

---

## 2. 现状与痛点

| 层 | 现状 | 问题 |
|----|------|------|
| LLM HTTP | 自研 `LlmClient`（RestTemplate + HttpURLConnection SSE） | 与 OpenAI 兼容协议重复实现；token / tool_calls / `reasoning_content` 全手写 |
| Function Calling | `LlmService` 循环 + `ToolRegistry.buildOpenAiTools` | 去重、disableAfterFirstSuccess、blocksOtherTools 都绑在编排循环上 |
| MCP | `langchain4j-mcp` 1.0.0-beta2 | 版本过旧；Excel schema 曾无法解析 |
| RAG | `DocumentByParagraphSplitter` 等 | 依赖旧 API，升级需改 import |
| 路由 | `AgentMessageRouter` LLM-First JSON | 可保留；不必第一期就图化 |
| Workflow | 滴滴/麦当劳 FSM、简历 Executor | 状态与步骤散落在多个 Store / if |

项目已用 DeepSeek OpenAI 兼容端点，且 **按用户** 覆盖 `ModelConfigStore`（key / url / model / thinking）。任何 ChatModel 必须走同一套解析，不能只靠静态 `application.properties` Bean。

---

## 3. 目标映射

```text
用户消息
    │
    ▼
接入（ilink / desktop）          ← 不改协议
    │
    ▼
AgentDispatcher + MessageRouter ← 一期仍自研；三期可选「路由图」
    │
    ├─ chat / Capability
    │     LangChain4j ChatModel + ToolSpecification
    │     现有 Tool 经适配器执行，业务仍在 service/
    │
    └─ Workflow（didi / mcdonalds / resume）
          LangGraph4j StateGraph
          节点只调现有 Executor / Tool / service
          进入/退出仍归 Router（方案 B）
```

| 现有概念 | 迁到 |
|----------|------|
| `LlmClient.call/streamCall` | LangChain4j `ChatModel` / `StreamingChatModel`（OpenAI 兼容，可配 baseUrl） |
| `LlmService` 循环 | 显式 `ChatModel.chat(ChatRequest)` + 自管 tool loop（见 4.2），**不用**纯 `@AiService` 一把替换 |
| `Tool` + `ToolRegistry` | 保留接口；增加 `LangChain4jToolBridge` → `ToolSpecification` + 执行委托 |
| 滴滴/麦当劳/简历步骤 | `StateGraph<XxxState>`，节点包装现有代码 |
| Travel/Culture Capability | **不**做成 Graph 步骤表；仍由 Chat/Tool 组合调用 |
| `PromptBuilder` + Redis 记忆 | 一期仍喂系统/用户消息；二期再评估 `ChatMemory` |
| MCP clients | 升级 `langchain4j-mcp`，transport 类名按新 API 修正 |

---

## 4. 关键设计决策

### 4.1 依赖版本

Spring Boot **4.1.0**，必须用 `*-spring-boot4-starter`（若引入 starter）。

| 属性 | 值 |
|------|-----|
| `langchain4j.version` | `1.18.1`（`langchain4j`、`langchain4j-open-ai`） |
| `langchain4j-mcp.version` | `1.18.1-beta28`（MCP 构件仍走 beta 线，**不能**与核心共用同一 version 属性） |
| `langgraph4j.version` | `1.8.22`（若 Central 已无该点版本则用同线最新 `1.8.24`） |
| 核心 | `dev.langchain4j:langchain4j`、`langchain4j-open-ai` |
| Spring | **不**用全局单例 `@Bean ChatModel`；按用户动态构建。不要引入会自动注册 ChatModel 的 starter |
| Graph | `org.bsc.langgraph4j:langgraph4j-core`（二期再加 `langgraph4j-langchain4j` 若节点需要 ChatModel） |
| MCP | `dev.langchain4j:langchain4j-mcp` 用 `langchain4j-mcp.version` |

依赖声明：

- `langchain4j` / `langchain4j-mcp` 继续在 **claw-infra**（MCP、文档解析）。
- `langchain4j-open-ai` 与编排在 **claw-agent**（agent 已依赖 infra，会传递 langchain4j 核心）。
- `langgraph4j-*` 在 **claw-domain**（Workflow 图）。禁止 infra 依赖 agent。

### 4.2 Chat 编排：不用纯 `@AiService` 一把替换

`@AiService` 不好表达：

- 按 `userId` 换 endpoint / key
- `disableAfterFirstSuccess` / `blocksOtherToolsOnSuccess`
- 桌面 `onTextDelta` + `onThinkingDelta`（DeepSeek `reasoning_content`）
- TraceStore 每轮 tool 记录

**一期采用：** `UserChatModelFactory` 按用户构建 `OpenAiChatModel` / `OpenAiStreamingChatModel`，`LlmService` 改为：

1. `PromptBuilder` 仍产出系统+用户文本（或改为 `List<ChatMessage>`）。
2. 用 LangChain4j 发 `ChatRequest`（带 `ToolSpecification`）。
3. 若有 tool calls：走现有 `ToolRegistry.execute`，把工具结果追加后再请求（循环上限仍 ≤7）。
4. 流式：`OpenAiStreamingChatModel` 的 `onPartialResponse` → `onTextDelta`；`onPartialThinking` → `onThinkingDelta`。

思考链：LangChain4j OpenAI 客户端已为 DeepSeek 提供 `returnThinking(true)`（解析 `reasoning_content` 到 `AiMessage.thinking()` / `onPartialThinking`）。Factory 在用户开启 thinking 时必须打开该开关，并设 `timeout` 与现网一致（连接 30s、读 300s）。若升级后 streaming thinking 仍为空，**降级回 `LlmClient.streamCall`**，不得静默丢掉桌面思考过程。

`LlmClient` 在一期末：结构化 JSON（路由、简历抽取）可先继续用 `callStructured`；三期再迁 `ChatRequest` + response format。

**URL 约定：** 现有 `llm.text.api.url` 是完整路径（默认 `https://api.deepseek.com/chat/completions`）。LangChain4j `OpenAiChatModel.baseUrl` 应不含 `/chat/completions`（官方 DeepSeek 示例用 `https://api.deepseek.com/v1`）。`UserChatModelFactory.toBaseUrl`：若 URL 以 `/chat/completions` 结尾则去掉该后缀；再保证末尾 `/`。单测覆盖这两种输入。

### 4.3 Tool 适配

新增 `LangChain4jToolBridge`（claw-agent）：

- `specifications(userId, userMessage)`：从 `ToolRegistry.buildOpenAiTools` 转 `ToolSpecification`（不要手写第二份 schema）。
- `execute(toolName, argumentsJson)`：委托 `ToolRegistry.execute`。
- 去重 / disable / block 逻辑**仍留在 LlmService**（行为不变），不塞进 LangChain4j 默认 ToolExecutor。

MCP Tool 仍是 `agent/tool/impl/*` 薄封装。

### 4.4 Workflow 图（二期）

每个 Workflow 一张图，状态为 Java record：

| Workflow | 图职责 | 不进图 |
|----------|--------|--------|
| 滴滴 | 估价→选车→确认→下单 合法转移 | 进/出会话（仍 Router） |
| 麦当劳 | 绑定/点餐合法转移 | 同上 |
| 简历 | 抽结构→Guards→渲染→外发 | 桌面大文件 `ref:` 通道 |

节点内部调用现有 `DidiSkillExecutor` / `McDonaldsSkillExecutor` / `ResumeWorkflowExecutor` 方法，**先抽方法再换调用方**，禁止在图节点里复制业务。

Capability **禁止**做成「旅游 7 步 StateGraph」。

### 4.5 路由（三期可选）

`AgentMessageRouter` 一期不动。若三期图化：仅 IDLE/CONTINUE/EXIT 决策节点，快路规则仍优先于 LLM。

---

## 5. 分期与验收

### 一期：依赖 + Chat 循环

- BOM 升级，MCP / RAG 编译与现有单测通过。
- `UserChatModelFactory` 读 `ModelConfigStore` + `llm.text.*`。
- `LlmService.chat` 走 LangChain4j ChatRequest；工具行为与现单测一致（去重、拦截、max loop）。
- 桌面流式 delta 仍可用；思考过程有明确降级策略（保留 LlmClient SSE 或等价解析）。
- 微信非流式 chat + tool 冒烟：问天气 / 搜一次。

### 二期：Workflow 图

- 简历：进图后仍一页 PDF + 头像（若有图）。
- 滴滴/麦当劳：原单测 FSM 转移到「图节点调用旧方法」，行为不变。

### 三期（可选）

- 路由决策改 ChatModel；`callStructured` 退役。
- 评估 `ChatMemory` 是否替换 `PromptBuilder` 拼历史（默认否，除非能证明不丢 Redis 摘要）。

---

## 6. 风险

| 风险 | 缓解 |
|------|------|
| MCP 1.18 API 大改 | 一期单独任务：只改 `*McpClient`；失败则对照编译错误改 import，不猜测类名 |
| DeepSeek thinking 丢失 | 流式先双通道：正文走 LC4j，thinking 走现有 SSE |
| 每用户动态 URL | 禁止全局单例 ChatModel；factory 按调用构建 |
| 工具 schema 丢失 | 从现有 OpenAI map 转换，单测对比 name/parameters |
| 图化后难以调试 | 节点打 TraceStore mark，与现有 `resume-skill` 等 mark 对齐 |
| 升级打破 Excel schema | 用升级后的 mcp 客户端回归 `ExcelMcpClient`（能连再测） |

---

## 7. 模块与文件（一期预告）

| 位置 | 职责 |
|------|------|
| `pom.xml` | `langchain4j.version`、`langchain4j-mcp.version`、`langgraph4j.version` |
| `claw-agent/.../llm/UserChatModelFactory.java` | 按用户构建 ChatModel |
| `claw-agent/.../llm/LangChain4jToolBridge.java` | ToolSpecification 桥 |
| `claw-agent/.../llm/LlmService.java` | 循环改为 ChatRequest |
| `claw-infra/.../*McpClient.java` | 跟上 mcp API |
| `claw-agent/.../rag/DocumentParserService.java` | splitter 包名（若升级改包） |

不改：`AgentDispatcher` 责任链顺序、Handler `@Order`、桌面 NDJSON 事件类型。

---

## 8. 已确认决策

- 方案 **1 渐进替换**（2026-08-29）
- 分支 `refactor/langchain4j-langgraph4j`
- Chat 用 ChatModel + 保留 ToolRegistry，不用纯 `@AiService` 覆盖行为
- Graph 只用于 Workflow，不用于 Travel/Culture 步骤表
- 接入层与 `service/` 第三方 HTTP 不迁框架
