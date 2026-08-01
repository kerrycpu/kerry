# 飞书 MCP 接入设计文档

## 1. 背景与目标

### 1.1 业务价值
通过微信对话直接操作飞书全部功能——微信变成飞书的 AI 操作前端：

| 领域 | 场景举例 |
|------|---------|
| 📝 文档 | "把今天的聊天总结写成飞书文档" |
| 📊 多维表格 | "往飞书记账表里记一笔：买菜花了 200" |
| 📚 知识库 | "搜一下知识库里关于 OKR 的文档" |
| 📅 日历 | "帮我在飞书建一个明天下午 3 点的会议" |
| ✅ 任务 | "在飞书创建一个任务：周五前完成方案" |
| 🎯 OKR | "查一下我这个季度的 OKR 进度" |
| ☁️ 云盘 | "把这个文件传到飞书云盘的「项目文档」文件夹" |
| 💬 消息 | "帮我在项目群里发一条消息，提醒大家明天开会" |

### 1.2 技术选型
选择 **feishu-user-plugin**（EthanQC/zhuzhen-team，npm 周下载 1.1k）：
- **85 个 MCP 工具**，全覆盖飞书生态
- 两种认证模式：App ID + Secret（推荐生产用）和 Cookie（个人开发用）
- Node.js ≥ 18，MIT 许可证
- stdio 传输，与 LangChain4j `StdioMcpTransport` 完美配合

## 2. 传输层与认证

### 2.1 传输：StdioMcpTransport

```
FeishuXxxTool (Tool 接口)
  → FeishuMcpClient.callTool(toolName, args)
    → McpClient (langchain4j-mcp)
      → StdioMcpTransport
        → npx feishu-user-plugin  ← 本地进程，stdin/stdout 通信
          → 飞书开放平台 API
```

`FeishuMcpClient` 通过环境变量将认证信息注入子进程：
```java
StdioMcpTransport.builder()
    .command(List.of("npx", "-y", "feishu-user-plugin"))
    .environment(Map.of(
        "LARK_APP_ID", appId,
        "LARK_APP_SECRET", appSecret
    ))
    .build();
```

### 2.2 认证：三种模式

| 模式 | 凭证 | 能力 | 适用场景 |
|------|------|------|---------|
| **App API**（推荐） | `LARK_APP_ID` + `LARK_APP_SECRET` | 文档/表格/知识库/日历/任务/OKR/云盘/群管理 | 生产环境 |
| **Cookie** | `LARK_COOKIE` | 以用户身份发消息/图片/文件 | 个人开发，无管理员审批 |
| **OAuth UAT** | `LARK_USER_ACCESS_TOKEN` + `LARK_USER_REFRESH_TOKEN` | P2P 私聊读取 | 高级场景 |

**我们的默认配置**：App API 模式，在 `application-local.properties` 中配置：
```properties
feishu.app-id=cli_xxxxxxxxxxxx
feishu.app-secret=xxxxxxxxxxxxxxxx
```

## 3. MDC Tools 详细说明（按领域拆分）

飞书 MCP 共 85 个工具，我们**不暴露 85 个独立 Tool**，而是按领域拆成 4 个 Tool Bean，每个内部通过 `action` 参数路由到具体的 MCP 工具。

### 3.1 文档工具（`feishu_docs`）— 25 个 MCP 工具

| 分类 | MCP Tool | 暴露给 LLM 的 action | 说明 |
|------|---------|--------------------|------|
| 📖 读取 | `search_docs` | `search_docs` | 按关键词搜索文档 |
| | `get_doc_blocks` | `read_doc` | 获取文档结构化内容 |
| | `read_doc_markdown` | `read_doc_md` | 获取文档 Markdown 格式（省 token） |
| ✏️ 写入 | `create_doc` | `create_doc` | 创建新文档（仅 title/folder；正文另调 manage_doc_block） |
| | `manage_doc_block` | `append_content` | 追加内容：`doc_id`→`document_id`，`content`→`children` 文本块（不可传裸 content） |
| 📚 知识库 | `list_wiki_spaces` | `list_wikis` | 列出可访问的知识库 |
| | `search_wiki` | `search_wiki` | 搜索知识库节点 |
| | `list_wiki_nodes` | `list_wiki_nodes` | 列出知识库下的节点 |
| | `create_wiki_node` | `create_wiki_page` | 在知识库中创建新页面 |
| | `update_wiki_node` | `rename_wiki_page` | 重命名 |
| | `move_wiki_node` | `move_wiki_page` | 移动节点 |
| | `delete_wiki_node` | `delete_wiki_page` | 删除节点 |
| ☁️ 云盘 | `list_files` | `list_files` | 列出云盘文件 |
| | `create_folder` | `create_folder` | 创建文件夹 |
| | `upload_drive_file` | `upload_file` | 上传文件到云盘 |
| | `manage_drive_file` | `manage_file` | 复制/移动/删除文件 |

### 3.2 多维表格工具（`feishu_bitable`）— 6 个 MCP 工具

| 分类 | MCP Tool | 暴露给 LLM 的 action | 说明 |
|------|---------|--------------------|------|
| 📱 应用 | `manage_bitable_app` | `manage_app` | 创建/复制/查看多维表格应用 |
| 📋 表格 | `manage_bitable_table` | `manage_table` | 创建/重命名/删除表 |
| 🏷️ 字段 | `manage_bitable_field` | `manage_field` | 创建/修改/删除列 |
| 👁️ 视图 | `manage_bitable_view` | `manage_view` | 管理视图（表格/看板/甘特图等） |
| 📝 记录 | `manage_bitable_record` | `query_records` / `create_record` / `update_record` / `delete_record` | 记录 CRUD，**最多 500 条/次** |
| 📎 附件 | `upload_bitable_attachment` | `upload_attachment` | 上传文件作为附件字段 |

### 3.3 协作工具（`feishu_collab`）— 21 个 MCP 工具

| 分类 | MCP Tool | 暴露给 LLM 的 action | 说明 |
|------|---------|--------------------|------|
| 📅 日历 | `list_calendars` | `list_calendars` | 列出日历 |
| | `list_calendar_events` | `list_events` | 列出日程（按时间范围） |
| | `create_calendar_event` | `create_event` | 创建日程 |
| | `update_calendar_event` | `update_event` | 修改日程 |
| | `delete_calendar_event` | `delete_event` | 删除日程 |
| | `get_freebusy` | `check_freebusy` | 查询忙闲 |
| ✅ 任务 | `list_tasks` | `list_tasks` | 列出任务 |
| | `create_task` | `create_task` | 创建任务 |
| | `complete_task` | `complete_task` | 标记完成/未完成 |
| | `delete_task` | `delete_task` | 删除任务 |
| 🎯 OKR | `list_user_okrs` | `list_okrs` | 查看 OKR |
| | `get_okrs` | `get_okr_detail` | 查看 OKR 详情+进度 |
| | `create_okr_progress_record` | `update_okr_progress` | 添加进度更新 |
| 💬 消息 | `send_to_user` | `send_to_user` | 搜索用户并发消息 |
| | `send_to_group` | `send_to_group` | 搜索群并发消息 |
| | `send_as_user` | `send_message` | 向指定 ID 发消息 |
| | `send_post_as_user` | `send_rich_post` | 发富文本帖子 |
| | `batch_send` | `batch_send` | 群发多条消息 |
| 📷 媒体 | `send_image_as_user` | `send_image` | 发图片 |
| | `send_file_as_user` | `send_file` | 发文件 |

### 3.4 管理工具（`feishu_admin`）— ~20 个 MCP 工具

| 分类 | MCP Tool | 暴露给 LLM 的 action | 说明 |
|------|---------|--------------------|------|
| 📇 通讯录 | `search_contacts` | `search_contacts` | 搜索用户/群 |
| | `get_user_info` | `get_user` | 查看用户信息 |
| 👥 群管理 | `list_chats` | `list_chats` | 列出机器人加入的群 |
| | `list_members` | `list_members` | 列出群成员 |
| | `manage_members` | `manage_members` | 添加/移除群成员 |
| 📖 消息读 | `read_messages` | `read_messages` | 读取群聊/私聊消息历史 |
| 🤖 机器人 | `send_message_as_bot` | `send_as_bot` | 以机器人身份发消息 |
| | `reply_message` | `reply_message` | 回复消息 |
| | `add_reaction` | `add_reaction` | 添加表情回复 |
| 🔌 诊断 | `get_login_status` | `check_auth` | 检查认证状态 |

## 4. Tool 接口设计

### 4.1 四个 Tool 概览

| Tool 名称 | 负责领域 | action 数 | 启用条件 |
|----------|---------|----------|---------|
| `feishu_docs` | 文档/知识库/云盘 | ~15 | 有 App ID 时 |
| `feishu_bitable` | 多维表格 | ~8 | 有 App ID 时 |
| `feishu_collab` | 日历/任务/OKR/消息 | ~18 | 有 App ID 时 |
| `feishu_admin` | 通讯录/群管理/诊断 | ~14 | 有 App ID 时（可选关闭）|

### 4.2 以 `feishu_docs` 为例的完整参数设计

```json
{
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "enum": [
        "search_docs", "read_doc", "read_doc_md", "create_doc",
        "append_content",
        "list_wikis", "search_wiki", "list_wiki_nodes", "create_wiki_page",
        "rename_wiki_page", "move_wiki_page", "delete_wiki_page",
        "list_files", "create_folder", "upload_file", "manage_file"
      ],
      "description": "操作类型"
    },
    "keyword": {"type": "string", "description": "搜索关键词"},
    "doc_id": {"type": "string", "description": "文档 ID 或 URL"},
    "title": {"type": "string", "description": "文档/页面标题"},
    "content": {"type": "string", "description": "文档内容（Markdown 格式）"},
    "wiki_space_id": {"type": "string", "description": "知识库 ID"},
    "parent_node_id": {"type": "string", "description": "父节点 ID"},
    "folder_id": {"type": "string", "description": "云盘文件夹 ID/路径"},
    "file_path": {"type": "string", "description": "要上传的本地文件路径"}
  },
  "required": ["action"]
}
```

### 4.3 公共执行流程

```
用户: "帮我在飞书创建一个文档，标题是「7月总结」，内容是..."
  ↓
LLM 调用: feishu_docs(action=create_doc, title="7月总结", content="...")
  ↓
FeishuDocsTool.execute():
  1. 从 input 提取 action → "create_doc"
  2. 路由: create_doc → MCP tool "create_doc"
  3. FeishuMcpClient.callTool("create_doc", {title, content})
  4. McpClient.executeTool(request) → String 结果
  5. 解析 JSON 结果，提取文档 URL
  6. 返回: "✅ 已创建飞书文档「7月总结」\n🔗 链接: https://..."
```

### 4.4 工具启用/禁用控制

```java
// FeishuDocsTool 示例
@Override
public boolean supports(String userId, String userMessage) {
    return feishuMcpClient.isConfigured();  // 有 App ID 配置时才暴露
}
```

未配置飞书认证时，4 个飞书 Tool 都不会暴露给 LLM，不影响其他功能。

## 5. 新增文件

### 5.1 `service/feishu/FeishuMcpClient.java`
**职责**：封装 `McpClient` + `StdioMcpTransport`，管理飞书 MCP 进程 + 认证。

**构造参数**：
- `feishu.mcp.command` — 命令，默认 `npx`
- `feishu.mcp.args` — 参数，默认 `-y,feishu-user-plugin`
- `feishu.mcp.call-timeout` — 调用超时，默认 `45s`（飞书 API 较慢）
- `feishu.app-id` — 飞书应用 ID
- `feishu.app-secret` — 飞书应用密钥
- `feishu.auth-mode` — 认证模式：`app`（默认）或 `cookie`
- `feishu.cookie` — Cookie 模式下的 Cookie 值

**关键方法**：
- `@PostConstruct start()` — 启动飞书 MCP 进程
- `callTool(name, args)` — 调用 MCP 工具
- `isConfigured()` — 检查是否已配置认证
- `@PreDestroy destroy()` — 关闭 MCP 进程

**代码量**：~80 行

### 5.2 四个 Tool Bean（各 ~130-180 行）

| 文件 | action 数 | 代码量 |
|------|----------|--------|
| `agent/tool/impl/FeishuDocsTool.java` | ~15 | ~180 行 |
| `agent/tool/impl/FeishuBitableTool.java` | ~8 | ~150 行 |
| `agent/tool/impl/FeishuCollabTool.java` | ~18 | ~200 行 |
| `agent/tool/impl/FeishuAdminTool.java` | ~14 | ~160 行 |

## 6. 配置文件新增

```properties
# 飞书 MCP（本地 stdio，npx 运行）
feishu.mcp.enabled=true
feishu.mcp.command=npx
feishu.mcp.args=-y,feishu-user-plugin
feishu.mcp.startup-timeout=20s
feishu.mcp.call-timeout=45s

# 飞书认证（App ID + Secret 模式）
feishu.app-id=${FEISHU_APP_ID:}
feishu.app-secret=${FEISHU_APP_SECRET:}
feishu.auth-mode=${FEISHU_AUTH_MODE:app}    # "app" 或 "cookie"
feishu.cookie=${FEISHU_COOKIE:}              # cookie 模式下使用

# 飞书管理工具开关（通讯录/群管理等，按需开启）
feishu.admin.enabled=false
```

## 7. 使用场景示例

### 场景 1：创建文档笔记
```
用户: "把刚才讨论的三个问题整理成飞书文档"
→ feishu_docs(action=create_doc, title="需求讨论纪要-7月31日",
    content="## 问题一\n...\n## 问题二\n...")
→ "✅ 已创建飞书文档「需求讨论纪要-7月31日」\n🔗 https://..."
```

### 场景 2：操作多维表格记账
```
用户: "往飞书「日常记账」表记一笔：今天吃饭花了 120"
→ feishu_bitable(action=create_record, app_token="xxx", table_id="xxx",
    fields={"日期":"2026-07-31","类别":"餐饮","金额":120,"备注":"午饭"})
→ "✅ 已添加记录到「日常记账」"
```

### 场景 3：搜知识库
```
用户: "搜一下公司知识库有没有关于 OKR 考核的文档"
→ feishu_docs(action=search_wiki, keyword="OKR 考核")
→ "📚 搜索到 3 篇相关文档：\n1. OKR 考核制度（2026 Q2 修订）\n..."
```

### 场景 4：创建日程
```
用户: "帮我在飞书建一个明天下午 2 点的产品评审会"
→ feishu_collab(action=create_event, summary="产品评审会",
    start_time="2026-08-01T14:00:00+08:00", end_time="2026-08-01T15:30:00+08:00")
→ "✅ 已创建日程「产品评审会」\n📅 2026年8月1日 14:00-15:30"
```

### 场景 5：发群消息
```
用户: "帮我在「产品群」里发一条：明天评审会地点改到 3 楼会议室"
→ feishu_collab(action=send_to_group, group_name="产品群",
    message="明天评审会地点改到 3 楼会议室")
→ "✅ 已发送到「产品群」"
```

## 8. 风险与边界

| 风险 | 等级 | 缓解 |
|------|------|------|
| **飞书认证未配置** | 高 | `supports()` 返回 false，Tool 不暴露给 LLM，不影响其他功能 |
| npx 首次拉取 feishu-user-plugin 慢 | 中 | startup-timeout 设 20s，给 npm 留时间 |
| **飞书 API 调用超时** | 中 | call-timeout 设 45s |
| **App 权限不足导致部分操作失败** | 中 | MCP 返回错误原文，用户可知具体缺什么权限 |
| **85 个工具 LLM 选择困难** | 中 | 拆为 4 个领域 Tool，每个 action 有明确描述 |
| **误操作删文档** | 高 | `delete_wiki_node` 只删指针不删文件；其他危险操作 LLM 会二次确认 |
| **并发冲突（多用户同时操作）** | 低 | StdioMcpTransport 串行化，飞书 API 有乐观锁 |

## 9. 飞书开放平台配置（运维指南）

### 9.1 创建应用
1. 登录 [飞书开放平台](https://open.feishu.cn)
2. 创建企业自建应用
3. 获取 App ID 和 App Secret

### 9.2 权限配置
需开通以下权限（按使用的 Tool 按需开启）：

| Tool 组 | 需开通的权限 |
|---------|------------|
| 文档 | `docx:document:readonly` / `docx:document` |
| 多维表格 | `bitable:app` |
| 知识库 | `wiki:wiki:readonly` / `wiki:wiki` |
| 日历 | `calendar:calendar:readonly` / `calendar:calendar` |
| 任务 | `task:task:readonly` / `task:task` |
| OKR | `okr:okr:readonly` / `okr:okr` |
| 云盘 | `drive:drive:readonly` / `drive:drive` |
| 消息/群 | `im:message` / `im:chat` |

### 9.3 配置到项目
```bash
# 方式 1：环境变量
export FEISHU_APP_ID=cli_xxxxxxxxxxxx
export FEISHU_APP_SECRET=xxxxxxxxxxxxxxxx

# 方式 2：application-local.properties
feishu.app-id=cli_xxxxxxxxxxxx
feishu.app-secret=xxxxxxxxxxxxxxxx
```

## 10. 验证方式

1. 配置飞书 App ID + Secret 到 `application-local.properties`
2. 启动应用，日志确认 `飞书 MCP 客户端初始化` 和 tools/list 成功
3. `get_login_status` 确认认证成功
4. 微信发"在飞书创建一个测试文档，标题是 MCP 接入测试"
5. 去飞书确认文档已创建
6. 微信发"往飞书多维表格加一条测试数据"（需先有表格）
7. 确认数据写入成功
