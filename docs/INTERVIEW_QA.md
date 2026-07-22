# 面试拷打记录

---

## 1. 换音色功能是怎么做的？

**链路**：

```
用户 "用女声告诉我北京天气"
    ↓
ChatHandler → VoiceReplyIntentDetector 剥离 "用女声" → 纯问题 "北京天气"
    ↓
LLM 处理 → 调 weather Tool → "北京晴 30°C"
    ↓
LLM 同时调 voice_set Tool → VoicePreferenceService 存音色偏好（per=5004）
    ↓
LLM 调 voice_reply Tool → 标记 "这条回复需要语音"
    ↓
ChatHandler → replyService.replyPreferringVoice(ctx, reply, true,
          Optional.of(VoiceProfile.forPer("5004")))
    ↓
VoicePreferenceResolver 读用户偏好 → 拿到 VoiceProfile（女声参数）
    ↓
BaiduVoiceSynthesisService.synthesize(text, TtsOptions(per=5004))
    ↓
POST tsn.baidu.com/text2audio → byte[] MP3
    ↓
client.sendFile(userId, mp3, "reply.mp3", "语音回复") → 用户听到女声
```

**涉及的类**：`VoiceHandler` → `VoiceSetTool` → `VoicePreferenceService` → `VoicePreferenceResolver` → `BaiduVoiceSynthesisService`

---

## 2. 怎么调用工具的？返回什么类型？格式是什么？

**调用流程**：

```
ChatHandler → LlmService.chat(userId, message, imageBytes)
    ↓
PromptBuilder 拼系统指令（不含工具描述，工具描述在 API 请求体里）
    ↓
ToolRegistry.buildOpenAiTools(userId, userMessage) 构建标准格式工具列表
    ↓
LlmClient.call(prompt, imageBytes, tools)
    ↓ 请求体包含:
{
  "model": "deepseek-chat",
  "messages": [{"role":"user","content":"你是柯政...用户消息：北京天气"}],
  "tools": [
    {
      "type": "function",
      "function": {
        "name": "weather",
        "description": "查询指定城市的天气，输入城市名...",
        "parameters": {
          "type": "object",
          "properties": {"city": {"type":"string","description":"城市名称"}},
          "required": ["city"]
        }
      }
    }
  ]
}
    ↓
LLM 返回:
{
  "choices": [{
    "message": {
      "role": "assistant",
      "content": null,
      "tool_calls": [{
        "id": "call_xxx",
        "type": "function",
        "function": {"name": "weather", "arguments": "{\"city\":\"北京\"}"}
      }]
    }
  }]
}
    ↓
LlmClient 解析为 LlmResponse:
  - content = null
  - toolCalls = [{id:"call_xxx", name:"weather", arguments:'{"city":"北京"}'}]
    ↓
ToolRegistry.execute("weather", userId, '{"city":"北京"}')
    ↓
WeatherTool.execute("北京") → WeatherService → "北京 晴 30°C"
```

**返回类型**：`LlmResponse` —— 两个字段互斥：
- `content`：文字回复（LLM 觉得不需要调工具时）
- `toolCalls`：工具调用列表（LLM 要调工具时），每个 ToolCall 含 `id`、`name`、`arguments`（JSON 字符串）

---

## 3. TTS 传了什么参数？

```java
// BaiduVoiceSynthesisService.synthesize(text, TtsOptions)
POST https://tsn.baidu.com/text2audio
Content-Type: application/x-www-form-urlencoded

tex=北京今天晴朗气温30°C     // 待合成文字
&tok=24.xxx...                 // access_token（BaBaAccessTokenProvider 获取）
&cuid=wechat-bot               // 客户端标识
&ctp=1                         // 客户端类型
&lan=zh                        // 语言：中文
&aue=3                         // 输出格式：3=MP3
&per=5003                      // 发音人：5003=度逍遥(男), 5004=度丫丫(女)
&spd=5                         // 语速 1-15
&pit=5                         // 音调 1-15
&vol=5                         // 音量 1-15
```

**返回**：
- 成功：`HTTP 200`，`Content-Type: audio/mp3`，Body 是 MP3 二进制字节
- 失败：`HTTP 200`，`Content-Type: application/json`，Body 首字节是 `{`

**TtsOptions 结构**：
```java
public record TtsOptions(int per, int spd, int pit, int vol) {
    // per: 发音人编码，5003=男声度逍遥, 5004=女声度丫丫
    // spd: 语速，范围 1-15
    // pit: 音调，范围 1-15
    // vol: 音量，范围 1-15
}
```

---

## 4. 文件怎么判断格式的（待实现）

语音文件格式判断——来自 SDK 的 `VoiceItem.getEncode_type()`：
- `0` = AMR → 百度 format="amr"
- `1` = SILK → 百度不支持，拒绝
- `2` = PCM → 百度 format="pcm"

```java
// BaiduSpeechService.recognize()
String format = switch (encodeType) {
    case 0 -> "amr";    // AMR
    case 2 -> "pcm";    // PCM
    default -> null;    // SILK 等不支持
};
```

---

## 5. bot 是怎么输出 MP3 文件的？讲一下语音功能

**整个语音功能分三段：语音识别（ASR）→ LLM 处理 → 语音合成（TTS）发送**

---

### 一、语音识别（ASR）—— 用户语音转文字

```java
// VoiceHandler.handle()
// 1. SDK 下载语音文件
byte[] voiceBytes = client.downloadVoiceFromMessageItem(item);
int encodeType = voiceItem.getEncode_type();  // 0=AMR, 1=SILK, 2=PCM
int sampleRate = voiceItem.getSample_rate();  // 8000

// 2. 百度 ASR
String text = speechService.recognize(voiceBytes, encodeType, sampleRate);
```

```java
// BaiduSpeechService.recognize()
POST https://vop.baidu.com/server_api
{
  "format": "amr",        // 根据 encodeType 映射：0→amr, 2→pcm
  "rate": 8000,
  "channel": 1,
  "cuid": "wechat-bot",
  "token": "24.xxx",      // access_token
  "speech": "base64...",  // 语音文件 base64
  "len": 24576
}
→ {"err_no":0, "result":["今天","天气","怎么样"]}
→ String.join("", result) → "今天天气怎么样"
```

### 二、LLM 处理 —— 文字推理

识别出来的文字 `"今天天气怎么样"` 交给 `LlmService.chat()`，和普通文字消息走完全一样的 LLM Function Calling 流程，可能调 weather 等 Tool。

### 三、语音合成（TTS）—— 回复文字转 MP3 发送

```java
// ReplyService.replyAfterVoiceInput(ctx, "北京晴 30°C")
// → 判断文字 ≤ 500 字 → voiceSynthesisService.synthesize(text, options)
```

```java
// BaiduVoiceSynthesisService.synthesize()
POST https://tsn.baidu.com/text2audio
Content-Type: application/x-www-form-urlencoded

tex=北京晴30°C
&tok=24.xxx         // access_token
&cuid=wechat-bot
&ctp=1
&lan=zh
&aue=3              // 3=MP3 格式
&per=5003           // 发音人：5003=男声度逍遥
&spd=5              // 语速
&pit=5              // 音调
&vol=5              // 音量

→ HTTP 200, Content-Type: audio/mp3, Body=[0xFF,0xFB,0x90...]
→ 返回 byte[]，直接就是 MP3 文件
```

```java
// ReplyService.sendAsFile()
client.sendFile(
    userId,                  // 发给谁
    voice.bytes(),           // MP3 字节
    "reply.mp3",             // 文件名
    "语音回复"               // 文件标题（用户微信里看到的文字）
);
// SDK 内部：上传 MP3 到微信 CDN → 获取地址 + AES Key → 发文件消息给用户
```

### 为什么用 sendFile 不用 sendVoice？

iLink 协议不支持 bot 主动发语音条（`sendVoice` HTTP 返回 200 但微信客户端不展示语音气泡）。MP3 文件卡片是绕道方案，用户点击即可播放。

### 涉及的文件

| 文件 | 作用 |
|------|------|
| `agent/handler/impl/VoiceHandler.java` | 语音消息入口，调 ASR + LLM + TTS |
| `service/speech/asr/BaiduSpeechService.java` | 百度 ASR（POST vop.baidu.com/server_api） |
| `service/speech/tts/BaiduVoiceSynthesisService.java` | 百度 TTS（POST tsn.baidu.com/text2audio） |
| `service/speech/tts/SynthesizedVoice.java` | TTS 结果（MP3 字节 + 文件名 + 时长） |
| `service/speech/tts/TtsOptions.java` | TTS 参数（发音人/语速/音调/音量） |
| `service/speech/baidu/BaiduAccessTokenProvider.java` | ASR 和 TTS 共用的 token 管理 |
| `service/reply/ReplyService.java` | 统一回复出口，短文字调 TTS，长文字降级 |
| `agent/tool/impl/VoiceReplyTool.java` | LLM 可调用的语音回复标记 Tool |

---

## 6. 从消息到回复走一遍完整链路

**答案**：`IlinkService（收消息）→ MessageProcessingService（异步缓冲）→ AgentDispatcher（提取+责任链）→ ChatHandler（主Handler）→ LlmService（LLM编排）→ ctx.reply()`

- `IlinkService.onMessage()`：SDK 回调，调 `messageProcessingService.submit(msg, client)` 立刻返回
- `MessageProcessingService`：Semaphore 限流 + `CompletableFuture` 链保证同用户串行、不同用户并发
- `AgentDispatcher.dispatch()`：`MessageExtractor` 提取文字/图片/语音 → 组装 `AgentContext` → 遍历 Handler 责任链
- `ChatHandler.handle()`：`@Order(10)`，匹配非命令文字/图片消息，调 `LlmService.chat()`
- `LlmService.chat()`：循环 Function Calling（≤5轮），`ToolRegistry.buildOpenAiTools()` 构建工具列表 → `LlmClient.call()` 发送 → 解析 `tool_calls` 或直接回复

---

## 7. MessageProcessingService 怎么保证同用户串行？

**答案**：`CompletableFuture` 链式编排，不是线程匹配。

```java
userChains.compute(userId, (key, previous) -> {
    CompletableFuture<Void> ready = previous == null
            ? CompletableFuture.completedFuture(null)    // 第一条立刻开始
            : previous.handle((ok, err) -> null);        // 后续等上一条完成
    return ready.thenRunAsync(() -> process(msg), executor);
});
```

数据结构：`ConcurrentHashMap<String, CompletableFuture<Void>>`，key=userId，value=该用户最新的 Future。不同用户不同链，线程池多线程并发执行。

---

## 8. LLM 最多循环调用几轮？工具结果怎么回到 LLM？

**答案**：最多 5 轮。工具执行完的结果通过 `PromptBuilder.ToolResult` 记录，下一轮的 prompt 里拼入 `"已调用的工具及结果：weather(北京): 北京 晴 30°C"`，LLM 看到这些结果后判断是继续调工具还是直接回复。

---

## 9. 工具描述怎么传给 LLM 的？LLM 返回什么格式？

**答案**（新版标准 Function Calling）：
- 工具描述放到请求体的 `tools` 数组里，不是 prompt
- LLM 返回 `choices[0].message.tool_calls` 字段（有 `s`，不是 `tools_call`）

```json
{
  "choices":[{"message":{"tool_calls":[{
    "id":"call_xxx",
    "type":"function",
    "function":{"name":"weather","arguments":"{\"city\":\"北京\"}"}
  }]}}]
}
```

---

## 10. tool_calls 返回后系统怎么执行？

**答案**：`LlmClient.parse()` 解析 JSON → `LlmResponse.ToolCall`（含 id/name/arguments）→ `ToolRegistry.execute(toolName, userId, arguments)` → 从 Map 取 Tool Bean → 调 `tool.execute(userId, input)` → 返回字符串结果。

---

## 6. 文字是怎么调用工具的？（旧版 prompt 注入 vs 新版标准 Function Calling）

**旧版（已废弃）**：把工具描述写在 system prompt 里，让 LLM 返回 `{"tool":"weather","input":"北京"}` 这种文本 JSON，再用字符串解析。

**新版（当前）**：标准 OpenAI Function Calling 格式——工具定义放在请求体 `tools` 数组里，LLM 返回结构化的 `tool_calls` 字段。
