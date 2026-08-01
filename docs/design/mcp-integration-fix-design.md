# 三 MCP 接入问题分析与修复设计

> **状态**：已确认（2026-07-31）  
> **关联**：`multi-mcp-integration-design.md`、`drawio-mcp-integration-design.md`、`excel-mcp-integration-design.md`、`feishu-mcp-integration-design.md`

---

## 1. 问题摘要

Claude Code 接入 Draw.io / Excel / 飞书三个 MCP 后，**文档与实现严重偏离**，且存在**工具名/参数名错误**导致调用必失败。表现：用户让画图/操作 Excel/写飞书文档时返回「MCP 未启动」或 silent fallback，Claude Code 多次修复仍无效。

---

## 2. 根因分类

### A. 工具名/参数与官方 MCP 不一致（P0 — 必失败）

| 模块 | 代码写的 | 官方 MCP 实际 |
|------|---------|--------------|
| Draw.io | `create_diagram` + `{mermaid}` | **`open_drawio_mermaid`** + `{content}` |
| Draw.io | `search_shapes` + `{query}` | ✓ 正确 |
| Excel | 工具名大体正确 | `filepath` 应传**相对** `data/excel/` 路径，代码传了绝对路径 |
| 飞书 Docs | `append_content` → 缺 `action:create` | `manage_doc_block` 必须带 `action` |
| 飞书 Docs | `append_content` 传 `doc_id`/`content` | 须 `document_id` + `parent_block_id` + `children`（Markdown 需在 Tool 层转块） |
| 飞书 Docs | `manage_file` → 传顶层 `action=manage_file` | **`manage_drive_file`** + `action=copy\|move\|delete` + **`type`** |
| 飞书 Collab | 日历 API 缺 `calendar_id` | `create/update/delete_calendar_event` 均需 |
| 飞书 Collab | `update_event` 用 `task_id` 当 `event_id` | 应用独立 `event_id` 字段 |

### B. Draw.io 伪实现（P0 — 即使 MCP 通了也无用）

`DrawioTool.buildMermaid()` 只生成 `graph TD\n%% 描述` 注释行，**不是合法 Mermaid 图**。MCP 返回的 draw.io URL 被忽略，成功时也仅回显 stub 代码。

### C. MCP 进程启动失败后永久不可用（P1）

三个 Client 均：

```java
if (!initAttempted.compareAndSet(false, true)) return;
// 失败后 initAttempted 仍为 true，mcpClient 永远 null
```

首次 `npx`/`python` 失败（网络、路径）后，后续所有调用直接「MCP 未启动」，**无重试**。

### D. 配置与环境（P1）

- `application.properties` 写死 `C:/Program Files/nodejs/npx.cmd`、`D:/Python312/python.exe`，换机器必挂
- 飞书 `configured` 只检查 `app-id`，未检查 `app-secret`；未注入 UAT token 环境变量
- 设计文档仍写 Draw.io **HTTP 托管**，代码已改 **stdio @drawio/mcp**

### E. 测试缺失（P2）

无 `DrawioToolTest` / `ExcelToolTest` / `Feishu*ToolTest`，工具名错误无法 CI 拦截。

---

## 3. 修复方案

### 3.1 Draw.io

1. MCP 调用改为 `open_drawio_mermaid`，参数 `content`
2. Tool 增加可选 `mermaid` 字段；LLM 可直接传完整 Mermaid
3. 仅 `description` 时调用 `LlmClient` 生成 Mermaid（禁止 stub 注释糊弄）
4. 成功时**原样返回 MCP 结果**（含 draw.io 链接）

### 3.2 Excel

1. `ExcelMcpClient.toRelativePath()` — MCP 只收相对 `data/excel/` 的路径
2. `create_workbook` 等 action 的 `filepath` required 保留；路径校验仍在 Java 层

### 3.3 飞书

1. `isConfigured()` = appId **且** appSecret 非空
2. 环境变量补充 `LARK_USER_ACCESS_TOKEN` / `LARK_USER_REFRESH_TOKEN`（可选）
3. 修正 Docs/Collab 的 action → MCP 参数映射
4. Collab 日历增加 `calendar_id`、`event_id`；文档说明时间戳格式

### 3.4 公共

1. MCP 启动失败时 `initAttempted.set(false)` 允许下次重试
2. `application.properties` 默认 `npx` / `python` / `uvx`，机器专用路径移到 `application-local.properties`
3. Drawio/Excel Tool 增加 `supports()` 联动 `*.mcp.enabled`

---

## 4. 验收

1. `DrawioToolTest`：mock MCP 断言调用 `open_drawio_mermaid` + `content`
2. `ExcelToolTest`：mock 断言 filepath 为相对路径
3. `FeishuDocsToolTest`：`append_content` 含 `action:create`
4. 更新 `multi-mcp-integration-design.md` 传输方案与 Draw.io 章节
