# 桌面端媒体与语音补全设计

> 状态：**已确认，实现中**（2026-08-01 用户确认全部做）
> 前置：`docs/design/desktop-agent-design.md`（Phase B 文字流式已落地）

## 目标

桌面端在文字流式之外，补齐四类能力：

1. **图片**：后端生成的图片（麦当劳付款码、天气海报等）真实传到前端并内联显示
2. **文件**：后端发出的文件可在前端点击下载
3. **语音输入**：浏览器采集 PCM，走现有百度 ASR 识别为文字
4. **语音播放（TTS）**：AI 回复可按需合成语音播放

## 背景

Phase B 时 `DesktopStreamingReplySender` 对 `sendImage/sendFile` 只写一行 `status` 提示，
图片/文件内容直接丢弃，且前端连 status 提示都未渲染，功能静默丢失。
后端已有现成能力可复用：

- ASR：`SpeechService` / `BaiduSpeechService`（百度 vop，支持 amr/pcm）
- TTS：`VoiceSynthesisService` / `BaiduVoiceSynthesisService`（产出 MP3）

## 最终设计

### NDJSON 协议扩展（`DesktopNdjson`）

新增两种事件类型，复用现有三字段结构（`type` / `message` / `content`）：

| type    | message  | content        | 说明           |
|---------|----------|----------------|----------------|
| `image` | 文件名   | base64 图片数据 | 前端内联渲染   |
| `file`  | 文件名   | base64 文件数据 | 音频→内联播放器；其他→下载卡片 |

### 语音闭环（2026-08-01 追加：桌面端让 bot 真正发语音）

微信 iLink 不支持 bot 方向 VOICE 消息，只能用文件代替；桌面端无此限制：

- `DesktopStreamingReplySender.supportsVoiceFile()` → **true**
- `ReplyService` 语音分支去掉 `client != null` 限制，语音统一走 `sender.sendFile()`
  （iLink 通道行为不变，`IlinkReplySender.sendFile` 本就委托 client）
- **语音进 → 语音出**：`DesktopChatRequest` 增加 `viaVoice`；为 true 时
  `DesktopChatService` 先 `contextMemory.setVoiceReplyOptions(userId, VoiceReplyOptions.voiceInput())`
  再派发，复用 ChatHandler 既有「语音输入强制 TTS」机制
- 前端收到 `.mp3` 的 `file` 事件渲染为**语音气泡**（内联 `<audio>` 播放器）

### 用户发图（2026-08-01 追加，单轮设计）

> 初版曾复用微信「`ChatHandler.onImage` 暂存图片等下一句」链路，实测后否决：
> 微信不能图文同发才需要两段式暂存 + 超时推送；桌面端图文一条消息齐达，应**单轮完成**。

- `DesktopChatRequest` 增加 `imageBase64`（无 data URL 前缀；单图上限 10MB）
- `DesktopChatService.dispatchWithImage`：`ImageFlowService.analyzeImage` 出视觉描述
  → `buildCombinedPrompt(描述, 用户问题)` 合成单一 prompt → 走普通文字派发
- 纯图无文字时默认指令「请描述这张图片」；同时 `cacheLastImageBytes` 供下游 Tool（发票验真等）取原图
- **无中间态回复、无暂存、无超时推送**（超时推送在 HTTP 流关闭后本就无法送达桌面端）
- 前端：📎 选图 / 截图粘贴，发送前缩略图预览，可配文字说明

### 用户发文件（2026-08-02 追加）

- `DesktopChatRequest` 增加 `fileName` + `fileBase64`，与图片同样**单轮完成**
- 类型白名单复用 `SupportedFileTypes`（PDF、DOCX、TXT/MD/CSV/JSON/XML/HTML、常见代码文件），
  超限 10MB 或不支持的类型返回明确错误
- `DesktopChatService.dispatchWithFile`：`contextMemory.savePendingFile` 暂存
  → `FileFlowService.buildFilePrompt` 合成 prompt（提示 LLM 调 `file_read` 工具读内容）
  → 走普通文字派发；纯文件默认指令「请总结这个文件的内容」
- 与微信差异：不入库 RAG 知识库（`scheduleKnowledgeIngest` 为 ChatHandler 私有逻辑，桌面端暂不接）
- 前端：📎 全类型选择、**拖拽文件到窗口任意位置**上传（带遮罩提示）、粘贴图片/文件

### 后端

- **`DesktopStreamingReplySender`**：`sendImage/sendFile` 改为 base64 内联真实数据；
  单附件超过 **10MB** 降级为 `status` 提示（防止 NDJSON 行过大撑爆内存）。
- **新 `DesktopMediaController`**（`/api/desktop`，CORS 已被 `DesktopCorsConfig` 覆盖）：
  - `POST /asr`：请求体为 raw PCM（16kHz 16bit mono，`application/octet-stream`），
    调 `SpeechService.recognize(bytes, 2, 16000)`，返回 `{"text": "..."}`
  - `POST /tts`：请求体 `{"text": "..."}`，调 `VoiceSynthesisService.synthesize()`，
    返回 `audio/mpeg` 二进制；未配置或失败返回 503
- **自动 TTS 仅限语音输入轮次**：打字消息不自动合成（慢且费额度），
  打字回复仍可用 🔊 按钮点播 TTS（`POST /tts`）

### 前端（`desktop-app`）

- 消息渲染：`image` → `<img>`；`file` → 下载卡片（blob URL）；`status` → 灰色小字提示
- **语音输入**：🎤 按钮切换录音；AudioContext + ScriptProcessor 采集 16kHz mono PCM
  （百度 ASR 原生格式，无需 ffmpeg 转码）；停止后 POST `/asr`，识别文字填入输入框待确认
- **TTS 播放**：AI 消息 hover 显示 🔊 按钮，点击 POST `/tts` 得 MP3，`Audio` 播放；
  播放中按钮变 ⏸ 再点停止

## 涉及文件

| 文件 | 改动 |
|------|------|
| `desktop/DesktopNdjson.java` | +`image()` / `file()` 工厂 |
| `agent/DesktopStreamingReplySender.java` | 媒体真实传输 + 10MB 上限 |
| `controller/DesktopMediaController.java` | 新增（asr / tts） |
| `desktop/DesktopNdjsonTest.java`、`agent/DesktopStreamingReplySenderTest.java` | 更新断言 |
| `desktop-app/src/App.tsx`、`index.css` | 媒体渲染、录音、TTS |
| `docs/design/desktop-agent-design.md` | 进度同步 |

## 风险

- **大图片 base64 行过长**：10MB 上限兜底，常规海报/二维码（<1MB）无压力
- **浏览器 PCM 采样率**：AudioContext 指定 16kHz，少数环境不支持时按实际采样率重采样
- **Tauri WebView2 麦克风权限**：dev 模式 `http://localhost` 视为安全上下文可授权；
  打包后 `tauri://localhost` 需在 capabilities 中确认 media 权限（打包阶段验证）
- **百度 ASR/TTS 未配置**：返回空文字 / 503，前端提示「语音未配置」

## 测试策略

- 单测：`DesktopNdjson` image/file 序列化；`DesktopStreamingReplySender` base64 输出与超限降级
- 手动：dev 窗口发送「麦当劳付款码」类触发图片的命令；🎤 说一句话验证识别；🔊 播放回复
- 回归：`mvn test -Dtest='Desktop*'` 全绿
