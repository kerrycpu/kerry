# 306-token — 微信 AI 机器人

基于 Spring Boot 的微信 Clawbot 机器人，通过 iLink SDK 接入微信，LLM 自主调用工具回复。支持文本对话、图片理解、语音识别与合成、天气查询、短期/长期记忆。

**技术栈**：Spring Boot 4.1 / Java 21 / iLink SDK / Qwen3.7-Plus + DeepSeek / Redis（短期记忆）/ PostgreSQL+pgvector（长期记忆，可选）/ H2（Trace）/ 百度 ASR+TTS

---

## 快速开始

### 环境要求

- JDK 21+
- Maven 3.8+
- Redis（短期对话记忆，默认 `localhost:6379`）
- 微信 Clawbot 插件 + iLink SDK 2.3.3
- PostgreSQL + pgvector（长期记忆，可选，需 `agent.memory.long-term.enabled=true`）

### 1. 配置 API Key

复制 `.env.example` 为 `.env`，填入真实 Key：

```properties
# 文本模型（DeepSeek）
llm.text.api.key=sk-xxx

# 视觉模型（千问，需支持 image_url）
llm.vision.api.key=sk-xxx
llm.vision.api.url=https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions
llm.vision.model=qwen3.7-plus

# 百度语音（ASR + TTS）
baidu.speech.api.key=xxx
baidu.speech.secret.key=xxx

# 心知天气
seniverse.weather.api.key=xxx

# 长期记忆 Embedding（启用长期记忆时需配置）
# EMBEDDING_API_KEY=sk-xxx
```

也可以在 `claw-app/src/main/resources/application-local.properties` 中直接配置（该文件已 gitignore）。

### 2. 启动

本仓库为 **Maven 5 模块**（`claw-infra` / `claw-agent` / `claw-domain` / `claw-adapter` / `claw-app`），在**仓库根**执行：

```bash
# 推荐：开发运行（工作目录=仓库根，保证 ./data 路径正确）
mvn -pl claw-app -am spring-boot:run

# 或打包后运行
mvn -pl claw-app -am package -DskipTests
java -jar claw-app/target/claw-app-0.0.1-SNAPSHOT.jar --spring.profiles.active=local
```

详设见 [docs/架构规范.md](docs/架构规范.md)「一点五、Maven 模块」与 [docs/design/multi-module-architecture-design.md](docs/design/multi-module-architecture-design.md)。

### 3. 扫码登录

浏览器打开 `http://localhost:8080/qr`，扫码登录。bot 上线后，微信用户即可发消息对话。

### 4. CLI 命令

```bash
> help       # 命令列表
> version    # 版本号
> status     # 运行状态
> weather 北京  # 查天气
> testilink  # 手动登录
> exit       # 退出
```

---

## 基本架构

```
用户发消息 → iLink SDK 回调 → 异步线程池 → Agent 责任链 → Handler 匹配
    ├─ 图片 → 视觉模型描述 → 存 ContextMemory（暂存）→ 等文字追问
    ├─ 语音 → 百度 ASR → 文字 → LLM
    └─ 文字 → LLM Function Calling → 调 Tool → 组织回复
        Prompt ← MemoryService（长期 recall + 短期历史）
        回复后 → MemoryService.append（Redis 短期）
        用户说「记住」→ 异步 LLM 提取 → MemoryService.remember（PG pgvector）
        回复 → ReplyService（短文字→TTS MP3，长文字→纯文本）
```

### 核心分层

| 层 | Maven / 包 | 职责 |
|------|------|------|
| 接入 | `claw-adapter`：`ilink/`、`desktop/` | SDK / 桌面 HTTP、消息缓冲 |
| 调度 | `claw-agent`：`agent/` | 消息提取、责任链分发 |
| 业务域 | `claw-domain`：`agent/skill/*`（过渡） | Travel/Culture Capability；滴滴/麦当劳 Workflow |
| 处理 | `claw-agent`：`agent/handler/impl/` | 各类型消息 Handler |
| LLM | `claw-agent`：`agent/llm/` | HTTP 通信、Function Calling、提示词 |
| 工具 | `claw-agent` + 域 Tool | LLM 可调用的工具 |
| 记忆 | `claw-agent`：`agent/memory/` | MemoryService、ContextMemory、TraceStore |
| 基础设施 | `claw-infra`：`service/` | 天气、ASR、TTS、回复、MCP |
| 组装 | `claw-app` | 启动类、配置、CLI |

### Handler 顺序

```
@1  HelpHandler       "help"
@2  VersionHandler    "version"
@3  StatusHandler     "status"
@8  VoiceHandler      "[语音消息]"
@10 ChatHandler       文字 + "[图片消息]"
@99 DefaultHandler    兜底
```

### LLM 调用链

```
ChatHandler → LlmService（循环 ≤5 轮）
  → PromptBuilder（长期记忆 + 短期历史 + 工具列表 + 消息）
  → LlmClient（HTTP POST，文本走 DeepSeek，视觉走千问）
  → ToolRegistry.execute → LLM 要工具则执行，否则返回文字
  → MemoryService.append 写入短期历史（Redis）
```

---

## 扩展

- **新命令**：`handler/impl/` 下实现 `MessageHandler`，贴 `@Component` + `@Order`
- **新工具**：`tool/impl/` 下实现 `Tool`，贴 `@Component`
- **换模型**：改 `application-local.properties` 中的 API 地址和模型名

---

## 详细文档

架构细节、完整类职责、消息流程、语音链路由浅入深见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。
