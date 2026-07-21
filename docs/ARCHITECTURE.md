# 架构技术文档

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
│  agent/AgentDispatcher           │ ← 责任链遍历 Handler
│  agent/AgentContext              │ ← 消息上下文（内容+回复能力）
│  agent/extraction/MessageExtractor│ ← 提取文字/图片/语音
└──────────────┬───────────────────┘
               ▼
┌──────────────────────────────────┐
│         Handler 层                │
│  HelpHandler       @1  help       │
│  VersionHandler    @2  version    │
│  StatusHandler     @3  status     │
│  VoiceHandler      @8  语音       │
│  ChatHandler      @10  文字/图片   │
│  DefaultHandler   @99  兜底       │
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
│  tool/impl/  │ │  对话历史+暂存   │
│   15+ 个 Tool│ └────────────────┘
└──────┬───────┘
       ▼
┌──────────────┐
│  service/     │ ← 基础设施层
│  speech/{asr,tts,voice,baidu}
│  reply/       │
│  weather/     │
└──────────────┘
```

---

## 二、完整包结构与类职责

```
com.example.demo
├── DemoApplication.java                 Spring Boot 启动入口

├── agent/
│   ├── AgentContext.java                消息上下文（fromUserId + content + 图片/语音数据 + reply）
│   ├── AgentDispatcher.java             责任链调度
│   ├── config/
│   │   └── AgentSchedulingConfig.java   TaskScheduler 线程池配置
│   │
│   ├── extraction/
│   │   └── MessageExtractor.java        从 SDK 消息提取文字/下载图片/下载语音
│   │
│   ├── handler/
│   │   ├── MessageHandler.java          接口：matches(text) + handle(ctx)
│   │   └── impl/
│   │       ├── HelpHandler.java         @1  help → 命令列表
│   │       ├── VersionHandler.java      @2  version → 版本号
│   │       ├── StatusHandler.java       @3  status → 运行状态
│   │       ├── VoiceHandler.java        @8  [语音消息] → ASR + LLM + 语音回复
│   │       ├── ChatHandler.java         @10 文字/图片主入口 → LLM
│   │       └── DefaultHandler.java      @99 兜底
│   │
│   ├── llm/
│   │   ├── LlmClient.java               HTTP 通信：文本/多模态（文本用 DeepSeek，视觉用千问）
│   │   ├── LlmService.java              编排层：循环 Function Calling（≤5轮）
│   │   ├── PromptBuilder.java           提示词构造
│   │   └── ToolCallParser.java          解析工具调用 JSON
│   │
│   ├── tool/
│   │   ├── Tool.java                    工具接口（name/description/execute/supports/directReply）
│   │   ├── ToolRegistry.java            注册中心：收集/匹配/执行
│   │   └── impl/
│   │       ├── WeatherTool.java         天气查询
│   │       ├── DescribeImageTool.java   图片识别（取 ContextMemory 暂存图片）
│   │       ├── SpeechRecognitionTool.java 语音识别（取 ContextMemory 暂存语音）
│   │       ├── ToolListTool.java        列出可用工具
│   │       ├── VoiceListTool.java       列出可用音色
│   │       ├── VoiceSetTool.java        设置音色偏好
│   │       ├── VoiceReplyTool.java      标记语音回复
│   │       ├── VoiceRepeatTool.java     重复上次语音合成
│   │       ├── ToolMetaSupport.java     Tool 基类
│   │       └── VoiceToolSupport.java    语音 Tool 基类
│   │
│   └── memory/
│       ├── ContextMemory.java           对话历史（≤10轮, TTL 2h）+ 图片/语音暂存
│       └── VoiceReplyOptions.java       语音回复标记

├── service/                             基础设施层
│   ├── speech/
│   │   ├── asr/                          语音识别
│   │   │   ├── SpeechService.java        接口
│   │   │   └── BaiduSpeechService.java   百度 ASR（POST vop.baidu.com/server_api）
│   │   ├── tts/                          语音合成
│   │   │   ├── VoiceSynthesisService.java  接口
│   │   │   ├── BaiduVoiceSynthesisService.java  百度 TTS（POST tsn.baidu.com/text2audio）
│   │   │   ├── SynthesizedVoice.java     合成结果（bytes + fileName + encodeType）
│   │   │   ├── TtsOptions.java           TTS 参数（音色/语速/音调/音量）
│   │   │   ├── WeChatVoiceFormat.java    微信协议编码常量
│   │   │   └── Mp3AudioUtils.java        MP3 时长估算
│   │   ├── voice/                        音色管理
│   │   │   ├── VoiceProfile.java         音色配置
│   │   │   ├── VoiceCatalog.java         内置音色列表
│   │   │   ├── VoicePreferenceService.java  音色偏好 CRUD
│   │   │   ├── VoicePreferenceResolver.java 解析用户音色偏好
│   │   │   └── UserVoicePreferenceStore.java 音色偏好持久化
│   │   └── baidu/
│   │       └── BaiduAccessTokenProvider.java  token 管理（缓存 + 自动刷新）
│   │
│   ├── reply/
│   │   └── ReplyService.java            统一回复：短→TTS MP3，长→文字
│   │
│   └── weather/
│       └── WeatherService.java          心知天气：查询 + 缓存（10min）+ 超时控制

├── ilink/
│   ├── IlinkService.java                SDK 封装：登录、心跳(1s)、断线重连
│   └── MessageProcessingService.java    异步消息：Semaphore 限流 + 同用户串行

├── controller/
│   └── QrController.java                /qr 扫码登录页面

└── shell/
    └── CliShell.java                    IDE 命令行
```

---

## 三、消息处理全流程

### 3.1 文字消息 "北京天气怎么样"

```
微信服务器 → SDK 回调 → IlinkService.onMessage()
    ↓
MessageProcessingService.submit() ← SDK 线程立刻释放
    ↓ (工作线程)
AgentDispatcher.dispatch()
    ├─ MessageExtractor: text="北京天气怎么样", imageBytes=null, voiceInfo=null
    ├─ AgentContext(fromUser, "北京天气怎么样", client, null, null)
    └─ 遍历 Handler → ChatHandler @10 matches
        ↓
ChatHandler:
  VoiceReplyIntentDetector.parse() → 无语音意图
  takePendingImage() → null
  llmService.chat(userId, "北京天气怎么样", null)
    ↓
LlmService 循环:
  第1轮: PromptBuilder → LlmClient → {"tool":"weather","input":"北京"}
         ToolRegistry.execute("weather","北京") → 心知天气 → "北京 晴 30°C"
  第2轮: PromptBuilder(含结果) → LlmClient → "北京今天晴朗，气温30°C"
         contextMemory.append() 存入历史
    ↓
replyService.replyPreferringVoice(ctx, reply, false) → ctx.reply() 文字
```

### 3.2 图片消息

```
微信用户发图
    ↓
AgentDispatcher: displayText = "[图片消息]"
    ↓
ChatHandler @10:
  ① 秒回 "图片已收到，正在分析，请稍候"
  ② llmClient.call("描述图片", imageBytes) → 视觉模型
  ③ contextMemory.savePendingImage(visualDesc) 暂存
  ④ 启动 30s 超时 → 超时时自动发送描述
  ⑤ 回复 "图片分析完成，可追问"

用户发文字追问 "总额多少？"
    ↓
ChatHandler:
  cancelAllTimeouts() → 取消超时
  takePendingImage() → visualDesc = "收据，苹果5元..."
  拼 prompt: "视觉描述：收据...\n用户问：总额多少？"
  llmService.chat(userId, fullPrompt, null) → 纯文字 LLM（不传图）
```

### 3.3 语音消息

```
微信用户发语音
    ↓
AgentDispatcher: displayText = "[语音消息]"
    ↓
VoiceHandler @8:
  ① encodeType 检测 → SILK(1) 拒绝
  ② speechService.recognize() → 百度 ASR → "今天天气怎么样"
  ③ llmService.chat() → LLM → "北京晴 30°C"
  ④ replyService.replyAfterVoiceInput() → 短→TTS MP3 sendFile
```

---

## 四、Tool 接口

```java
public interface Tool {
    String name();                           // LLM 调用名
    String description();                    // 供 LLM 判断

    String execute(String input);            // 无会话上下文
    default String execute(String userId, String input) { return execute(input); }

    default boolean directReply() { return false; }    // 结果直接回复
    default boolean supports(String userMessage) { return true; }
    default boolean supports(String userId, String userMessage) { return supports(userMessage); }
}
```

现有 Tool 清单：

| Tool | 功能 | directReply |
|------|------|:--:|
| `weather` | 天气查询 | ✅ |
| `describe_image` | 图片识别 | - |
| `speech_recognition` | 语音转文字 | - |
| `tool_list` | 列出工具 | - |
| `voice_list` | 列出音色 | - |
| `voice_set` | 设置音色 | - |
| `voice_reply` | 标记语音回复 | - |
| `voice_repeat` | 重新合成 | - |

---

## 五、异步消息处理

```
SDK 线程(1个)               工作线程池(4-16个)
─────────────────           ──────────────────
msgA → submit() → 松开      线程1: dispatch(msgA) → LLM(3s)
msgB → submit() → 松开      线程2: dispatch(msgB) → LLM(3s)
msgC → submit() → 松开

submit() 耗时 < 0.1ms；LLM 耗时 2-5s

Semaphore(500) 控制总量：超出拒绝并回复"系统繁忙"
CompletableFuture 链保证同用户串行，不同用户并发
```

---

## 六、语音链路详解

### 6.1 语音识别（ASR）

```
语音文件 (AMR/PCM) → BaiduSpeechService
    POST https://vop.baidu.com/server_api
    body: {"format":"amr","rate":8000,"speech":"base64...","token":"24.xxx"}
    → {"err_no":0,"result":["今天","天气","怎么样"]}
```

### 6.2 语音合成（TTS）

```
文字 → BaiduVoiceSynthesisService
    POST https://tsn.baidu.com/text2audio
    body: tex=文字&aue=3&per=5003&tok=24.xxx...
    → byte[] MP3 二进制
    → client.sendFile(userId, mp3, "reply.mp3", "语音回复")
```

### 6.3 音色偏好

```
用户 "用女声告诉我" → LLM 调用 voice_set Tool
    → VoicePreferenceService 存入偏好
下次回复时 → VoicePreferenceResolver 读取偏好 → TtsOptions 带音色参数 → TTS
```

---

## 七、配置项

| 配置项 | 默认值 | 说明 |
|--------|--------|------|
| `ilink.poll-interval` | 1s | SDK 心跳轮询间隔 |
| `ilink.read-timeout` | 45s | 长轮询超时 |
| `agent.image.wait` | 30s | 图片追问超时 |
| `agent.memory.ttl` | 2h | 对话记忆过期 |
| `agent.memory.max-users` | 1000 | 最大用户数 |
| `agent.message.max-pending` | 500 | 最大待处理消息 |
| `agent.reply.voice.max-chars` | 500 | 语音回复最大字数 |
| `baidu.tts.per` | 5003 | TTS 发音人 |
| `llm.text.model` | deepseek-chat | 文本模型 |
| `llm.vision.model` | qwen3.7-plus | 视觉模型 |
