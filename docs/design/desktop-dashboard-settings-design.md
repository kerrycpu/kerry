# 桌面端增强设计：仪表盘 + 设置 + 记忆管理

> 状态：**草案**（2026-08-04）  
> 分支：`feature/multi-module`  
> 关联：`multi-module-architecture-design.md`

---

## 1. 目标

在桌面端新增三个功能面板，并在此过程中完成前端重构：

| 功能 | 一句话 |
|------|--------|
| 📊 仪表盘 | Token 消耗 / 平均耗时 / 请求数可视化 |
| 🧠 长期记忆 | 查看、搜索、删除用户长期记忆 |
| ⚙️ 模型配置 | 查看当前模型，后续支持切换 |

MCP 管理、Skill 管理为后续迭代。

---

## 2. 当前状态分析

### 2.1 前端现状

```
desktop-app/src/
├── main.tsx              # 入口，窗口路由（ball/chat/home）
├── App.tsx               # 聊天核心 ~1033 行：消息列表 + 输入 + SSE 流
├── HomeShell.tsx         # 主窗口壳 ~233 行：侧边栏 + App/ProfilePane
├── BallShell.tsx         # 悬浮球窗口
├── BindGate.tsx          # 微信绑定页
├── ProfilePane.tsx       # 个人资料编辑
├── chatHistory.ts        # localStorage 会话管理
├── chatTypes.ts          # 类型定义
├── desktopAuth.ts        # Token 管理
├── desktopProfile.ts     # Profile 缓存
├── useDesktopProfile.ts  # Profile Hook
├── windowBridge.ts       # Tauri 窗口桥接
├── ComposerIcons.tsx     # SVG 图标
├── geometry.ts           # 窗口几何计算
└── index.css             # 全站样式
```

**问题**：
- `App.tsx` 1033 行，UI + 业务 + SSE 混在一起
- `HomeShell` 只有一个 `mainView: 'chat' | 'profile'` 二元切换，无法扩展多面板
- 没有组件分层，`HomeShell` 直接渲染 `<App>` 和 `<ProfilePane>`

### 2.2 后端现状

**Trace 表**（`agent_trace_sessions`）：

```sql
id, user_id, user_message, message_type, handler, status,
final_reply, total_latency_ms, events(CLOB), created_at
```

**缺失**：没有 `token_usage` 列。`LlmClient.parse()` 解析 LLM 响应时丢弃了 `usage` 字段。

**LongTermMemoryRepository** 接口方法：
- `save(userId, fact, embedding, type)`
- `searchSimilar(userId, queryEmbedding, limit)`
- `searchSimilarByType(userId, queryEmbedding, limit, type)`
- `deleteByUserId(userId)`
- `deleteByUserIdAndType(userId, type)`

**缺失**：没有 `listByUser`（列出所有记忆）、`deleteById`（单条删除）。

### 2.3 桌面 API 现状

| 端点 | 用途 |
|------|------|
| `POST /api/desktop/chat/stream` | SSE 流式聊天 |
| `GET /api/desktop/bind/ticket` | 获取绑定 ticket |
| `GET /api/desktop/bind/status` | 查询绑定状态 |
| `POST /api/desktop/bind/logout` | 解绑 |
| `POST /api/desktop/asr` | 语音识别 |
| `POST /api/desktop/tts` | 语音合成 |
| `GET /api/desktop/profile/me` | 获取个人信息 |
| `PUT /api/desktop/profile/me` | 更新个人信息 |
| `GET /api/qr/login` | 登录二维码 |
| `POST /api/knowledge/search` | 知识库搜索 |

---

## 3. 前端架构重构

### 3.1 目标结构

```
desktop-app/src/
├── main.tsx                  # 入口（不变）
├── App.tsx                   # 聊天核心（不变）
├── index.css                 # 全站样式
│
├── shells/
│   ├── BallShell.tsx         # 悬浮球窗口（移动）
│   ├── ChatFloat.tsx         # 浮层聊天窗口（移动，从 main.tsx 内联抽离）
│   └── HomeShell.tsx         # 主窗口壳
│
├── views/
│   ├── ChatView.tsx          # 聊天视图（= 现在的 App.tsx 作为视图使用）
│   ├── DashboardView.tsx     # 🆕 监控仪表盘
│   ├── MemoryView.tsx        # 🆕 长期记忆管理
│   ├── SettingsView.tsx      # 🆕 模型配置
│   ├── McpView.tsx           # 🔮 后续：MCP 管理
│   └── ProfileView.tsx       # 个人资料（= 现在的 ProfilePane）
│
├── components/
│   ├── Sidebar.tsx           # 侧边导航栏
│   ├── StatCard.tsx          # 🆕 统计卡片
│   ├── SimpleBarChart.tsx    # 🆕 简易柱状图（手写 SVG）
│   └── ...
│
├── hooks/
│   ├── useChat.ts            # 从 App.tsx 抽离聊天核心逻辑
│   ├── useStats.ts           # 🆕 仪表盘数据
│   ├── useMemory.ts          # 🆕 记忆管理
│   └── useSettings.ts        # 🆕 设置管理
│
├── services/
│   ├── api.ts                # API 调用封装（从各处抽离 fetch）
│   ├── chatHistory.ts        #（移动）
│   ├── chatTypes.ts          #（移动）
│   ├── desktopAuth.ts        #（移动）
│   └── desktopProfile.ts     #（移动）
│
└── assets/                   #（不变）
```

### 3.2 HomeShell 改造

当前 `mainView: 'chat' | 'profile'` 改为基于侧边栏的导航：

```tsx
type NavItem = 'chat' | 'dashboard' | 'memory' | 'settings' | 'profile';

// 侧边栏结构：
// ┌──────────────┐
// │  🏠 Kora      │
// │  ───────────  │
// │  💬 聊天      │  ← 会话列表（折叠）
// │  📊 仪表盘    │
// │  🧠 长期记忆  │
// │  ⚙️ 设置      │
// │  ───────────  │
// │  👤 个人资料  │  ← 固定在底部
// └──────────────┘
```

侧边栏底部保留用户头像 + 名称入口（现有的 profile 入口）。

---

## 4. 功能设计

### 4.1 📊 监控仪表盘

#### 4.1.1 后端改造

**a) `agent_trace_sessions` 表增加 token 字段**：

```sql
ALTER TABLE agent_trace_sessions ADD COLUMN IF NOT EXISTS
    token_usage_json CLOB;
-- JSON 结构: {"prompt_tokens": N, "completion_tokens": N, "total_tokens": N}
```

**b) `LlmClient.parse()` 解析时提取 `usage`**：

在现有 `parse()` 方法中，从 API 响应的 `"usage"` 节点提取 token 数据，通过 `LlmResponse` 返回（新增字段）。

**c) `LlmResponse` 新增 `usage` 字段**：

```java
public record LlmResponse(String content, List<ToolCall> toolCalls, TokenUsage usage) {
    public record TokenUsage(int promptTokens, int completionTokens, int totalTokens) {}
}
```

**d) 新增 `StatsController`**（已在 `claw-adapter`）：

```
GET /api/desktop/stats?period=today
GET /api/desktop/stats?period=week
```

返回结构：

```json
{
  "period": "today",
  "totalRequests": 47,
  "totalTokens": 128350,
  "avgLatencyMs": 1240,
  "byHour": [
    {"hour": "08", "requests": 3, "tokens": 8500},
    ...
  ],
  "byModel": [
    {"model": "deepseek-v4-flash", "requests": 40, "tokens": 110000},
    {"model": "deepseek-chat", "requests": 7, "tokens": 18350}
  ],
  "byHandler": [
    {"handler": "chat", "requests": 30, "avgLatencyMs": 1100},
    {"handler": "didi", "requests": 10, "avgLatencyMs": 1800},
    ...
  ]
}
```

**e) `TraceStore` 新增查询方法**：

```java
// 按时间段聚合统计
StatsSummary statsByPeriod(String userId, LocalDate start, LocalDate end);
```

SQL 示例：

```sql
SELECT COUNT(*) as requests,
       SUM(JSON_VALUE(token_usage_json, '$.total_tokens')) as total_tokens,
       AVG(total_latency_ms) as avg_latency_ms,
       HOUR(created_at) as hour
FROM agent_trace_sessions
WHERE user_id = ? AND created_at BETWEEN ? AND ?
GROUP BY HOUR(created_at)
```

#### 4.1.2 前端

`DashboardView.tsx`：

```
┌──────────────────────────────────────────┐
│  📊 监控仪表盘                            │
│                                          │
│  ┌─────────┐ ┌─────────┐ ┌────────────┐ │
│  │ 请求数   │ │ Token   │ │ 平均耗时    │ │
│  │   47     │ │ 128K    │ │  1.2s      │ │
│  │ ↑12%     │ │ ↑8%     │ │  ↓5%       │ │
│  └─────────┘ └─────────┘ └────────────┘ │
│                                          │
│  ┌─────────────────────────────────────┐ │
│  │ 每小时请求数（柱状图）               │ │
│  │ ▓ ▓ ▓                               │ │
│  │ ▓ ▓ ▓ ▓ ▓   ▓ ▓                    │ │
│  │ ▓ ▓ ▓ ▓ ▓ ▓ ▓ ▓ ▓ ▓ ▓             │ │
│  │ 08 09 10 11 12 13 14 15 16 17 18   │ │
│  └─────────────────────────────────────┘ │
│                                          │
│  ┌────────────────┐ ┌──────────────────┐ │
│  │ 模型用量分布    │ │ Handler 耗时排行  │ │
│  │ (饼图/横向柱)  │ │ (横向柱状图)     │ │
│  └────────────────┘ └──────────────────┘ │
└──────────────────────────────────────────┘
```

- 柱状图手写 SVG，不引入图表库（保持依赖轻量）
- 每 30s 自动刷新（可手动刷新）
- 周期切换：今天 / 近 7 天

---

### 4.2 🧠 长期记忆管理

#### 4.2.1 后端改造

**a) `LongTermMemoryRepository` 新增方法**：

```java
// 列出用户所有记忆（分页）
List<MemoryEntry> listByUser(String userId, int offset, int limit);

// 按 ID 删除单条
boolean deleteById(String userId, long memoryId);

// 记忆条目
record MemoryEntry(long id, String userId, String fact, String type, LocalDateTime createdAt) {}
```

**b) Pgvector 实现**（`PgvectorLongTermMemoryRepository`）：

新增 `listByUser` 和 `deleteById` 的 SQL 实现。

**c) 新增 `MemoryManageController`**：

```
GET    /api/desktop/memory?offset=0&limit=50    # 列表
GET    /api/desktop/memory/search?q=关键词        # 文本搜索
DELETE /api/desktop/memory/{id}                  # 删除单条
DELETE /api/desktop/memory?type=workflow         # 按类型清空
```

#### 4.2.2 前端

`MemoryView.tsx`：

```
┌──────────────────────────────────────────┐
│  🧠 长期记忆管理         🔍 搜索________  │
│                                          │
│  ┌──────────────────────────────────────┐│
│  │ 📌 profile                           ││
│  │ 用户住在杭州西湖区                      ││
│  │ 2026-07-15 14:32            🗑 删除  ││
│  ├──────────────────────────────────────┤│
│  │ 📌 profile                           ││
│  │ 用户喜欢吃辣，偏好川菜                   ││
│  │ 2026-07-18 09:15            🗑 删除  ││
│  ├──────────────────────────────────────┤│
│  │ 📌 workflow                          ││
│  │ 用户常用滴滴从高桥云港到西湖              ││
│  │ 2026-07-20 16:40            🗑 删除  ││
│  └──────────────────────────────────────┘│
│                                          │
│  < 上一页  第 1/3 页  下一页 >            │
└──────────────────────────────────────────┘
```

- 按类型筛选（profile / workflow / 全部）
- 分页加载，每页 50 条
- 删除确认弹窗

---

### 4.3 ⚙️ 模型配置（只读 → 可写）

#### 4.3.1 只读阶段（本期）

**a) 新增 `ModelConfigController`**：

```
GET /api/desktop/settings/model
```

返回：

```json
{
  "textModel": "deepseek-v4-flash",
  "visionModel": "deepseek-chat",
  "textApiUrl": "https://api.deepseek.com/chat/completions",
  "visionApiUrl": "https://api.deepseek.com/chat/completions",
  "textEnableThinking": false,
  "visionEnableThinking": false
}
```

#### 4.3.2 前端

`SettingsView.tsx`：

```
┌──────────────────────────────────────────┐
│  ⚙️ 设置                                 │
│                                          │
│  ┌─ 模型配置 ───────────────────────────┐│
│  │ 文本模型  deepseek-v4-flash          ││
│  │ API       api.deepseek.com           ││
│  │ 思考模式  关闭                        ││
│  │                                      ││
│  │ 视觉模型  deepseek-chat              ││
│  │ API       api.deepseek.com           ││
│  │ 思考模式  关闭                        ││
│  │                              [✏️ 修改] ││ ← 本期灰掉
│  └──────────────────────────────────────┘│
│                                          │
│  ┌─ 关于 ───────────────────────────────┐│
│  │ Kora Desktop v0.1.0                  ││
│  │ Spring Boot 4.1.0                    ││
│  │ langchain4j 1.0.0-beta2             ││
│  └──────────────────────────────────────┘│
└──────────────────────────────────────────┘
```

模型切换（可写阶段）在后续迭代中实现——涉及动态切换 `LlmClient` 的配置源。

---

## 5. 后端起量统计方案（选择）

### 方案 A：扩展 `agent_trace_sessions`（推荐）

**优点**：改动最小，复用现有表结构和写入路径  
**做法**：加 `token_usage_json` 列，`LlmClient` 解析时写入

### 方案 B：新建 `llm_call_log` 表

**优点**：更细粒度（每次 LLM 调用单独记录）  
**缺点**：一次请求可能多次调 LLM，和 trace session 对不上，查询复杂

**选择方案 A**——在 `agent_trace_sessions` 上扩展。

token 数据来源：`LlmClient.parse()` 返回的 JSON 中有 `usage` 节点（OpenAI 兼容 API 标准字段），当前未解析，直接丢弃了。

---

## 6. 实施计划

### Phase 1：基础（~2 天）

| 步骤 | 内容 |
|------|------|
| 1.1 | 后端：`LlmResponse` 加 `TokenUsage`，`LlmClient.parse()` 解析 usage |
| 1.2 | 后端：`agent_trace_sessions` 加 `token_usage_json` 列 |
| 1.3 | 后端：`TraceStore` 新增统计查询方法 |
| 1.4 | 后端：`StatsController` + `MemoryManageController` + `ModelConfigController` |
| 1.5 | 后端：`LongTermMemoryRepository` 新增 `listByUser` / `deleteById` |

### Phase 2：前端重构（~1 天）

| 步骤 | 内容 |
|------|------|
| 2.1 | `services/api.ts` 抽离 API 调用 |
| 2.2 | `hooks/useChat.ts` 从 App.tsx 抽聊天逻辑 |
| 2.3 | `components/Sidebar.tsx` 导航组件 |
| 2.4 | `views/` 目录：ChatView / ProfileView 迁移，占位视图 |
| 2.5 | `HomeShell.tsx` 改造为多面板路由 |

### Phase 3：仪表盘前端（~1 天）

| 步骤 | 内容 |
|------|------|
| 3.1 | `hooks/useStats.ts` |
| 3.2 | `components/StatCard.tsx` + `SimpleBarChart.tsx` |
| 3.3 | `views/DashboardView.tsx` 完整页面 |

### Phase 4：记忆 + 设置前端（~1 天）

| 步骤 | 内容 |
|------|------|
| 4.1 | `hooks/useMemory.ts` + `views/MemoryView.tsx` |
| 4.2 | `hooks/useSettings.ts` + `views/SettingsView.tsx` |

---

## 7. 风险

| 风险 | 应对 |
|------|------|
| Pgvector 用户如未装 pgvector 插件，`listByUser` 需走不同路径 | `MemoryManageController` 注入 `LongTermMemoryRepository`，已有 `NoOp` / `InMemory` / `Pgvector` 三种实现，各自补充新方法 |
| 重构 App.tsx 时引入 bug | 保留原 `App.tsx` 不动，`ChatView.tsx` 作为 wrapper；逐步从 App 抽 hook 而非重写 |
| Token 用量解析依赖上游 API 格式 | 用 try-catch 包裹 usage 解析，解析失败时不阻断主流程 |

---

## 8. 审阅记录

| 日期 | 结论 |
|------|------|
| 2026-08-04 | 初稿：确认 4 个功能的优先级和设计方案 |
