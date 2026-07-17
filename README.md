# 306-token — 微信 AI 机器人

## 一、项目概述

基于 Spring Boot 的微信机器人，通过 iLink SDK 接入微信，用户发消息后由 LLM（大模型）分析意图、调用工具、组织回复。支持文本对话、图片识别、天气查询、上下文记忆。

**技术栈**：Spring Boot 4.1 / Java 21 / iLink SDK / 通义千问 Qwen3.7-Plus / wttr.in 天气 API

---

## 二、分层架构

```
┌─────────────────────────────────────────────┐
│                 接入层                        │
│  shell/CliShell        ilink/IlinkService    │
│  (IDE 命令行)           (微信消息收发)         │
└──────────────────┬──────────────────────────┘
                   ↓
┌─────────────────────────────────────────────┐
│               Agent 调度层                    │
│  AgentDispatcher — 统一消息分发               │
└──────────────────┬──────────────────────────┘
                   ↓
┌─────────────────────────────────────────────┐
│               Handler 层                     │
│  HelpHandler / VersionHandler / StatusHandler │
│  WeatherHandler / LlmHandler / DefaultHandler │
└──────────────────┬──────────────────────────┘
                   ↓
┌─────────────────────────────────────────────┐
│               LLM 编排层                      │
│  LlmService(编排) / PromptBuilder(提示词)     │
│  LlmClient(HTTP通信) / ToolCallParser(解析)   │
└──────┬──────────────────┬───────────────────┘
       ↓                  ↓
┌──────────────┐  ┌──────────────────────────┐
│  Tool 工具层  │  │  Memory 记忆层            │
│  ToolRegistry │  │  ContextMemory           │
│  WeatherTool  │  │  (按用户存对话历史)        │
└──────┬───────┘  └──────────────────────────┘
       ↓
┌──────────────┐
│  外部服务层   │
│  WeatherService(wttr.in)                    │
│  LlmClient → 通义千问 API                   │
└─────────────────────────────────────────────┘
```

---

## 三、包结构

```
com.example.demo
├── DemoApplication.java              ← Spring Boot 启动入口

├── shell/
│   └── CliShell.java                 ← IDE 命令行交互

├── ilink/
│   └── IlinkService.java             ← iLink SDK 封装、登录、收发消息

├── agent/
│   ├── AgentContext.java             ← 消息上下文（发送人、内容、图片、回复）
│   ├── AgentDispatcher.java          ← 消息调度（遍历 handler、下载图片）
│   │
│   ├── handler/
│   │   ├── MessageHandler.java        ← Handler 接口（matches + handle）
│   │   └── impl/
│   │       ├── HelpHandler.java       @1  "help"      → 命令列表
│   │       ├── VersionHandler.java    @2  "version"   → 版本号
│   │       ├── StatusHandler.java     @3  "status"    → 运行状态
│   │       ├── WeatherHandler.java    @4  "天气 北京"  → 查天气
│   │       ├── LlmHandler.java        @10 兜底        → 交给 LLM
│   │       └── DefaultHandler.java    @99 安全网      → 回显原话
│   │
│   ├── tool/
│   │   ├── Tool.java                  ← 工具接口（name + description + execute）
│   │   └── impl/
│   │       ├── ToolRegistry.java      ← 工具注册中心
│   │       └── WeatherTool.java       ← 天气查询工具
│   │
│   ├── llm/
│   │   ├── LlmClient.java             ← HTTP 通信（纯文本 + 多模态图片）
│   │   ├── LlmService.java            ← 编排层（循环 Tool Calling）
│   │   ├── PromptBuilder.java         ← 提示词构造（工具列表 + 历史 + 意图）
│   │   └── ToolCallParser.java        ← 解析 LLM 返回的 JSON 工具调用
│   │
│   └── memory/
│       └── ContextMemory.java         ← 对话记忆（按 userId，最多 10 轮）

└── weather/
    └── WeatherService.java            ← wttr.in 天气 API 调用
```

---

## 四、消息处理流程

### 4.1 微信消息 → 回复（文本）

```
微信用户 "北京今天天气怎么样"
    ↓
iLink SDK 推送 → IlinkService.onMessage()
    ↓
AgentDispatcher.dispatch(msg, client)
    │
    ├─ extractText() → "北京今天天气怎么样"
    ├─ extractImage() → null
    │
    ├─ AgentContext(fromUser, "北京今天天气怎么样", client, null)
    │
    └─ 遍历 handlers:
        HelpHandler    → false
        VersionHandler → false
        StatusHandler  → false
        WeatherHandler → false (匹配不到 "天气 xxx" 格式)
        LlmHandler     → true !
            ↓
        LlmService.chat(userId, "北京今天天气怎么样", null)
            │
            ├─ 第1轮:
            │   PromptBuilder → 拼提示词（工具列表 + 历史 + 用户消息）
            │   LlmClient.call(prompt) → HTTP POST 千问 API
            │   ToolCallParser → {"tool":"weather","input":"北京"}
            │   ToolRegistry.execute("weather","北京") → WeatherTool → WeatherService
            │   结果: "北京 晴 30°C..."
            │
            ├─ 第2轮:
            │   PromptBuilder → 拼提示词（工具结果 + 要求组织语言）
            │   LlmClient.call(prompt)
            │   LLM 返回: "北京今天晴朗，气温30°C..."
            │
            └─ ContextMemory.append() → 存储对话
            ↓
        ctx.reply("北京今天晴朗，气温30°C...")
            ↓
        client.sendText(fromUser, text) → 微信服务器 → 用户收到
```

### 4.2 微信消息 → 回复（图片）

```
微信用户发图片
    ↓
AgentDispatcher
    ├─ extractText() → null
    ├─ extractImage() → client.downloadImageFromMessageItem() → byte[]
    ├─ displayText = "[图片消息]"
    └─ AgentContext(fromUser, "[图片消息]", client, byte[])
    ↓
LlmHandler → LlmService.chat(userId, "[图片消息]", byte[])
    ↓
LlmClient → 多模态请求体:
    {"messages":[{"role":"user","content":[
        {"type":"text","text":"[图片消息]"},
        {"type":"image_url","image_url":{"url":"data:image/jpeg;base64,..."}}
    ]}]}
    ↓
千问 Qwen3.7-Plus 识别图片 → 返回描述
    ↓
用户收到图文描述回复
```

### 4.3 纯文本快速命令

```
用户 "help"
    ↓
AgentDispatcher → HelpHandler.matches("help") → true
    ↓
直接返回命令列表，不走 LLM（省 token）
```

---

## 五、核心设计模式

### 5.1 Handler 责任链

- 所有 Handler 实现 `MessageHandler` 接口
- `@Order` 控制执行顺序（数字小的先匹配）
- `AgentDispatcher` 遍历找到第一个 `matches()` 返回 true 的就执行，后面跳过

### 5.2 LLM Function Calling（循环模式）

```
for (round = 0; round < 5; round++) {
    拼 prompt → 调 LLM → 解析响应
    ├─ 是工具调用 → 执行工具 → 记录结果 → 继续循环
    └─ 是文字回复 → 返回给用户
}
```
一次最多调 5 轮，防止无限循环。

### 5.3 Tool 插件机制

- 实现 `Tool` 接口（`name()` + `description()` + `execute()`）
- 贴 `@Component`，Spring 自动注册到 `ToolRegistry`
- 加新能力只需加一个 Tool 类，无需改任何现有代码

### 5.4 多模态支持

- `LlmClient.call(prompt)` — 纯文本请求
- `LlmClient.call(prompt, imageBytes)` — 图片请求（自动转 base64、换请求体格式）
- 第一轮发图片，后续轮次只发文字（LLM 已经看过图）

---

## 六、配置说明

### application.properties（提交到 git）

```properties
spring.application.name=demo
spring.profiles.active=local

llm.api.key=${LLM_API_KEY:}                              # 从环境变量读
llm.api.url=https://api.deepseek.com/chat/completions     # 默认值
llm.model=deepseek-chat                                    # 默认值
```

### application-local.properties（不提交，开发者本地配置）

```properties
llm.api.key=sk-xxx                                        # 真实 key
llm.api.url=https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions
llm.model=qwen3.7-plus
```

### 安全措施

- `application-local.properties` 已加入 `.gitignore`
- `application.properties` 只存占位符 `${LLM_API_KEY:}`
- `.env` 和 `.env.example` 用于环境变量参考

---

## 七、关键 API 依赖

| 服务 | 端点 | 用途 |
|------|------|------|
| 通义千问 | `dashscope.aliyuncs.com/compatible-mode/v1/chat/completions` | LLM 对话 + 图片识别 |
| wttr.in | `wttr.in/{city}?format=j1` | 免费天气查询 |
| iLink SDK | 本地依赖 | 微信消息收发 |

---

## 八、扩展指南

### 加一个新命令（快速回复）

在 `agent/handler/impl/` 新建类，实现 `MessageHandler`，贴 `@Component` + `@Order`。

### 加一个新工具（LLM 可调用）

在 `agent/tool/impl/` 新建类，实现 `Tool` 接口，贴 `@Component`。

### 换 LLM 模型

改 `application-local.properties` 中的 `llm.api.url` 和 `llm.model`。只要是 OpenAI 兼容协议，代码零改动。

### 接入 OCR

新建 `agent/ocr/OcrService`，在 `LlmHandler` 中检测到图片先调 OCR 转文字，再交给 LLM。
