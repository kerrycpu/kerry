# 面试拷打记录

---

## 1. 换音色功能是怎么做的？

**链路**：

```
用户 "用女声告诉我北京天气"
    ↓
ChatHandler → llmService.chat(userId, userMessage, promptContent)
    ↓
LLM 调 weather Tool → "北京 晴 30°C"
LLM 调 voice(action=reply, profile=女声) → ContextMemory 标记 TTS + 临时音色
    ↓
VoiceTool repeat → MemoryService.getLastAssistantReply() 读上一轮回复
    ↓
ChatHandler → replyService.replyPreferringVoice(ctx, reply, true, Optional.of(女声))
    ↓
BaiduVoiceSynthesisService → MP3 → client.sendFile()
```

**涉及的类**：`VoiceTool` → `VoicePreferenceService` → `ReplyService` → `BaiduVoiceSynthesisService`

**快捷命令**：`voice 女声` 走 `VoiceHandler`，不经 LLM。

---

## 2. 怎么调用工具的？

```
ChatHandler → LlmService.chat(userId, userMessage, promptContent)
    ↓
ToolRegistry.buildOpenAiTools(userId, userMessage)
    — speech_recognition 仅有暂存语音时暴露，其余 Tool 始终暴露
    ↓
LlmClient.call(prompt, tools) → LlmResponse.toolCalls
    ↓
ToolRegistry.execute(toolName, userId, arguments)
```

LLM 返回 `choices[0].message.tool_calls`，由 `LlmClient` 解析为 `LlmResponse.ToolCall`。

---

## 3. TTS 传了什么参数？

见 `BaiduVoiceSynthesisService`：`tex`、`tok`、`aue=3`(MP3)、`per`(发音人)、`spd`/`pit`/`vol`。

---

## 4. 语音格式怎么判断？

`AgentContext` 保存 `voiceEncodeType`（0=AMR, 1=SILK, 2=PCM）和 `voiceSampleRate`。
`ChatHandler` 暂存到 `PendingVoiceStore`，`SpeechRecognitionTool` 调用 ASR 时使用真实参数。

---

## 5. bot 怎么输出 MP3？

**语音输入**：ChatHandler 暂存语音 → LLM 调 `speech_recognition` → ASR → LLM 回答 → `ReplyService` TTS → `sendFile`。

**文字 + TTS 意图**：LLM 调 `voice(action=reply)` → `VoiceReplyOptions` → `replyPreferringVoice(preferVoice=true)`。

iLink 不支持 bot 主动发语音条，MP3 文件卡片是绕道方案。

---

## 6. 完整链路

`IlinkService` → `MessageProcessingService`（异步+串行）→ `AgentDispatcher` → `ChatHandler` → `LlmService` → `ReplyService`

---

## 7. 同用户串行怎么保证？

`ConcurrentHashMap<userId, CompletableFuture>` 链式编排，见 `MessageProcessingService`。

---

## 8. LLM 最多几轮？工具结果怎么回传？

最多 5 轮。工具结果通过 `PromptBuilder.ToolResult` 拼入下一轮 prompt。

---

## 9. 工具描述怎么传给 LLM？

标准 OpenAI Function Calling：工具定义在请求体 `tools` 数组，不在 system prompt 里。

---

## 10. tool_calls 返回后怎么执行？

`LlmClient` 解析 → `ToolRegistry.execute(toolName, userId, arguments)` → `tool.execute(userId, input)` → 字符串结果回 LLM。

---

## 11. 记忆怎么分层？

| 类型 | 存储 | 门面 | 写入 | 读取 |
|------|------|------|------|------|
| 短期对话 | Redis | `MemoryService` | `LlmService.append` | `PromptBuilder.buildHistory` |
| 长期事实 | PostgreSQL pgvector | `MemoryService` | 用户说「记住」→ `LongTermMemoryExtractor` 异步 LLM 提取 → `remember` | `PromptBuilder.buildLongTermContext`（语义 recall） |
| RAG 知识库 | PostgreSQL `knowledge_chunks` | `KnowledgeBaseService` | 桌面/API 上传文档；ProvICH 名录批量导入 | `PromptBuilder` / `MemoryService.buildKnowledgeContext` |
| 文化关系图 | PostgreSQL `culture_nodes/edges` | `CultureGraphService` | 预置带出处的边，运行时不让 LLM 直接写边 | 桌面视野 API + Culture `GRAPH_LOOKUP` |
| 媒体暂存 | 进程内 | `ContextMemory` | Handler/Tool | Tool 消费 |
| Agent Trace | H2 | `TraceStore` | `AgentTraceRecorder` | 运维查询 |

**voice repeat**：`VoiceTool` 通过 `MemoryService.getLastAssistantReply()` 读上一轮 assistant 回复。

---

## 12. 出行规划（Travel Capability）怎么做的？

**默认路径**：`AgentDispatcher` 命中 Travel 后走 `TravelCapabilityExecutor`。Agent 按本轮意图选能力（车票/天气/攻略等），**不是**固定步骤表，也**不是** Workflow。

**旧回退**：`agent.travel.capability-path=false` 时才走 `SkillExecutor` + `TravelSkill`（槽位 → 确认 → 分步 → LLM 中控）。不要把这条叫做 Workflow。

**与滴滴的区别**：打车是 **Workflow**（`DidiSkillExecutor` 状态机）；出行咨询是 **Capability**。

**链路（默认 Capability）**：

```
用户 "帮我规划去黔东南"
    ↓
TravelCapabilityExecutor 规划本轮能力
    ↓
TrainStationResolver: 黔东南 → 凯里南
train_ticket / weather / web_search / amap（按规划调用，可只有一张票）
    ↓
汇总回复；失败说清原因
```

**关键类**：`TravelCapabilityExecutor`、`TrainStationResolver`、`WeatherCityResolver`。回退路径才是 `SkillExecutor`、`TravelSkill`。

---

## 13. 火车票怎么查的？为什么不用 MCP？

**当前实现**：`TrainTicketTool` → `Train12306DirectService` → 直连 12306 官方 HTTP（`queryG` 等）。

```
StationRegistry  加载 station_name.js，站名 → telecode
Train12306ApiClient  init cookie + 查询余票
TrainTicketParser  解析 pipe 分隔行
```

**弃用 MCP 原因**：原 12306 MCP 调用的 `/otn/leftTicket/query` 返回 404，`queryG` 可用。

**Travel Capability 站名映射**：用户说「黔东南」时，`TrainStationResolver` 在查票前映射为「凯里南」，避免 `未找到对应车站` 并减少反问用户。

配置：`train.enabled`、`train.http.connect-timeout`、`train.http.read-timeout`、`train.station-js-url`。

---

## 14. 非遗目录数据从哪来？

**两条路径，不要混成一张表。**

**Culture Agent LOOKUP**（聊天讲解）：

```
findByNameOrAlias → HeritageCatalogService（heritage-seed.json，含讲解长文/封面）
    ↓ 未命中
MemoryService / KnowledgeBaseService.retrieve（全局 RAG，含 ProvICH 分块）
    ↓ 仍无
来源核验 Skill / web_search（可关）
```

**桌面「文化 → 非遗目录」**：不把种子 JSON 当主数据。`HeritageController` 注入 `HeritageCatalogQueries`，`@Primary` 实现是 `HeritageRagCatalogService`：

- 无关键词：SQL 分页列出 `doc_id` 为 `heritage-provich-2005-2024-projects` / `...-inheritors` 的 `knowledge_chunks`
- 有关键词：embedding 相似度（失败则正文 ILIKE）
- 库空或 PG 不可用：回退种子 JSON（苏绣 / 京剧脸谱 / 剪纸）

导入：桌面 HTTP（multipart ≥ 32MB）或 `claw-app` 的 `HeritageImportCli`（仓库根跑，参数为 xls）。当前库约 2.0 万项目 + 2.2 万传承人。分块没有种子里的讲解长文，详情只还原类别、地区、批次、DOI。

---

## 15. 文化关系图怎么做的？和名录什么关系？

图是文明圈/文化区之间的**影响/传播边**，不是非遗项目点。数据在 PostgreSQL `culture_nodes` / `culture_edges`，边必须带出处；名录（种子 + ProvICH RAG）**不写入**边表。

```
桌面「文化」默认标签 → CultureGraphView（React Flow）
    → adapter 只读视野 API → CultureGraphService

Agent 问「传到 / 源于 / 影响」→ CultureCapabilityExecutor.GRAPH_LOOKUP
    → 只读已入库边；图里没有的关系不得写成已入库事实
```

侧栏只有一项「文化」：关系图默认，非遗目录为子页。「查看相关非遗」切到目录并带过滤，失败则空列表，不编项目。设计见 `docs/design/culture-knowledge-graph-design.md`。
