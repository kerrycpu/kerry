# 多 MCP Server 接入设计文档

## 1. 背景

项目已接入滴滴和麦当劳两个 MCP Server，均采用手工 JSON-RPC 2.0 over HTTP 模式。现需接入三个新的 MCP Server：
- **Diagram Maker (draw.io)**：AI 生成架构图/流程图/时序图
- **Excel MCP Server**：Excel 文件读写/图表/透视表
- **feishu-user-plugin**：飞书文档/多维表格/知识库/日历操作

## 2. 决策：引入 langchain4j-mcp

项目已有 `langchain4j 1.0.0-beta2` 核心包。经过调研，`langchain4j-mcp` 模块提供了：
- `StdioMcpTransport` — stdio 进程传输（用于 Excel、飞书）
- `HttpMcpTransport` — HTTP SSE 传输（用于 Diagram Maker）
- `McpClient.executeTool()` — 返回 **String**，解析完全自由，无框架锁定

相比手写 JSON-RPC 协议和 stdio 进程管理（~400 行 + 潜在 bug），引入一个依赖可省掉全部基础设施代码。

## 3. 架构

```
ToolRegistry (不改，自动收集 @Component Tool)
     |
 +---+-------------------+-------------------+
 |                       |                   |
DrawioTool           ExcelTool         FeishuDocsTool
(StdioMcpClient)     (McpClient)       FeishuBitableTool
 |                       |             FeishuCollabTool
StdioMcpTransport    StdioMcpTransport  FeishuAdminTool
 |                       |                   |
npx @drawio/mcp      uvx excel-          npx feishu-
                     mcp-server          user-plugin
```

## 4. 传输方案

| MCP Server | 协议 | LangChain4j 类 | 认证 |
|-----------|------|---------------|------|
| Diagram Maker | **stdio** | `StdioMcpTransport(npx @drawio/mcp)` | 无 |
| Excel | stdio | `StdioMcpTransport` + `EXCEL_FILES_PATH` | 无 |
| 飞书 | stdio | `StdioMcpTransport(command, environment)` | App ID + Secret |

## 5. 新增文件

| 文件 | 职责 |
|------|------|
| `service/drawio/DrawioMcpClient.java` | 封装 McpClient，管理 @drawio/mcp stdio 进程 |
| `service/excel/ExcelMcpClient.java` | 封装 McpClient，管理 Excel MCP 连接 |
| `service/feishu/FeishuMcpClient.java` | 封装 McpClient，管理飞书 MCP 连接 + 认证 |
| `agent/tool/impl/DrawioTool.java` | drawio Tool（create_diagram/open_xml/open_mermaid/search_shapes）|
| `agent/tool/impl/ExcelTool.java` | excel Tool（~20 actions：create/read/write/chart/pivot）|
| `agent/tool/impl/FeishuDocsTool.java` | feishu_docs Tool（文档/知识库/云盘）|
| `agent/tool/impl/FeishuBitableTool.java` | feishu_bitable Tool（多维表格 CRUD）|
| `agent/tool/impl/FeishuCollabTool.java` | feishu_collab Tool（IM/日历/任务）|
| `agent/tool/impl/FeishuAdminTool.java` | feishu_admin Tool（管理，可选）|

## 6. 修改文件

- `pom.xml`：加 `langchain4j-mcp` 依赖
- `application.properties`：加 `drawio.*`、`excel.*`、`feishu.*` 配置项
- `application-local.properties`：填飞书 App ID/Secret

## 7. 不改

- `Tool.java` / `ToolRegistry.java` — 接口不变，新 Tool 自动注册
- 所有现有代码 — 零侵入

## 8. 风险

| 风险 | 缓解 |
|------|------|
| langchain4j-mcp beta 版 bug | 仅用 transport + executeTool，不深入依赖 |
| HttpMcpTransport 与 draw.io 不兼容 | 降级为手写 HTTP（~60 行） |
| feishu-user-plugin 85 个工具 LLM 选择困难 | 拆分为 4 个领域 Tool，每个 ~20 个 action |
| Excel 文件路径逃逸 | 限制 `data/excel/` 子目录 |

## 9. 实施顺序

1. Diagram Maker（HTTP，最简单，验证方案可行）
2. Excel（stdio，验证本地进程管理）
3. 飞书（stdio + 认证，最复杂）
