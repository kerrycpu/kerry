# LangChain4j + LangGraph4j 渐进重构 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 用 LangChain4j 1.18.x 替换自研 Function Calling HTTP 循环，再用 LangGraph4j StateGraph 承接滴滴 / 麦当劳 / 简历 Workflow，且不改接入层与 `service/` 第三方 HTTP。

**Architecture:** 一期在 `claw-agent` 增加按用户构建的 `OpenAiChatModel` / `OpenAiStreamingChatModel`，`LlmService` 仍自管 ≤7 轮工具循环（去重 / disable / block 逻辑不动）。二期在 `claw-domain` 用 StateGraph 包装现有 Executor，Router 仍决定进入/退出。Travel / Culture 不做步骤图。

**Tech Stack:** Java 21、Spring Boot 4.1.0、LangChain4j 1.18.1、`langchain4j-mcp` 1.18.1-beta28、LangGraph4j 1.8.22（若无该点版本则 1.8.24）、JUnit 5、Mockito。

**Spec:** `docs/design/langchain4j-langgraph4j-refactor-design.md`

## Global Constraints

- 分支必须是 `refactor/langchain4j-langgraph4j`；不要切回 master 做这些改动。
- 工作区已有大量无关 WIP（简历头像、Memory 拆包等）：**只 stage 本任务文件**；用户未明确要求时不要 `git commit`。
- 新增/修改的 Java public/protected 方法必须有中文 Javadoc（类职责 + `@param` / `@return`）。
- 禁止全局 `@Bean ChatModel`；禁止 `@AiService` 一把替换 `LlmService`。
- 禁止把 Travel / Culture 做成固定步骤 StateGraph。
- 禁止 `claw-infra` 依赖 `claw-agent` 或 `claw-domain`。
- 不要引入 `langchain4j-*-spring-boot4-starter`（会抢注册 ChatModel）。
- `LlmClient.callStructured` 一期保留（路由 JSON、简历抽取）。
- MCP 核心版本与 MCP 构件版本必须分属性：`langchain4j.version=1.18.1`，`langchain4j-mcp.version=1.18.1-beta28`。

## File map

| File | Responsibility |
|------|----------------|
| `pom.xml` | 版本属性 |
| `claw-infra/pom.xml`、`claw-app/pom.xml` | MCP 用 `langchain4j-mcp.version` |
| `claw-agent/pom.xml` | 增加 `langchain4j-open-ai` |
| `claw-domain/pom.xml` | 二期增加 `langgraph4j-core` |
| `claw-infra/.../drawio/DrawioMcpClient.java` 等 | MCP 1.18 API |
| `claw-agent/.../llm/UserChatModelFactory.java` | 按用户解析 key/url/model/thinking |
| `claw-agent/.../llm/LangChain4jToolBridge.java` | OpenAI map → `ToolSpecification` |
| `claw-agent/.../llm/ChatRoundClient.java` | 一轮 LLM 往返抽象 |
| `claw-agent/.../llm/LangChain4jChatRoundClient.java` | ChatModel 实现 |
| `claw-agent/.../llm/LlmService.java` | 循环改走 `ChatRoundClient` |
| `claw-domain/.../skill/resume/ResumeWorkflowGraph.java` | 简历图 |
| `claw-domain/.../skill/didi/DidiWorkflowGraph.java` | 滴滴图 |
| `claw-domain/.../skill/mcdonalds/McDonaldsWorkflowGraph.java` | 麦当劳图 |
| `docs/架构规范.md` | LLM 层描述与版本 |

---

### Task 1: 升级 LangChain4j / MCP 并修编译

**Files:**
- Modify: `pom.xml`（properties）
- Modify: `claw-infra/pom.xml`、`claw-app/pom.xml`（mcp version 属性）
- Modify: `claw-infra/src/main/java/com/example/demo/service/drawio/DrawioMcpClient.java`
- Modify: `claw-infra/src/main/java/com/example/demo/service/excel/ExcelMcpClient.java`
- Modify: `claw-infra/src/main/java/com/example/demo/service/feishu/FeishuMcpClient.java`
- Modify: `claw-agent/src/main/java/com/example/demo/agent/memory/rag/DocumentParserService.java`（仅当 import 编译失败）

**Interfaces:**
- Consumes: 现有 `DefaultMcpClient` + `StdioMcpTransport` + `ToolExecutionRequest`
- Produces: 三个 MCP 客户端公共方法签名不变（`isEnabled()`、`callTool(String, String)` 仍返回 `String`）

- [ ] **Step 1: 改父 POM 属性**

```xml
<langchain4j.version>1.18.1</langchain4j.version>
<langchain4j-mcp.version>1.18.1-beta28</langchain4j-mcp.version>
```

`claw-infra` / `claw-app` 里 `langchain4j-mcp` 的 `<version>` 改为 `${langchain4j-mcp.version}`。`langchain4j` 核心仍用 `${langchain4j.version}`。

- [ ] **Step 2: 编译，按错误修 MCP**

Run:

```powershell
mvn -pl claw-infra -am compile
```

Expected: 若失败，集中在 `*McpClient.java`。按编译器改：

1. `new DefaultMcpClient.Builder()` 若无效，改为 `DefaultMcpClient.builder()`。
2. `executeTool` 现返回 `dev.langchain4j.agent.tool.ToolExecutionResult`，不再是 `String`。三个客户端统一写成：

```java
ToolExecutionResult executed = mcpClient.executeTool(
        ToolExecutionRequest.builder().name(toolName).arguments(args).build());
String r = executed.resultText();
```

若编译器提示访问器不是 `resultText()`，改用它提示的那个 getter（`text()` 等），三个文件保持一致。

3. `ExcelMcpClient` 里「beta2 无法解析现代 JSON Schema」注释改为：升级后允许在 debug 日志调用 `listTools()`；**启动路径仍不要强制 listTools**（避免 MCP 进程未装时阻塞启动）。

- [ ] **Step 3: RAG splitter**

Run:

```powershell
mvn -pl claw-agent -am compile
```

Expected: `DocumentByParagraphSplitter` / `Document.from` 若包名未变则无需改文件。若 `split` 返回类型变了，只改 `DocumentParserService.parseAndChunk` 内部，保持 `List<String>` 对外签名。

- [ ] **Step 4: 跑 MCP/RAG 相关单测**

```powershell
mvn -pl claw-infra,claw-agent -am "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Expected: 与本任务无关的失败不要在本任务里顺手修（记下即可）；本模块编译必须绿。

---

### Task 2: `UserChatModelFactory`（按用户构建 ChatModel）

**Files:**
- Create: `claw-agent/src/main/java/com/example/demo/agent/llm/UserChatModelFactory.java`
- Create: `claw-agent/src/test/java/com/example/demo/agent/llm/UserChatModelFactoryTest.java`
- Modify: `claw-agent/pom.xml` — 增加：

```xml
<dependency>
    <groupId>dev.langchain4j</groupId>
    <artifactId>langchain4j-open-ai</artifactId>
    <version>${langchain4j.version}</version>
</dependency>
```

**Interfaces:**
- Consumes: `ModelConfigStore.getOrDefault(userId, key, default)`；`@Value` 默认与 `LlmClient` 相同：
  - `llm.text.api.key`、`llm.text.api.url`（默认 `https://api.deepseek.com/chat/completions`）、`llm.text.model`、`llm.text.enable-thinking`
  - 视觉四项同 `LlmClient` 字段名
- Produces:
  - `static String toBaseUrl(String chatCompletionsUrl)`
  - `ChatModel chatModel(String userId, boolean vision)`
  - `StreamingChatModel streamingChatModel(String userId, boolean vision)`

- [ ] **Step 1: 写失败测试（纯 URL 规范化，不打网）**

```java
@Test
void stripsChatCompletionsSuffix() {
    assertEquals("https://api.deepseek.com/",
            UserChatModelFactory.toBaseUrl("https://api.deepseek.com/chat/completions"));
}

@Test
void keepsV1Base() {
    assertEquals("https://api.deepseek.com/v1/",
            UserChatModelFactory.toBaseUrl("https://api.deepseek.com/v1"));
}

@Test
void prefersUserUrlFromStore() {
    ModelConfigStore store = mock(ModelConfigStore.class);
    when(store.getOrDefault(eq("u1"), eq("text.api.url"), anyString()))
            .thenReturn("https://example.test/v1/chat/completions");
    when(store.getOrDefault(eq("u1"), eq("text.api.key"), anyString())).thenReturn("sk-test");
    when(store.getOrDefault(eq("u1"), eq("text.model"), anyString())).thenReturn("deepseek-chat");
    when(store.getOrDefault(eq("u1"), eq("text.enable-thinking"), eq(false))).thenReturn(true);

    UserChatModelFactory factory = new UserChatModelFactory(store,
            "sk-default", "https://api.deepseek.com/chat/completions", "deepseek-v4-flash", false,
            "sk-vis", "https://api.deepseek.com/chat/completions", "deepseek-chat", false);

    assertEquals("https://example.test/v1/",
            UserChatModelFactory.toBaseUrl(
                    store.getOrDefault("u1", "text.api.url", "unused")));
    ChatModel model = factory.chatModel("u1", false);
    assertNotNull(model);
}
```

- [ ] **Step 2: 跑测试确认失败**

```powershell
mvn -pl claw-agent -am "-Dtest=UserChatModelFactoryTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Expected: FAIL，类不存在。

- [ ] **Step 3: 实现 factory**

```java
/**
 * 按用户偏好构建 LangChain4j OpenAI 兼容 ChatModel，禁止进程级单例。
 */
@Component
public class UserChatModelFactory {

    public static String toBaseUrl(String chatCompletionsUrl) {
        if (chatCompletionsUrl == null || chatCompletionsUrl.isBlank()) {
            return "https://api.deepseek.com/";
        }
        String u = chatCompletionsUrl.trim();
        if (u.endsWith("/chat/completions")) {
            u = u.substring(0, u.length() - "/chat/completions".length());
        }
        if (!u.endsWith("/")) {
            u = u + "/";
        }
        return u;
    }

    public ChatModel chatModel(String userId, boolean vision) {
        boolean think = resolveThink(userId, vision);
        return OpenAiChatModel.builder()
                .apiKey(resolveKey(userId, vision))
                .baseUrl(toBaseUrl(resolveUrl(userId, vision)))
                .modelName(resolveModel(userId, vision))
                .timeout(Duration.ofMinutes(5))
                .returnThinking(think)
                .sendThinking(think)
                .build();
    }

    public StreamingChatModel streamingChatModel(String userId, boolean vision) {
        boolean think = resolveThink(userId, vision);
        return OpenAiStreamingChatModel.builder()
                .apiKey(resolveKey(userId, vision))
                .baseUrl(toBaseUrl(resolveUrl(userId, vision)))
                .modelName(resolveModel(userId, vision))
                .timeout(Duration.ofMinutes(5))
                .returnThinking(think)
                .sendThinking(think)
                .build();
    }
}
```

`resolveKey` / `resolveUrl` / `resolveModel` / `resolveThink` 的 key 字符串必须与 `LlmClient.resolve` 完全一致（`text.api.key`、`text.api.url`、`text.model`、`text.enable-thinking` 及 vision 对应项）。key 空白时抛 `IllegalStateException("未配置文本模型")` 或 `"未配置视觉模型"`（与 `LlmClient` 相同）。

- [ ] **Step 4: 再跑测试**

Expected: PASS。

---

### Task 3: `LangChain4jToolBridge`

**Files:**
- Create: `claw-agent/src/main/java/com/example/demo/agent/llm/LangChain4jToolBridge.java`
- Create: `claw-agent/src/test/java/com/example/demo/agent/llm/LangChain4jToolBridgeTest.java`

**Interfaces:**
- Consumes: `ToolRegistry.buildOpenAiTools(userId, userMessage)` 返回的 OpenAI map（`type=function`，`function.name/description/parameters`）
- Produces:
  - `List<ToolSpecification> specifications(String userId, String userMessage)`
  - `String execute(String userId, String toolName, String argumentsJson, String userMessage)` → `toolRegistry.execute(...)`

- [ ] **Step 1: 失败测试**

```java
@Test
void copiesNameDescriptionAndPropertyKeys() {
    ToolRegistry registry = mock(ToolRegistry.class);
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("type", "object");
    params.put("properties", Map.of("city", Map.of("type", "string")));
    params.put("required", List.of("city"));
    Map<String, Object> fn = new LinkedHashMap<>();
    fn.put("name", "weather");
    fn.put("description", "查天气");
    fn.put("parameters", params);
    when(registry.buildOpenAiTools("u", "北京天气"))
            .thenReturn(List.of(Map.of("type", "function", "function", fn)));

    LangChain4jToolBridge bridge = new LangChain4jToolBridge(registry, new ObjectMapper());
    ToolSpecification spec = bridge.specifications("u", "北京天气").get(0);
    assertEquals("weather", spec.name());
    assertEquals("查天气", spec.description());
    assertNotNull(spec.parameters());
}

@Test
void executeDelegatesToRegistry() {
    ToolRegistry registry = mock(ToolRegistry.class);
    when(registry.execute("weather", "u", "{\"city\":\"武汉\"}", "原文"))
            .thenReturn("晴");
    LangChain4jToolBridge bridge = new LangChain4jToolBridge(registry, new ObjectMapper());
    assertEquals("晴", bridge.execute("u", "weather", "{\"city\":\"武汉\"}", "原文"));
}
```

- [ ] **Step 2: 跑测试确认失败**

```powershell
mvn -pl claw-agent -am "-Dtest=LangChain4jToolBridgeTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Expected: FAIL，类不存在。

- [ ] **Step 3: 实现转换**

从 `buildOpenAiTools` 的每项取出 `function` map。`parameters` 为 null 时用空 `JsonObjectSchema.builder().build()`。非 null 时：

```java
String json = objectMapper.writeValueAsString(parametersMap);
JsonObjectSchema schema = Json.fromJson(json, JsonObjectSchema.class);
```

`Json` 用 `dev.langchain4j.internal.Json`。若 `fromJson` 对 schema 失败，改为 `ToolSpecification.builder().name().description().parameters(JsonObjectSchema.builder().build())` **之前必须先让带 properties 的测试过**——不要用空 schema 糊弄 `copiesNameDescriptionAndPropertyKeys`。

`specifications` 在 `buildOpenAiTools` 已过滤 disabled / `supports`，本桥不要再滤一层。

- [ ] **Step 4: 再跑测试**

Expected: PASS。

---

### Task 4: `ChatRoundClient` + LangChain4j 实现（还不改 LlmService 循环）

**Files:**
- Create: `claw-agent/src/main/java/com/example/demo/agent/llm/ChatRoundClient.java`
- Create: `claw-agent/src/main/java/com/example/demo/agent/llm/LangChain4jChatRoundClient.java`
- Create: `claw-agent/src/test/java/com/example/demo/agent/llm/LangChain4jChatRoundClientTest.java`

**Interfaces:**
- Consumes: `UserChatModelFactory`、`LangChain4jToolBridge`、`LlmClient`（仅 stream 降级）
- Produces:

```java
public interface ChatRoundClient {
    LlmClient.LlmResponse complete(String userId, String prompt, List<Map<String, Object>> tools);
    LlmClient.LlmResponse stream(
            String userId,
            String prompt,
            List<Map<String, Object>> tools,
            Consumer<String> onTextDelta,
            Consumer<String> onThinkingDelta);
}
```

- [ ] **Step 1: 失败测试（mock ChatModel，不打网）**

给 `LangChain4jChatRoundClient` 增加包内可见构造：`(ChatModel model, StreamingChatModel streaming, LangChain4jToolBridge bridge, LlmClient fallback)`，测试注入 mock `ChatModel`：

```java
@Test
void mapsAiMessageTextToLlmResponse() {
    ChatModel model = mock(ChatModel.class);
    when(model.chat(any(ChatRequest.class))).thenReturn(
            ChatResponse.builder().aiMessage(AiMessage.from("你好")).build());
    LangChain4jChatRoundClient client = new LangChain4jChatRoundClient(
            model, null, mock(LangChain4jToolBridge.class), mock(LlmClient.class));
    LlmClient.LlmResponse r = client.complete("u", "prompt", List.of());
    assertEquals("你好", r.content());
    assertFalse(r.hasToolCalls());
}

@Test
void mapsToolExecutionRequests() {
    ChatModel model = mock(ChatModel.class);
    ToolExecutionRequest treq = ToolExecutionRequest.builder()
            .id("1").name("weather").arguments("{\"city\":\"武汉\"}").build();
    when(model.chat(any(ChatRequest.class))).thenReturn(
            ChatResponse.builder().aiMessage(AiMessage.from(treq)).build());
    LangChain4jChatRoundClient client = new LangChain4jChatRoundClient(
            model, null, mock(LangChain4jToolBridge.class), mock(LlmClient.class));
    LlmClient.LlmResponse r = client.complete("u", "prompt", List.of());
    assertTrue(r.hasToolCalls());
    assertEquals("weather", r.toolCalls().get(0).name());
    assertEquals("{\"city\":\"武汉\"}", r.toolCalls().get(0).arguments());
}
```

`AiMessage.from(ToolExecutionRequest)` / `ChatResponse.builder()` 若 1.18.1 签名不同，按编译器改测试，但断言语义不变。

- [ ] **Step 2: 跑测试确认失败**

```powershell
mvn -pl claw-agent -am "-Dtest=LangChain4jChatRoundClientTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Expected: FAIL。

- [ ] **Step 3: 实现 `complete`**

1. `ChatRequest.builder().messages(UserMessage.from(prompt)).toolSpecifications(fromOpenAiMaps(tools)).build()`。一期 prompt 仍是 `PromptBuilder` 拼好的整段文本，用单条 `UserMessage` 即可（不要拆 system/user，避免和现网 prompt 不一致）。
2. `tools == null || tools.isEmpty()` 时不要带 `toolSpecifications`。
3. `AiMessage.hasToolExecutionRequests()` 为真 → `LlmResponse.toolCalls(...)`；否则 `LlmResponse.text(ai.text())`。
4. token：若 `ChatResponse.tokenUsage()` 非 null，填 `LlmResponse.TokenUsage`。

Spring 生产构造：注入 `UserChatModelFactory`，每次 `complete` 调 `factory.chatModel(userId, false)`（chat 循环暂不走视觉；视觉仍由 `LlmClient.call` 给简历抽取等）。

- [ ] **Step 4: 实现 `stream`**

使用 `factory.streamingChatModel(userId, false)`：

- `onPartialResponse(String token)` → 若 `onTextDelta != null` 则回调（与现 `LlmService` 一样：工具轮由调用方缓冲，本客户端只管往外吐）。
- `onPartialThinking(...)` → `onThinkingDelta`。`PartialThinking` 取文本用其 `text()`（若类型是 `String` 则直接用）。
- `onCompleteResponse` 聚合成与 `complete` 相同的 `LlmResponse`。
- 若 streaming 抛错或 `onComplete` 的 thinking 全空且用户开了 thinking：调用 `fallback.streamCall(userId, prompt, null, tools, onTextDelta, onThinkingDelta)` 并返回其结果。

- [ ] **Step 5: 再跑测试**

Expected: PASS。

---

### Task 5: `LlmService` 改走 `ChatRoundClient`

**Files:**
- Modify: `claw-agent/src/main/java/com/example/demo/agent/llm/LlmService.java`
- Modify: `claw-agent/src/test/java/com/example/demo/agent/llm/LlmServiceTest.java`

**Interfaces:**
- Consumes: `ChatRoundClient.complete` / `stream`（替换对 `LlmClient.call` / `streamCall` 的依赖）
- Produces: `LlmService` 公共 `chat(...)` 签名不变；去重 / `MAX_LOOPS=7` / `disableAfterFirstSuccess` 过滤逻辑一行都不要删

- [ ] **Step 1: 先改测试为 mock `ChatRoundClient`**

把 `LlmService` 构造改为 `(ChatRoundClient chatRoundClient, PromptBuilder, MemoryService, ToolRegistry, AgentTraceRecorder)`。

原 `when(llmClient.call(...))` 改为：

```java
when(chatRoundClient.complete(eq("user"), eq("prompt"), anyList()))
        .thenReturn(LlmResponse.text("reply"));
```

流式测试改为 `when(chatRoundClient.stream(...))`。

`firstAllDuplicateRoundContinuesThenAllowsWriteTool` 里连续 `thenReturn` 的四段响应保持原顺序。

- [ ] **Step 2: 跑 `LlmServiceTest` 确认因构造/方法不匹配而失败**

```powershell
mvn -pl claw-agent -am "-Dtest=LlmServiceTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Expected: FAIL（编译或 mock 对不上）。

- [ ] **Step 3: 改 `invokeModel`**

```java
private LlmResponse invokeModel(
        String userId,
        String prompt,
        List<Map<String, Object>> tools,
        Consumer<String> onTextDelta,
        Consumer<String> onThinkingDelta) {
    if (onTextDelta == null && onThinkingDelta == null) {
        return chatRoundClient.complete(userId, prompt, tools);
    }
    StringBuilder pendingText = new StringBuilder();
    Consumer<String> bufferedTextDelta = onTextDelta == null ? null : piece -> {
        if (piece != null && !piece.isEmpty()) {
            pendingText.append(piece);
        }
    };
    LlmResponse response = chatRoundClient.stream(
            userId, prompt, tools, bufferedTextDelta, onThinkingDelta);
    if (!response.hasToolCalls() && onTextDelta != null && !pendingText.isEmpty()) {
        onTextDelta.accept(pendingText.toString());
    }
    return response;
}
```

循环体内 `applyToolFilters`、`isDuplicateToolCall`、`toolRegistry.execute` 保持原样。

- [ ] **Step 4: 再跑测试**

```powershell
mvn -pl claw-agent -am "-Dtest=LlmServiceTest,LangChain4jChatRoundClientTest,LangChain4jToolBridgeTest,UserChatModelFactoryTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Expected: PASS。

- [ ] **Step 5: 全模块编译**

```powershell
mvn -pl claw-app -am compile
```

Expected: 所有仍注入 `LlmService(LlmClient, ...)` 的测试/配置改为新构造。用 `rg "new LlmService("` 修干净。

---

### Task 6: 同步架构文档（一期收口）

**Files:**
- Modify: `docs/架构规范.md`（LLM 编排层那一段）
- Modify: `docs/design/langchain4j-langgraph4j-refactor-design.md` 第一节状态改为「一期代码进行中 / 已完成」以实际为准

- [ ] **Step 1: 把「LlmClient HTTP + 自研 FC」改成「ChatRoundClient（LangChain4j）+ LlmService 自管循环；LlmClient 保留 callStructured 与 stream 降级」**
- [ ] **Step 2: 轮次写 ≤7（与代码 `MAX_LOOPS` 一致，不要再写 ≤5）**
- [ ] **Step 3: 确认未把 Workflow 叫 Skill、未把 Capability 画进 StateGraph**

一期到此可停，等用户确认后再做 Task 7–9。

---

### Task 7: 简历 Workflow → StateGraph

**Files:**
- Modify: `claw-domain/pom.xml` 增加：

```xml
<dependency>
    <groupId>org.bsc.langgraph4j</groupId>
    <artifactId>langgraph4j-core</artifactId>
    <version>${langgraph4j.version}</version>
</dependency>
```

父 POM 增加 `<langgraph4j.version>1.8.22</langgraph4j.version>`。若依赖解析失败，改为 `1.8.24`。

- Create: `claw-domain/src/main/java/com/example/demo/agent/skill/resume/ResumeWorkflowGraph.java`
- Create: `claw-domain/src/test/java/com/example/demo/agent/skill/resume/ResumeWorkflowGraphTest.java`
- Modify: `ResumeRouteContributor.java`：`handle` 改为 `resumeWorkflowGraph.invoke(userId, text, sender)`
- Modify: `ResumeWorkflowExecutor.java`：把 `handle` 内阶段抽成 package 可见方法供图节点调用，**不要复制**抽取/渲染逻辑

**Interfaces:**
- Consumes: `ResumeWorkflowExecutor` 现有阶段方法
- Produces: `void invoke(String userId, String userMessage, ReplySender sender) throws IOException`

图结构（固定边，无 LLM 选边）：

```text
START → ingest → extract → render → send → END
```

`ingest`：读 pending 文件 / 粘贴正文 / 证件照（现 `handle` 前半）。  
`extract`：LLM 结构化（现 extractor）。失败则设 state `failed=true`，条件边到 END（仍由 executor 原失败文案 `ctx.reply`）。  
`render` / `send`：现 renderer + `ReplySender.sendFile`。

状态类：

```java
public class ResumeGraphState extends AgentState {
    public static final Map<String, Channel<?>> SCHEMA = Map.of(
            "userId", Channels.base(String::new),
            "failed", Channels.base(() -> Boolean.FALSE)
    );
    public ResumeGraphState(Map<String, Object> init) { super(init); }
}
```

Channel API 若 1.8.22 与文档不一致，按 `org.bsc.langgraph4j.state.Channels` 实际方法改，但节点仍返回 `Map<String, Object>` 更新。

- [ ] **Step 1: 写图测试：mock executor 的阶段方法，断言节点顺序调用一次 extract + 一次 render**
- [ ] **Step 2: 跑测试失败**
- [ ] **Step 3: 实现 Graph + 抽方法 + Contributor 改调用**
- [ ] **Step 4: 跑现有 `ResumeWorkflowExecutorTest`、`ResumeRouteContributorTest`、新 Graph 测试**

```powershell
mvn -pl claw-domain -am "-Dtest=ResumeWorkflowExecutorTest,ResumeRouteContributorTest,ResumeWorkflowGraphTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Expected: PASS。头像 / 一页 PDF 行为与抽方法前一致。

---

### Task 8: 滴滴 Workflow → StateGraph

**Files:**
- Create: `claw-domain/src/main/java/com/example/demo/agent/skill/didi/DidiWorkflowGraph.java`
- Create: `claw-domain/src/test/java/com/example/demo/agent/skill/didi/DidiWorkflowGraphTest.java`
- Modify: `DidiRouteContributor`（或当前调用 `DidiSkillExecutor.handleRouted` / `handleActiveSession` 的入口）改为图 `invoke`
- Modify: `DidiSkillExecutor`：每个原 FSM 分支抽成方法，图条件边按 `DidiRideSession` 状态选节点

**Interfaces:**
- 进入/退出会话仍由 Router；图内只有估价→选车→确认→下单及进行中会话转移
- 节点只调 executor 方法，不在节点里写 12306/HTTP

条件边返回节点名：`quote` / `chooseCar` / `confirm` / `placeOrder` / `activeSession` / `end`。

- [ ] **Step 1: 用现有 `DidiSkillExecutorTest` 场景写 Graph 测试（mock executor 方法）**
- [ ] **Step 2: 实现图并改入口**
- [ ] **Step 3:**

```powershell
mvn -pl claw-domain -am "-Dtest=DidiSkillExecutorTest,DidiIntentClassifierTest,DidiWorkflowGraphTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Expected: PASS。

---

### Task 9: 麦当劳 Workflow → StateGraph

**Files:**
- Create: `claw-domain/src/main/java/com/example/demo/agent/skill/mcdonalds/McDonaldsWorkflowGraph.java`
- Create: `claw-domain/src/test/java/com/example/demo/agent/skill/mcdonalds/McDonaldsWorkflowGraphTest.java`
- Modify: 麦当劳 RouteContributor 入口
- Modify: `McDonaldsSkillExecutor`：`handleActiveSession` / `handleRouted` / `handleOrderInquiry` 抽方法给节点

- [ ] **Step 1: Graph 测试覆盖绑定/点餐合法转移（与现 executor 单测同一断言）**
- [ ] **Step 2: 实现并改入口**
- [ ] **Step 3:**

```powershell
mvn -pl claw-domain -am "-Dtest=McDonaldsSkillExecutorTest,McDonaldsWorkflowGraphTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Expected: PASS。类名若与仓库不一致，以 `claw-domain/src/test/java/com/example/demo/agent/skill/mcdonalds/` 实际测试类名为准。

---

### Task 10: 三期（默认跳过）

**不要开始**，除非用户明确说做路由图化。

若开始：只把 `AgentMessageRouter` 的 LLM JSON 决策换成 `ChatRoundClient.complete` + 原 schema；快路规则仍优先。不要把 iLink/NDJSON 放进图。`callStructured` 仅在路由与简历抽取都迁完后删除。

---

## Self-review

| Spec 要求 | 任务 |
|-----------|------|
| 升级 1.18.x + 分开 MCP 版本 | Task 1 |
| 按用户 ChatModel，禁止单例 Bean | Task 2 |
| Tool 桥接，循环策略留 LlmService | Task 3–5 |
| DeepSeek `returnThinking` + SSE 降级 | Task 2、4 |
| 保留 `callStructured` | Task 5 不删 LlmClient |
| 简历/滴滴/麦当劳图，Capability 不图化 | Task 7–9 |
| 接入层 / service HTTP 不迁 | 无对应改动 |
| 架构文档 | Task 6 |
| 路由图 | Task 10 跳过 |
