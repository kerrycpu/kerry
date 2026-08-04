# 架构技术文档

> Maven 物理模块见 [架构规范.md](架构规范.md)「一点五」与 [design/multi-module-architecture-design.md](design/multi-module-architecture-design.md)。  
> 启动：`mvn -pl claw-app -am spring-boot:run`（仓库根）。下列分层仍按**逻辑包**描述。

## 一、分层架构

```
用户消息
    │
    ▼
┌──────────────────────────────────┐
│         接入层                     │
│  ilink/IlinkService              │ ← SDK 回调 + 1s 心跳轮询
│  ilink/MessageProcessingService  │ ← 异步线程池 + 同用户串行
│  shell/CliShell                  │ ← IDE 命令行
└──────────────┬───────────────────┘
               ▼
┌──────────────────────────────────┐
│        Agent 调度层               │
│  agent/AgentDispatcher           │ ← 统一 LLM 路由 + Skill + Handler 责任链
│  agent/routing/AgentMessageRouter│ ← 文字消息 LLM 判 chat/didi/travel
└──────────────┬───────────────────┘
               ▼
┌──────────────────────────────────┐
│         Handler 层                │
│  HelpHandler       @1  help       │
│  VoiceHandler      @2  voice 命令 │
│  VersionHandler    @2  version    │
│  StatusHandler     @3  status     │
│  ChatHandler      @10  文字/图片/语音│
└──────────────┬───────────────────┘
               ▼
┌──────────────────────────────────┐
│        LLM 编排层                 │
│  llm/LlmService      ← 循环 Function Calling 编排
│  llm/LlmClient       ← HTTP 通信（文本+多模态）
│  llm/PromptBuilder   ← 提示词构造
└──────┬───────────────┬───────────┘
       ▼               ▼
┌──────────────┐ ┌────────────────┐
│  Tool 工具层  │ │  Memory 记忆层  │
│  tool/Tool   │ │  memory/       │
│  tool/ToolRegistry│ MemoryService │ ← 短期+长期记忆门面
│  tool/impl/  │ │  ContextMemory │ ← 媒体/暂存门面
│   17 个 Tool │ │  TraceStore(H2)│ ← Agent 链路追踪
│  tool/support/ Outbound*
└──────┬───────┘
       ▼
┌──────────────┐
│  service/     │ ← 基础设施层
│  speech/{asr,tts,voice,baidu}
│  reply/ weather/ search/ image/
│  amap/ train/ express/ horoscope/
└──────────────┘
```

---

## 二、完整包结构与类职责

```
com.example.demo
├── agent/
│   ├── AgentContext.java                消息上下文
│   ├── AgentDispatcher.java             责任链调度
│   ├── config/AgentSchedulingConfig.java
│   ├── extraction/MessageExtractor.java
│   ├── handler/
│   │   ├── MessageHandler.java
│   │   ├── support/ImageFlowService.java  图片识图/暂存/超时
│   │   └── impl/
│   │       ├── HelpHandler.java         @1
│   │       ├── VoiceHandler.java        @2 voice/音色 快捷命令
│   │       ├── VersionHandler.java      @2
│   │       ├── StatusHandler.java       @3
│   │       └── ChatHandler.java         @10 主入口
│   ├── llm/
│   │   ├── LlmClient.java
│   │   ├── LlmService.java              Function Calling 循环（≤5轮）
│   │   └── PromptBuilder.java
│   ├── tool/
│   │   ├── Tool.java
│   │   ├── ToolJson.java                JSON 参数解析
│   │   ├── ToolRegistry.java
│   │   ├── support/
│   │   │   ├── OutboundImageSupport.java  生图/搜图共用发送逻辑
│   │   │   └── OutboundReplySupport.java  异步 outbound 延迟文字回复
│   │   └── impl/
│   │       ├── WeatherTool.java
│   │       ├── SearchTool.java            联网搜索（web_search）
│   │       ├── TrainTicketTool.java       火车票（train_ticket）
│   │       ├── AmapTool.java              高德地图（amap）
│   │       ├── ExpressTrackTool.java      快递（express_track）
│   │       ├── HoroscopeTool.java         星座（horoscope）
│   │       ├── ImageGenTool.java          AI 生图（image_gen，异步）
│   │       ├── ImageSearchTool.java       图片搜索（image_search，异步）
│   │       ├── SpeechRecognitionTool.java  有状态：需暂存语音
│   │       ├── ToolListTool.java
│   │       └── VoiceTool.java           统一音色/TTS（action=list|set|reply|repeat）
│   ├── skill/
│   │   ├── Skill.java / SkillStep.java / SkillContext.java
│   │   ├── SkillRegistry.java / SkillExecutor.java
│   │   ├── WeatherCityResolver.java   景区→行政城市（查天气）
│   │   ├── TrainStationResolver.java  地区/景区→12306 站名
│   │   ├── didi/                      滴滴 Skill（DidiSkillExecutor 等）
│   │   └── impl/TravelSkill.java      出行规划 Skill
│   └── memory/
│       ├── MemoryService.java           记忆门面（短期 Redis + 长期 PG）
│       ├── ContextMemory.java           媒体/暂存门面
│       ├── ConversationStore.java       短期对话逻辑
│       ├── ConversationRepository.java  短期持久化接口
│       ├── redis/RedisConversationRepository.java
│       ├── longterm/
│       │   ├── LongTermMemoryRepository.java
│       │   ├── PgvectorLongTermMemoryRepository.java
│       │   ├── EmbeddingService.java
│       │   ├── RememberIntentDetector.java
│       │   └── LongTermMemoryExtractor.java
│       ├── h2/TraceStore.java           Agent 链路追踪（H2）
│       ├── PendingImageStore.java
│       ├── PendingVoiceStore.java
│       ├── PendingFileStore.java
│       ├── VoiceReplyOptionsStore.java
│       ├── OutboundImageStore.java
│       ├── OutboundFileStore.java
│       ├── ReplyClientStore.java
│       ├── DeferredReplyStore.java
│       ├── PendingImage.java
│       ├── PendingVoiceData.java
│       └── VoiceReplyOptions.java
├── service/                             基础设施
├── ilink/
├── controller/
└── shell/
```

---

## 三、消息处理全流程

### 3.1 文字消息 "北京天气怎么样"

```
AgentDispatcher → ChatHandler @10
    ↓
llmService.chat(userId, "北京天气怎么样", "北京天气怎么样")
    ↓
LlmService 循环:
  第1轮: buildOpenAiTools → LlmClient → tool_calls: weather({"city":"北京"})
         ToolRegistry.execute → WeatherService
  第2轮: PromptBuilder(长期记忆 + 短期历史 + 工具结果) → LlmClient → 自然语言回复
         memoryService.append() 存入短期历史（Redis）
    ↓
replyService.replyPreferringVoice(ctx, reply, false) → 文字回复
```

### 3.2 图片消息

```
ChatHandler → ImageFlowService:
  ① 秒回 "图片已收到，正在分析，请稍候"
  ② LlmClient 视觉模型 → visualDesc
  ③ 纯图：PendingImageStore 暂存 + 30s 超时回调（ChatHandler 注入 sendText）
  ④ 图文：拼 promptContent → llmService.chat(userId, userMessage, promptContent)

用户文字追问 → takeAllPendingImages → buildMultiImagePrompt → LLM
```

### 3.3 语音消息

```
AgentDispatcher: displayText = "[语音消息]" 或预识别文字
    ↓
ChatHandler @10:
  ① savePendingVoice(bytes, encodeType, sampleRate)
  ② setVoiceReplyOptions(voiceInput) — 默认 TTS 回复
  ③ promptContent 指示 LLM 先调 speech_recognition
  ④ LLM 循环 → SpeechRecognitionTool → Baidu ASR（使用真实 encodeType/sampleRate）
  ⑤ replyService.replyPreferringVoice → 短文字 TTS MP3
```

### 3.4 voice 快捷命令

```
用户 "voice 女声" → VoiceHandler @2（不经 LLM）
    → VoicePreferenceService.switchByKeyword → ctx.reply()
```

### 3.5 长期记忆（「记住」+ Prompt 召回）

```
用户 "记住我不吃辣"
    ↓
ChatHandler → llmService.chat() → 正常回复
    ↓
RememberIntentDetector 匹配 → LongTermMemoryExtractor（异步）
    → LLM 从对话历史提取事实 → memoryService.remember() → PostgreSQL pgvector

后续任意对话：
PromptBuilder.buildPrompt()
    → memoryService.buildLongTermContext(userId, query)  // 语义 recall
    → memoryService.buildHistory(userId)                  // Redis 短期历史
```

### 3.6 统一 LLM 路由（文字消息）

```
AgentDispatcher
    ↓
AgentMessageRouter.route()  ← LLM 读取用户消息 + 当前 Skill 上下文
    ├─ chat (+ clear_travel/didi pending) → ChatHandler
    ├─ didi → DidiSkillExecutor.handleRouted
    ├─ continue_didi → DidiSkillExecutor.handleActiveSession
    ├─ travel → SkillExecutor.startTravel
    └─ continue_travel → SkillExecutor.continuePending
```

**换话题清场**：用户说「今天天气」而旅游 Skill 仍在问出发地时，路由为 `chat` 且 `clear_travel_pending=true`，避免 pending 劫持。

### 3.7 滴滴 Skill 工作流

```
AgentDispatcher → DidiSkillExecutor.tryHandle()（优先于 SkillExecutor / ChatHandler）
    ↓
进行中会话 → 状态机（WAITING_CAR_TYPE / WAITING_CANCEL_CONFIRM）
新消息     → DidiIntentClassifier（LLM 路由，无关则交回 ChatHandler）
    ├─ ESTIMATE: 槽位 → didi_ticket estimate
    ├─ WAITING_CAR_TYPE: 用户选车型 → didi_ticket create（复用 PendingDidiRide traceId）
    ├─ LIST_ORDERS / QUERY: didi_ticket list_orders / query
    └─ CANCEL: 二次确认 → didi_ticket cancel
    ↓
client.sendText() 直接回复（不经 ChatHandler LLM）
```

**ChatHandler 隔离**：`DidiTool.supports()` 恒为 `false`，PromptBuilder 不含 didi_ticket 规则。

### 3.8 Skill 工作流（出行规划等）

```
AgentDispatcher → SkillExecutor.tryHandle()（Didi 未命中时；优先于 ChatHandler）
    ↓
SkillRegistry.match(userMessage) → TravelSkill 等
    ↓
Phase A: LLM 槽位提取 → 缺失项一次性反问 → 用户确认
Phase B: 分步执行（每步后 LLM 中控：CONTINUE / SKIP / FILL / ASK）
    ├─ 查车票前 TrainStationResolver：黔东南→凯里南
    ├─ 查天气前 WeatherCityResolver：庐山→九江
    └─ 失败可选步骤自动重试（车票/天气）
Phase C: LLM 汇总 → ReplyService 回复
```

**与 Function Calling 的区别**：Skill 步骤顺序固定、槽位可确认、失败分级；复杂出行任务走 Skill，简单单工具问题仍走 ChatHandler。

---

## 四、Tool 接口与清单

```java
public interface Tool {
    String name();
    String description();
    Map<String, Object> parameters();  // OpenAI JSON Schema

    String execute(String input);
    default String execute(String userId, String input) { return execute(input); }

    // 默认 true；仅 speech_recognition 覆写（需暂存语音）
    default boolean supports(String userId, String userMessage) { return true; }
}
```

| Tool | 功能 | supports 过滤 |
|------|------|:--:|
| `weather` | 天气查询 | 否 |
| `web_search` | 联网搜索 | 否 |
| `train_ticket` | 火车票余票（12306 直连 HTTP） | 否 |
| `amap` | 高德地图（搜地点/地理编码/驾车路线） | 否 |
| `express_track` | 快递物流（天聚数行 TianAPI） | 否 |
| `horoscope` | 星座运势（极速数据 API） | 否 |
| `kaiqiu` | 开球网乒乓球积分赛 | 否 |
| `image_gen` | AI 生图（异步，万相 API） | 否 |
| `image_search` | 图片搜索（异步，Serper Images + 下载） | 否 |
| `liepin` | 猎聘 CLI 职位/简历（liepin-cli） | 否 |
| `speech_recognition` | 语音转文字 | 是（有暂存语音时） |
| `tool_list` | 列出工具 | 否 |
| `voice` | 音色/TTS（action=list/set/reply/repeat） | 否 |

---

## 五、回复出口

| 场景 | 入口 |
|------|------|
| Handler 即时反馈（如「图片已收到」） | `ctx.reply()` |
| LLM 最终回复 + 可选 TTS | `ReplyService.replyPreferringVoice()` |
| 生图/搜图异步直发 | `tool/support/OutboundImageSupport` → `ILinkClient.sendImage()` |
| 生图/搜图延迟文字 | `tool/support/OutboundReplySupport` → `ReplyService.replyPreferringVoice()` |
| 生图/搜图 fallback | `OutboundImageStore` → `ChatHandler.takeOutboundImages()` |
| 图片超时自动推送 | ChatHandler 注入的 `Consumer<PendingImage>` → `client.sendText()` |

---

## 六、异步消息处理

```
SDK 线程 → submit() → 立刻返回
工作线程池 → AgentDispatcher.dispatch()
Semaphore(500) 限流；CompletableFuture 链保证同用户串行
```

---

## 七、配置项

| 配置项 | 默认值 | 说明 |
|--------|--------|------|
| `agent.image.wait` | 30s | 图片追问超时 |
| `agent.memory.ttl` | 2h | 短期记忆 Redis key TTL |
| `agent.memory.storage-rounds` | 100 | 短期存储最多轮数 |
| `agent.memory.prompt-rounds` | 10 | 喂给 LLM 的短期轮数 |
| `spring.data.redis.host` | localhost | 短期记忆 Redis |
| `agent.memory.long-term.enabled` | false | 长期记忆开关 |
| `agent.memory.long-term.jdbc-url` | — | PostgreSQL（pgvector） |
| `agent.memory.long-term.embedding.api.key` | — | Embedding API Key |
| `agent.memory.long-term.recall-limit` | 5 | Prompt 召回条数 |
| `agent.reply.voice.max-chars` | 500 | 语音回复最大字数 |
| `llm.text.model` | deepseek-v4-flash | 文本模型（可开 `llm.text.enable-thinking`） |
| `llm.vision.model` | qwen3.7-plus | 视觉模型 |
| `train.enabled` | true | 火车票查询开关 |
| `train.http.connect-timeout` | 3s | 12306 HTTP 连接超时 |
| `train.http.read-timeout` | 10s | 12306 HTTP 读取超时 |
| `train.station-js-url` | kyfw.12306.cn/.../station_name.js | 车站名对照表 |

## 八、记忆存储分工

| 类型 | 存储 | 门面 | 说明 |
|------|------|------|------|
| 短期对话 | Redis LIST | `MemoryService` | 最近 100 轮存、10 轮进 Prompt |
| 长期事实 | PostgreSQL + pgvector | `MemoryService` | 用户「记住」后异步提取入库；Prompt 语义 recall |
| 媒体暂存 | 进程内 Store | `ContextMemory` | 图片/语音/文件/TTS/outbound 等 |
| Agent Trace | H2 文件库 | `TraceStore` | 链路追踪，与对话记忆分离 |

---

## 九、12306 火车票（service/train）

```
TrainTicketTool
    → TrainQueryService (Train12306DirectService)
        → StationRegistry   懒加载 station_name.js，站名→telecode
        → Train12306ApiClient  init cookie + queryG/O/Z/A 轮询
        → TrainTicketParser   解析 pipe 分隔余票行
```

**说明**：原 12306 MCP（stdio JSON-RPC）已弃用，改为直连官方 `queryG` 等接口。Skill 层通过 `TrainStationResolver` 将州/景区映射为具体站名后再查票。
