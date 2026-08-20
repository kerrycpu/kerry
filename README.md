# 306-token — 微信 + 桌面 AI 助手

基于 Spring Boot 的微信 Clawbot 机器人，通过 iLink SDK 接入微信，同一套后端也驱动 Tauri 桌面端。LLM 自主调用工具回复。支持文本/图片/语音、出行与生活服务、非遗文化（省级名录向量检索 + 关系图谱）、短期/长期记忆与 RAG 知识库。

**技术栈**：Spring Boot 4.1 / Java 21 / Maven 5 模块 / iLink SDK / Qwen3.7-Plus + DeepSeek / Redis（短期记忆）/ PostgreSQL+pgvector（长期记忆与 RAG）/ H2（Trace）/ 百度 ASR+TTS / Tauri + React 桌面端 / Ollama（本地 Embedding，可选）

---

## 快速开始

### 环境要求

- JDK 21+
- Maven 3.8+
- Redis（短期对话记忆，默认 `localhost:6379`）
- 微信 Clawbot 插件 + iLink SDK 2.3.3
- PostgreSQL + pgvector（长期记忆与 RAG；`agent.memory.long-term.enabled=true`，`agent.rag.enabled=true`）
- Ollama + `nomic-embed-text`（本地 Embedding；也可用 OpenAI 兼容接口）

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
用户发消息 → iLink SDK 或桌面 NDJSON → 异步线程池 → Agent 责任链 → Handler 匹配
    ├─ 图片 → 视觉模型描述 → 存 ContextMemory（暂存）→ 等文字追问
    ├─ 语音 → 百度 ASR → 文字 → LLM
    └─ 文字 → 路由：Travel/Culture/滴滴/麦当劳/简历 或 ChatHandler
        Chat：LLM Function Calling → 调 Tool → 组织回复
        Culture：种子目录精确命中 → RAG 检索 → 可选来源核验；关系问题走 GRAPH_LOOKUP
        Prompt ← MemoryService（长期 recall + 短期历史 + 知识库 RAG）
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

## 桌面端

`desktop-app/`（不进 Maven）：Tauri 三窗口（悬浮球 / 快捷聊天 / 主界面）。主界面侧栏：聊天、仪表盘、调用日志、记忆空间、**文化**（关系图 + 非遗目录）、能力总览、设置。

启动：`cd desktop-app && npm run tauri:dev:home`。须先绑定微信，见 [desktop-app/README.md](desktop-app/README.md)。

**非遗目录**：列表/搜索走 PostgreSQL `knowledge_chunks`（ProvICH 省级项目 + 传承人，约 4.2 万条）。有关键词时向量检索，浏览走 SQL 分页；库空则回退 classpath `heritage-seed.json`（3 条讲解种子）。Culture Agent 精确查找仍先种子再 RAG。图谱与名录分离，见 [docs/design/culture-knowledge-graph-design.md](docs/design/culture-knowledge-graph-design.md)。批量导入可用 `claw-app` 的 `HeritageImportCli`（仓库根运行，参数为 xls 路径）；HTTP 导入需 `spring.servlet.multipart.max-file-size` ≥ 32MB。

---

## 扩展

- **新命令**：`handler/impl/` 下实现 `MessageHandler`，贴 `@Component` + `@Order`
- **新工具**：`tool/impl/` 下实现 `Tool`，贴 `@Component`
- **新 Capability**（Travel/Culture 一类可组合能力）：`claw-domain` Executor + Contributor，不要做成步骤表
- **新 Workflow**（滴滴/麦当劳/简历一类强约束流程）：`claw-domain` 状态机；不要实现 `Skill` 接口
- **换模型**：改 `application-local.properties` 中的 API 地址和模型名

---

## 详细文档

| 文档 | 内容 |
|------|------|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 分层、消息流程、Tool 清单 |
| [docs/架构规范.md](docs/架构规范.md) | 模块边界、包放置、新增功能指南 |
| [docs/INTERVIEW_QA.md](docs/INTERVIEW_QA.md) | 语音 / TTS / Function Calling / Travel Capability / 非遗 |
| [docs/MEMORY_DESIGN.md](docs/MEMORY_DESIGN.md) | 记忆分层；文首标明已落地 vs 规划 |
| [docs/PPT-汇报内容.md](docs/PPT-汇报内容.md) | 功能向汇报提纲 |
| [docs/design/culture-knowledge-graph-design.md](docs/design/culture-knowledge-graph-design.md) | 文化关系图 |
| [docs/superpowers/specs/2026-08-06-heritage-rag-ingestion-design.md](docs/superpowers/specs/2026-08-06-heritage-rag-ingestion-design.md) | 省级名录 RAG 与桌面目录 |
