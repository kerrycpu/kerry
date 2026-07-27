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
| 媒体暂存 | 进程内 | `ContextMemory` | Handler/Tool | Tool 消费 |
| Agent Trace | H2 | `TraceStore` | `AgentTraceRecorder` | 运维查询 |

**voice repeat**：`VoiceTool` 通过 `MemoryService.getLastAssistantReply()` 读上一轮 assistant 回复。
