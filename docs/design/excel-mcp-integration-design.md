# Excel MCP 接入设计文档

## 1. 背景与目标

### 1.1 业务价值
用户通过微信对话操作 Excel 文件，无需打开 Excel 软件：
- 创建报表（"把这周的温度数据做成 Excel，加个折线图"）
- 数据分析（"分析这个销售表，按地区做汇总透视表"）
- 数据录入（"帮我在记账表里加一条，今天买菜花了 200"）
- 公式计算（"给这列加一个求和公式"）

### 1.2 技术选型
选择 **excel-mcp-server**（haris-musa，PyPI 周下载 26 万+）：
- 基于 `openpyxl`，不需要安装 Microsoft Excel
- 跨平台（Windows/Mac/Linux）
- 功能完整：工作簿/工作表/数据/图表/透视表/公式/格式化
- 支持 stdio 和 Streamable HTTP 两种传输

## 2. 传输层选型

### 2.1 为什么用 LangChain4j StdioMcpTransport

Excel MCP 本身支持两种传输方式：
- **Streamable HTTP**（`uvx excel-mcp-server streamable-http`，端口 8007）
- **Stdio**（`uvx excel-mcp-server stdio`）

但 LangChain4j 1.0.0-beta2 只有 `HttpMcpTransport`（基于废弃的 SSE 规范）和 `StdioMcpTransport`，没有 `StreamableHttpMcpTransport`。

**选择 stdio**：与 Excel MCP Server 通过 stdin/stdout 通信，由 `StdioMcpTransport` 管理进程生命周期。

### 2.2 架构

```
ExcelTool (Tool 接口)
  → ExcelMcpClient.callTool(toolName, args)
    → McpClient (langchain4j-mcp)
      → StdioMcpTransport (进程管理 + JSON-RPC 2.0)
        → uvx excel-mcp-server stdio
          → openpyxl 读写 .xlsx 文件
```

## 3. MCP Tools 详细说明

### 3.1 工作簿操作

| MCP Tool | 用途 | 关键参数 |
|----------|------|---------|
| `create_workbook` | 创建新的 Excel 文件 | `filepath` |
| `get_workbook_metadata` | 查看文件信息（工作表列表、数据范围） | `filepath`, `include_ranges`(可选) |

### 3.2 工作表操作

| MCP Tool | 用途 | 关键参数 |
|----------|------|---------|
| `create_worksheet` | 新建工作表 | `filepath`, `sheet_name` |
| `copy_worksheet` | 复制工作表 | `filepath`, `source_sheet`, `target_sheet` |
| `delete_worksheet` | 删除工作表 | `filepath`, `sheet_name` |
| `rename_worksheet` | 重命名工作表 | `filepath`, `old_name`, `new_name` |

### 3.3 数据操作

| MCP Tool | 用途 | 关键参数 |
|----------|------|---------|
| `read_data_from_excel` | 读取数据 | `filepath`, `sheet_name`, `start_cell`(默认A1), `end_cell`(可选), `preview_only`(可选) |
| `write_data_to_excel` | 写入数据 | `filepath`, `sheet_name`, `data`(List[Dict]), `start_cell`(默认A1) |
| `copy_range` | 复制单元格范围 | `filepath`, `sheet_name`, `source_range`, `target_cell` |
| `delete_range` | 删除范围 | `filepath`, `sheet_name`, `range` |
| `validate_excel_range` | 验证范围 | `filepath`, `sheet_name`, `range` |

**`write_data_to_excel` 的 `data` 参数格式**：
```json
[
  {"日期": "2026-07-01", "温度": 32, "天气": "晴"},
  {"日期": "2026-07-02", "温度": 28, "天气": "雨"}
]
```
每行是一个 Dict，key 为列名，value 为单元格值。LLM 生成的 JSON 对象直接传给 MCP。

### 3.4 图表操作

| MCP Tool | 用途 | 关键参数 |
|----------|------|---------|
| `create_chart` | 创建图表 | `filepath`, `sheet_name`, `data_range`, `chart_type`, `target_cell`, `title`(可选), `x_axis`(可选), `y_axis`(可选) |

**`chart_type` 可选值**：`line`（折线图）, `bar`（柱状图）, `pie`（饼图）, `scatter`（散点图）, `area`（面积图）

### 3.5 透视表操作

| MCP Tool | 用途 | 关键参数 |
|----------|------|---------|
| `create_pivot_table` | 创建透视表 | `filepath`, `sheet_name`, `data_range`, `target_cell`, `rows`(List), `values`(List), `columns`(可选), `agg_func`(默认mean) |

**`agg_func` 可选值**：`sum`, `count`, `average`, `max`, `min`

### 3.6 高级操作

| MCP Tool | 用途 | 关键参数 |
|----------|------|---------|
| `apply_formula` | 应用公式 | `filepath`, `sheet_name`, `cell`, `formula` |
| `validate_formula_syntax` | 验证公式语法 | `filepath`, `sheet_name`, `cell`, `formula` |
| `format_range` | 格式化范围（字体/边框/颜色/对齐） | `filepath`, `sheet_name`, `range`, `style_config` |
| `merge_cells` | 合并单元格 | `filepath`, `sheet_name`, `range` |
| `unmerge_cells` | 取消合并 | `filepath`, `sheet_name`, `range` |
| `create_table` | 创建 Excel 原生表格 | `filepath`, `sheet_name`, `data_range`, `table_name`(可选) |

## 4. Tool 接口设计

### 4.1 Tool 定义

```java
Tool name: "excel"
Tool description: "操作 Excel 文件：创建、读取、写入数据、生成图表、创建透视表、应用公式、格式化。所有文件操作限定在 data/excel/ 目录下。"
```

### 4.2 LLM 函数调用参数

```json
{
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "enum": [
        "create_workbook", "get_metadata", "create_sheet", "delete_sheet",
        "read_data", "write_data", "create_chart", "create_pivot",
        "apply_formula", "format_range", "list_sheets"
      ],
      "description": "操作类型"
    },
    "filepath": {
      "type": "string",
      "description": "Excel 文件路径（相对 data/excel/ 目录，如 report.xlsx）"
    },
    "sheet_name": {
      "type": "string",
      "description": "工作表名称"
    },
    "data": {
      "type": "string",
      "description": "要写入的数据，JSON 数组格式，如 [{\"列名\":\"值\"}]"
    },
    "chart_type": {
      "type": "string",
      "enum": ["line", "bar", "pie", "scatter", "area"],
      "description": "图表类型（create_chart 时必填）"
    },
    "data_range": {
      "type": "string",
      "description": "数据范围，如 A1:D10"
    },
    "target_cell": {
      "type": "string",
      "description": "目标单元格，如 E5"
    },
    "rows": {
      "type": "string",
      "description": "透视表行字段，JSON 数组，如 [\"地区\"]"
    },
    "values": {
      "type": "string",
      "description": "透视表值字段，JSON 数组，如 [\"销售额\"]"
    },
    "agg_func": {
      "type": "string",
      "enum": ["sum", "count", "average", "max", "min"],
      "description": "透视表聚合函数，默认 average"
    },
    "formula": {
      "type": "string",
      "description": "Excel 公式，如 =SUM(A1:A10)"
    },
    "cell": {
      "type": "string",
      "description": "目标单元格，如 B5"
    },
    "title": {
      "type": "string",
      "description": "图表标题或操作相关标题"
    }
  },
  "required": ["action", "filepath"]
}
```

### 4.3 action → MCP tool 路由表

| action（LLM 可见） | MCP tool（实际调用） | 附加参数处理 |
|-------------------|--------------------|-------------|
| `create_workbook` | `create_workbook` | filepath |
| `get_metadata` | `get_workbook_metadata` | filepath |
| `create_sheet` | `create_worksheet` | filepath + sheet_name |
| `delete_sheet` | `delete_worksheet` | filepath + sheet_name |
| `list_sheets` | `get_workbook_metadata` | filepath → 从 metadata 提取工作表列表 |
| `read_data` | `read_data_from_excel` | filepath + sheet_name + start_cell + end_cell |
| `write_data` | `write_data_to_excel` | filepath + sheet_name + data(JSON→List) |
| `create_chart` | `create_chart` | filepath + sheet_name + data_range + chart_type + target_cell + title |
| `create_pivot` | `create_pivot_table` | filepath + sheet_name + data_range + target_cell + rows + values + agg_func |
| `apply_formula` | `apply_formula` | filepath + sheet_name + cell + formula |
| `format_range` | `format_range` | filepath + sheet_name + range |

### 4.4 文件路径安全

```java
// ExcelMcpClient 中的路径处理
private static final String BASE_DIR = "data/excel/";

private String safeFilePath(String userInput) {
    // 1. 拒绝绝对路径
    if (userInput.startsWith("/") || userInput.startsWith("\\") || userInput.contains(":")) {
        throw new SecurityException("不允许绝对路径: " + userInput);
    }
    // 2. 拒绝路径穿越
    if (userInput.contains("..")) {
        throw new SecurityException("不允许路径穿越: " + userInput);
    }
    // 3. 限定在 BASE_DIR 下
    return BASE_DIR + userInput;
}
```

### 4.5 执行流程示例

```
用户: "帮我查一下 report.xlsx 的 Sheet1 里有什么数据"
  ↓
LLM 调用: excel(action=read_data, filepath="report.xlsx", sheet_name="Sheet1")
  ↓
ExcelTool.execute():
  1. safeFilePath("report.xlsx") → "data/excel/report.xlsx"
  2. ExcelMcpClient.callTool("read_data_from_excel", {
       filepath: "data/excel/report.xlsx",
       sheet_name: "Sheet1",
       preview_only: true
     })
  3. McpClient → StdioMcpTransport → excel-mcp-server → openpyxl
  4. 返回数据，格式化为用户可读的文本
```

## 5. 新增文件

### 5.1 `service/excel/ExcelMcpClient.java`
**职责**：封装 LangChain4j `McpClient` + `StdioMcpTransport`，管理 Excel MCP 进程生命周期。

**构造参数**：
- `excel.mcp.command` — 命令，默认 `uvx`
- `excel.mcp.args` — 参数，默认 `excel-mcp-server,stdio`
- `excel.mcp.call-timeout` — 调用超时，默认 `30s`
- `excel.data.dir` — 文件存储目录，默认 `${user.dir}/data/excel`

**关键方法**：
- `@PostConstruct start()` — 启动 Excel MCP 进程，发送 initialize 握手
- `callTool(name, args)` — 调用 MCP 工具，返回 `String`
- `safeFilePath(userInput)` — 路径安全校验
- `@PreDestroy destroy()` — 关闭 MCP 进程

**代码量**：~60 行

### 5.2 `agent/tool/impl/ExcelTool.java`
**职责**：实现 `Tool` 接口，暴露给 LLM。

**关键方法**：
- `name()` → `"excel"`
- `description()` → 工具描述
- `parameters()` → 参数定义（11 个 action）
- `execute(userId, input)` → action 路由 + 参数转换 + 结果格式化

**代码量**：~180 行

## 6. 配置文件新增

```properties
# Excel MCP Server（本地 stdio，uvx 运行，基于 openpyxl）
excel.mcp.enabled=true
excel.mcp.command=uvx
excel.mcp.args=excel-mcp-server,stdio
excel.mcp.startup-timeout=15s
excel.mcp.call-timeout=30s
excel.data.dir=${user.dir}/data/excel

# Excel 文件操作最大大小
excel.max-file-size=10MB
```

## 7. 使用场景示例

### 场景 1：创建带图表的数据报表
```
用户: "把这周的气温数据做成 Excel，加个折线图"
→ LLM 调用 excel(action=create_workbook, filepath="temperature.xlsx")
→ excel(action=write_data, filepath="temperature.xlsx", sheet_name="Sheet",
         data=[{"日期":"7/1","最高温":35,"最低温":26},...])
→ excel(action=create_chart, filepath="temperature.xlsx", data_range="A1:C8",
         chart_type="line", target_cell="E2", title="本周气温变化")
 返回: "✅ temperature.xlsx 已创建，含温度折线图"
```

### 场景 2：创建数据透视表
```
用户: "把这个销售表按地区汇总，求平均销售额"
→ excel(action=create_pivot, filepath="sales.xlsx", data_range="A1:D100",
         target_cell="F1", rows=["地区"], values=["销售额"], agg_func="average")
 返回: "✅ 透视表已创建，按地区汇总平均销售额"
```

### 场景 3：应用公式
```
用户: "帮我在 B6 单元格加一个求和公式，算 B2 到 B5 的总和"
→ excel(action=apply_formula, filepath="budget.xlsx", sheet_name="Sheet1",
         cell="B6", formula="=SUM(B2:B5)")
 返回: "✅ 已在 Sheet1!B6 应用公式 =SUM(B2:B5)"
```

## 8. 风险与边界

| 风险 | 等级 | 缓解 |
|------|------|------|
| `uvx` 未安装 | 中 | 启动时检查，给出安装指引 |
| Excel MCP 进程崩溃 | 中 | StdioMcpTransport 自动重启 |
| 大文件超时 | 中 | call-timeout 30s，超大文件提示分批处理 |
| 路径逃逸攻击 | 高 | `safeFilePath()` 拦截绝对路径和 `../` |
| 并发写同一文件 | 低 | StdioMcpTransport 使用 ReentrantLock 串行化 |
| 文件不存在时读 | 中 | MCP 返回错误，Tool 包装为用户友好提示 |

## 9. 验证方式

1. 启动日志确认 `Excel MCP 客户端初始化` 和 `StdioMcpTransport` 进程启动
2. 微信发"帮我创建一个 Excel，包含日期和温度两列"
3. 检查 `data/excel/` 目录下的文件
4. 微信发"在刚才的 Excel 里加一条数据"
5. 确认数据正确写入
