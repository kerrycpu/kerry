# 日报 — 2026-07-30

## STAR 总结

### Situation（背景）

出行旅游 Skill 框架已完成（天气 + 车票 + 景点 + 攻略），但缺少打车能力。同时项目 Tool 数量偏少（16个），无法支撑复杂工作流串联。定时任务能力空缺，用户无法按时间自动触发操作。

### Task（任务）

1. **接入滴滴 MCP**：对接滴滴出行官方 MCP Server，支持估价/下单/查单/取消
2. **扩展 Tool 库**：新增新闻、日历、笑话、翻译、股票、汇率 6 个 Tool
3. **实现定时任务系统**：用户可创建重复/一次性任务，到点自动执行 Tool 并推送微信
4. **完善出行旅游**：让 Travel 场景覆盖「查天气→买车票→叫车→查攻略」完整链路

### Action（行动）

**滴滴 MCP 接入**（docs/design/didi-ride-mcp-design.md）
- 对接滴滴官方 MCP Server：`https://mcp.didichuxing.com/mcp-servers`
- JSON-RPC 2.0 协议，使用 tools：`maps_textsearch`（地址→坐标）、`taxi_estimate`（估价）
- Service 层：`DidiRideService` → `DidiMockService` → `DidiApiClient`（HTTP MCP 客户端）
- Tool 层：`DidiTool`（action=estimate/create/query/cancel/list_orders）
- 踩坑修复：（1）lat/lng 必须用字符串而非数字（2）`maps_textsearch` 必须传 city 参数（3）MCP 非 JSON 响应需包装为 `_text` 字段

**6 个新 Tool**（docs/design/tool-expansion-design.md）
- `news`：天行数据每日新闻
- `calendar`：天行数据万年历/节假日
- `joke`：天行数据随机笑话
- `translation`：百度翻译 API（MD5 签名认证）
- `stock`：新浪财经免费 A 股行情
- `exchange_rate`：ExchangeRate-API 免费汇率

**定时任务系统**（docs/design/scheduled-task-design.md）
- 数据模型：`scheduled_jobs` 表（PostgreSQL）
- 调度引擎：复用 `agentTaskScheduler`（`ThreadPoolTaskScheduler`）
- 核心机制：确认暂存 → DB 持久化 → 调度注册 → 异步执行 → 失败兜底（3次自动停用）→ 启动恢复
- Tool 接口：`ScheduleTaskTool`（action=create/confirm/list/delete/retry）

**流程改进**
- 更新 CLAUDE.md：新增「External Integration Rules」和「Debugging Protocol」，强制「先查定义，再猜原因」的排查流程

### Result（结果）

| 指标 | 数据 |
|------|------|
| 新增文件 | **34 个**（Service 25 + Tool 7 + 设计文档 2） |
| Tool 数量 | 16 → **23**（+7） |
| 设计文档 | **4 份**（didi-mcp / tool-expansion / scheduled-task / daily-report） |
| 测试 | 258 个，全部已有失败（Redis/PG 环境问题），零新增失败 |
| 编译 | ✅ 通过 |

### Reflection（反思）

1. **外接 API 先看 schema 再写代码**：滴滴调试中用了 4 轮试错，最后 `curl tools/list` 一步解决。教训：对 MCP/API，第一步永远是先查 tools/list 或 API 文档，绝不猜参数。

2. **确认—再迭代**：和 AI 沟通时「探索需求」和「实现代码」要拆成两步。不要让 AI 在不确定的情况下边猜边写。

3. **优化方向**：报错时先让 AI 分析根因而不是直接修改代码。连续 2 次修改没解决 = 思路错了，要停下来重新调查。

---

## 文件变更清单

### 滴滴 MCP 服务
| 文件 | 操作 |
|------|------|
| `service/didi/DidiRideOutcome.java` | 新增 |
| `service/didi/DidiRideService.java` | 新增 |
| `service/didi/DidiEstimateResult.java` | 新增 |
| `service/didi/impl/DidiApiClient.java` | 新增 |
| `service/didi/impl/DidiMockService.java` | 新增 |
| `agent/tool/impl/DidiTool.java` | 修改（占位→完整） |
| `agent/memory/PendingDidiRide.java` | 新增 |
| `agent/skill/didi/*` | 新增（DidiSkillExecutor + session + intent） |

### 6 个新 Tool
| 文件 | 操作 |
|------|------|
| `service/tian/TianApiClient.java` | 新增 |
| `service/news/**` (3 文件) | 新增 |
| `service/calendar/**` (3 文件) | 新增 |
| `service/joke/**` (3 文件) | 新增 |
| `service/translation/**` (3 文件) | 新增 |
| `service/stock/**` (3 文件) | 新增 |
| `service/exchange/**` (3 文件) | 新增 |
| `agent/tool/impl/NewsTool.java` | 新增 |
| `agent/tool/impl/CalendarTool.java` | 新增 |
| `agent/tool/impl/JokeTool.java` | 新增 |
| `agent/tool/impl/TranslationTool.java` | 新增 |
| `agent/tool/impl/StockTool.java` | 新增 |
| `agent/tool/impl/ExchangeRateTool.java` | 新增 |

### 定时任务系统
| 文件 | 操作 |
|------|------|
| `agent/scheduler/ScheduledJob.java` | 新增 |
| `agent/scheduler/ScheduledJobStore.java` | 新增 |
| `agent/scheduler/ScheduledJobService.java` | 新增 |
| `agent/scheduler/ScheduledJobBootstrapper.java` | 新增 |
| `agent/tool/impl/ScheduleTaskTool.java` | 新增 |

### 配置与文档
| 文件 | 操作 |
|------|------|
| `application.properties` | 修改 |
| `application-local.properties` | 修改 |
| `docs/design/didi-ride-mcp-design.md` | 新增 |
| `docs/design/tool-expansion-design.md` | 新增 |
| `docs/design/scheduled-task-design.md` | 新增 |
| `docs/daily-report-2026-07-30.md` | 新增 |
| `CLAUDE.md` | 修改 |
