# 306-token — 微信 AI 机器人

基于 Spring Boot 的微信 Clawbot 机器人，通过 iLink SDK 接入微信，LLM 分析意图、调用工具、组织回复。支持文本对话、图片理解、语音识别、天气查询、上下文记忆。

**技术栈**：Spring Boot 4.1 / Java 21 / iLink SDK / 通义千问 Qwen3.7-Plus / 百度 ASR+TTS / 心知天气

---

## 一、分层架构

```
用户消息
    │
    ▼
┌──────────────────────────────────┐
│         接入层                     │
│  ilink/IlinkService              │ ← SDK 回调入口 + 消息提交
│  ilink/MessageProcessingService  │ ← 异步线程池 + 同用户排队
│  shell/CliShell                  │ ← IDE 命令行交互
└──────────────┬───────────────────┘
               ▼
┌──────────────────────────────────┐
│        Agent 调度层               │
│  agent/AgentDispatcher           │ ← 责任链遍历 Handler
│  agent/AgentContext              │ ← 消息上下文（内容+回复能力）
│  agent/extraction/MessageExtractor│ ← 提取文字/图片/语音
└──────────────┬───────────────────┘
               ▼
┌──────────────────────────────────┐
│         Handler 层                │  ← @Order 控制匹配优先级
│  HelpHandler       @1  help命令   │
│  VersionHandler    @2  version    │
│  StatusHandler     @3  status     │
│  ImageMessageHandler @5 图片      │
│  VoiceMessageHandler @6 语音      │
│  TextHandler      @10 文字(主入口) │
│  DefaultHandler   @99 兜底        │
└──────────────┬───────────────────┘
               ▼
┌──────────────────────────────────┐
│        LLM 编排层                 │
│  llm/LlmService      ← 循环 Function Calling 编排
│  llm/LlmClient       ← HTTP 通信（文本+多模态）
│  llm/PromptBuilder   ← 提示词构造
│  llm/ToolCallParser  ← 解析 LLM 工具调用 JSON
└──────┬───────────────┬───────────┘
       ▼               ▼
┌──────────────┐ ┌────────────────┐
│  Tool 工具层  │ │  Memory 记忆层  │
│  tool/Tool   │ │  memory/       │
│  tool/ToolRegistry│ ContextMemory│
│  tool/impl/  │ │  对话历史+图片暂存│
│   WeatherTool│ └────────────────┘
└──────┬───────┘
       ▼
┌──────────────┐
│  外部服务层   │
│  weather/    │ ← 心知天气 API
│  speech/     │ ← 百度 ASR / TTS
│  ocr/        │ ← 百度 OCR（已废弃）
│  reply/      │ ← 统一回复出口
└──────────────┘
```

---

## 二、完整包结构与类职责

```
com.example.demo
├── DemoApplication.java                 Spring Boot 启动入口

├── shell/
│   └── CliShell.java                    IDE 命令行交互（help/version/status/weather/testilink/exit）

├── ilink/
│   ├── IlinkService.java                iLink SDK 封装：登录、心跳配置(1s)、消息回调
│   └── MessageProcessingService.java    异步消息处理：Semaphore限流 + CompletableFuture同用户串行

├── controller/
│   └── QrController.java               /qr 端点，浏览器扫码登录

├── agent/
│   ├── AgentContext.java                消息上下文（fromUserId + content + 图片/语音数据 + reply方法）
│   ├── AgentDispatcher.java             责任链调度：提取消息 → 组装上下文 → 遍历Handler匹配执行
│   │
│   ├── config/
│   │   └── AgentSchedulingConfig.java   TaskScheduler 线程池配置
│   │
│   ├── extraction/
│   │   └── MessageExtractor.java        从SDK消息中提取文字/下载图片/下载语音，带延迟日志
│   │
│   ├── handler/
│   │   ├── MessageHandler.java          接口：matches(text) + handle(ctx)
│   │   └── impl/
│   │       ├── HelpHandler.java         @1  匹配"help"/"帮助" → 返回命令列表
│   │       ├── VersionHandler.java      @2  匹配"version" → 返回版本号
│   │       ├── StatusHandler.java       @3  匹配"status" → 返回运行状态
│   │       ├── ImageMessageHandler.java @5  匹配"[图片消息]" → 视觉模型+暂存+超时
│   │       ├── VoiceMessageHandler.java @6  匹配"[语音消息]" → ASR转文字+LLM+语音回复
│   │       ├── TextHandler.java         @10 匹配所有非空文本 → LLM处理+图文合并
│   │       └── DefaultHandler.java      @99 永远true → 兜底回显
│   │
│   ├── llm/
│   │   ├── LlmClient.java               HTTP通信层：纯文本/多模态请求，文本视觉独立配置
│   │   ├── LlmService.java              编排层：循环Function Calling(≤5轮)，ChatResult封装
│   │   ├── PromptBuilder.java           提示词构造：工具列表+历史+用户消息
│   │   └── ToolCallParser.java          解析LLM返回的 {"tool":"xxx","input":"xxx"} JSON
│   │
│   ├── tool/
│   │   ├── Tool.java                    工具接口：name()+description()+execute()+supports()
│   │   ├── ToolRegistry.java            工具注册中心：收集Tool Bean，匹配/执行/意图过滤
│   │   └── impl/
│   │       └── WeatherTool.java         天气查询工具：意图词过滤+directReply跳过LLM润色
│   │
│   ├── memory/
│   │   └── ContextMemory.java           对话历史(≤10轮,TTL2h) + 图片暂存(UUID防并发)
│   │
│   ├── speech/
│   │   ├── SpeechService.java           接口：语音识别 recognize()
│   │   ├── VoiceSynthesisService.java   接口：语音合成 synthesize()
│   │   ├── SynthesizedVoice.java        合成结果 record（bytes+格式+时长）
│   │   ├── WeChatVoiceFormat.java       微信协议 encode_type 常量
│   │   ├── impl/
│   │   │   ├── BaiduSpeechService.java      百度ASR实现
│   │   │   ├── BaiduVoiceSynthesisService.java  百度TTS实现（输出MP3）
│   │   │   ├── BaiduAccessTokenProvider.java    百度API token管理
│   │   │   └── SilkVoiceTranscoder.java         PCM→SILK转码（已废弃）
│   │   └── util/
│   │       └── Mp3AudioUtils.java            MP3时长估算
│   │
│   ├── reply/
│   │   ├── ReplyService.java            统一回复出口：短→语音文件(sendFile)，长→文字
│   │   └── VoiceReplyIntentDetector.java 检测"语音回复"触发词，剥离得到真实问题
│   │
│   └── ocr/
│       ├── OcrService.java              接口：图片文字识别
│       └── impl/
│           └── BaiduOcrService.java      百度OCR实现（已废弃，视觉模型替代）

└── weather/
    └── WeatherService.java              心知天气API：查询+缓存(10min)+超时控制
```

---

## 三、消息处理全流程

### 3.1 文字消息 "今天北京天气怎么样"

```
微信服务器 → SDK回调
    ↓
IlinkService.onMessage()
    ↓
MessageProcessingService.submit()        ← SDK线程立刻释放
    ↓ (工作线程)
AgentDispatcher.dispatch()
    ├─ MessageExtractor.extract()         ← 提取文字="今天北京天气怎么样"
    ├─ displayText = "今天北京天气怎么样"
    ├─ AgentContext(fromUser, text, client, null, null)
    └─ 遍历Handler:
        HelpHandler.matches → false
        VersionHandler.matches → false
        StatusHandler.matches → false
        ImageMessageHandler.matches("[图片消息]") → false
        VoiceMessageHandler.matches("[语音消息]") → false
        TextHandler.matches(非空) → true
            ↓
TextHandler.handle(ctx):
    ├─ VoiceReplyIntentDetector.parse()   ← 剥离"语音回复"触发词
    ├─ imageHandler.cancelTimeout()       ← 取消图片超时
    ├─ takePendingImage() → null          ← 无暂存图片
    ├─ LlmService.chat(userId, text, null)
    │   │
    │   ├─ 第1轮: PromptBuilder → LlmClient → {"tool":"weather","input":"北京"}
    │   │         ToolRegistry.execute("weather","北京") → 心知天气 → "北京 晴 30°C"
    │   │
    │   └─ 第2轮: PromptBuilder → LlmClient → "北京今天晴朗，气温30°C..."
    │             contextMemory.append()  ← 存入对话历史
    │
    └─ ReplyService.replyPreferringVoice()  ← 短文字→TTS→sendFile，长文字→sendText
        └─ ctx.reply() → client.sendText() → 用户收到回复
```

### 3.2 图片消息

```
微信用户发图
    ↓
AgentDispatcher → displayText = "[图片消息]"
    ↓
ImageMessageHandler @5:
    ① ctx.reply("正在分析")                         ← 秒回
    ② llmService.chat("描述图片", imageBytes)        ← 视觉模型
    ③ contextMemory.savePendingImage(visualDesc)     ← 暂存描述
    ④ taskScheduler.schedule(onTimeout, 30s后)       ← 超时闹钟
    ⑤ ctx.reply("分析完成，30秒内可追问")

    用户发文字追问 → TextHandler @10:
        ① cancelTimeout()                            ← 取消闹钟
        ② takePendingImage() → visualDesc             ← 取出描述
        ③ llmService.chat("描述+用户问", null)         ← 纯文字LLM（不传图）
```

### 3.3 语音消息

```
微信用户发语音
    ↓
AgentDispatcher → displayText = "[语音消息]"
    ↓
VoiceMessageHandler @6:
    ① encodeType检测 → SILK(1)拒绝
    ② speechService.recognize() → 百度ASR → "今天天气怎么样"
    ③ llmService.chat(userId, text, null) → LLM回复文字
    ④ replyService.replyAfterVoiceInput() → 短→TTS文件，长→文字
```

---

## 四、Handler 责任链执行顺序

```
消息到达
    │
    ▼ @Order(1)  HelpHandler         "help"/"帮助" → 命令列表（瞬时，不调LLM）
    ▼ @Order(2)  VersionHandler      "version" → 版本号
    ▼ @Order(3)  StatusHandler       "status" → 运行状态
    ▼ @Order(5)  ImageMessageHandler  "[图片消息]" → 视觉模型+暂存+超时
    ▼ @Order(6)  VoiceMessageHandler  "[语音消息]" → ASR+LLM+语音回复
    ▼ @Order(10) TextHandler          所有非空文本 → LLM+图文合并
    ▼ @Order(99) DefaultHandler       永远true → 兜底
```

第一条 `matches()==true` 后 `return`，后面的不再执行。

---

## 五、LLM Function Calling 循环

```
TextHandler → LlmService.chat(userId, message, imageBytes)
    │
    for (round = 0; round < 5; round++):
    │   ├─ PromptBuilder.buildPrompt(工具列表+历史+用户消息)
    │   ├─ LlmClient.call(prompt, imageBytes)    ← 第1轮带图，后续不带
    │   ├─ ToolCallParser.parse(response)
    │   │   ├─ 是工具调用 → execute → 结果追加 → continue
    │   │   └─ 是文字回复 → return 回复
    │   └─ (循环继续)
    │
    └─ 5轮未结束 → 强制组织最终回复
```

---

## 六、异步消息处理

```
SDK回调线程(1个)              工作线程池(4-16个)
─────────────────             ──────────────────
收到msg1 → submit()→松开      线程1: dispatch(msg1)→LLM(3s)→reply
收到msg2 → submit()→松开      线程2: dispatch(msg2)→LLM(3s)→reply
收到msg3 → submit()→松开      线程3: dispatch(msg3)→LLM(3s)→reply

submit()耗时 < 0.1ms  vs  LLM耗时 2-5s

同用户消息通过 CompletableFuture 链保证串行执行。
```

---

## 七、配置说明

| 配置项 | 默认值 | 说明 |
|--------|--------|------|
| `ilink.poll-interval` | 1s | SDK心跳轮询间隔（降低消息延迟） |
| `ilink.read-timeout` | 45s | 长轮询超时（覆盖微信35s窗口） |
| `agent.image.wait` | 30s | 图片追问等待超时 |
| `agent.memory.ttl` | 2h | 对话记忆过期时间 |
| `agent.memory.max-users` | 1000 | 最大存储用户数 |
| `agent.message.max-pending` | 500 | 最大待处理消息数 |
| `agent.reply.voice.max-chars` | 120 | 语音回复最大字数 |
| `llm.text.model` | deepseek-chat | 文本模型 |
| `llm.vision.model` | deepseek-chat | 视觉模型（需支持image_url） |

敏感Key通过 `application-local.properties` 配置（已gitignore），不提交仓库。

---

## 八、扩展指南

**加新命令**（快速回复）：`handler/impl/` 下新建类，实现 `MessageHandler`，贴 `@Component` + `@Order`。

**加新工具**（LLM可调用）：`tool/impl/` 下新建类，实现 `Tool` 接口，贴 `@Component`。Spring自动注册到 `ToolRegistry`，LLM自动学会调用。

**换LLM模型**：改 `application-local.properties` 中 `llm.api.url` 和 `llm.model`，只要是OpenAI兼容协议即可。

**加新消息类型**：在 `MessageExtractor` 加提取方法，在 `AgentDispatcher` 加 displayText 生成，加对应的 Handler。
