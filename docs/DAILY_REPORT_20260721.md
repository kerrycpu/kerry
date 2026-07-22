# 日报 2026-07-21

## STAR 总结

### S 背景
项目已有的 Function Calling 是"提示词注入"方式——把工具描述写在 prompt 里，让 LLM 返回 `{"tool":"xxx","input":"xxx"}` 文本 JSON 再手动解析。这种方式不够规范，LLM 可能返回格式错误或忘记工具定义。同时音色偏好功能需要 LLM 能够自主判断和调用语音相关的 Tool。

### T 任务
1. 将 Function Calling 从 prompt 注入方式升级为 OpenAI 标准格式（`tools` 数组 + `tool_calls` 响应）
2. 实现音色动态切换：用户可通过自然语言指定音色，系统自动选择发音人
3. 理解 Function Calling 原理和与普通 API 调用的区别
4. 整理面试问题和写文档

### A 行动

**Function Calling 标准格式改造**：
- `Tool.java` 新增 `parameters()` 方法，返回 JSON Schema（`{type:"object", properties:{city:{type:"string"}}, required:["city"]}`）
- `ToolRegistry.java` 新增 `buildOpenAiTools()` 方法，构建 `[{"type":"function","function":{name,description,parameters}}]`
- `LlmClient.java` 新增 `call(prompt, imageBytes, tools)` 三参方法，请求体带 `tools` 数组，返回 `LlmResponse`（含 `tool_calls` 或 `content`）
- `LlmResponse` 新增 record：`content`（文字回复）+ `toolCalls`（工具调用列表），`ToolCall` 含 `id`/`name`/`arguments`
- `ToolCallParser.java` 简化为从 `LlmResponse` 取 `tool_calls`，不再手动解析文本 JSON
- `LlmService.java` 改为 `llmClient.call(prompt, img, tools)` → `LlmResponse` → 执行 tool_calls
- `PromptBuilder.java` 去掉工具描述文本——工具定义现在在 API 请求的 `tools` 字段里

**Function Calling vs 普通 API 调用**：
- 普通 API：客户端指定调哪个接口，传固定参数
- Function Calling：LLM 自主决定是否调工具、调哪个工具、传什么参数，用户的一句话可能触发多轮多工具组合调用

**文档**：
- README.md 改为标准格式（简介/快速开始/基本架构）
- 拆出 `docs/ARCHITECTURE.md` 技术详细文档
- 新建 `docs/INTERVIEW_QA.md` 面试问答记录（10 个问题 + 完整答案）
- 生成今日日报

### R 结果
- Function Calling 从 prompt 注入 → 标准 `tools` 数组格式，8 个文件修改，编译通过
- `WeatherTool` 已实现 `parameters()`，后续其他 Tool 可按需添加参数 Schema
- `docs/INTERVIEW_QA.md` 记录 10 个面试问题及代码级答案
- 项目文档拆分为 README（标准格式）+ ARCHITECTURE.md（技术详细）
