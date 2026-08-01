# 猎聘应聘方 CLI 接入方案

## 一、背景

用猎聘官方 **`liepin-cli`（应聘方）** 替换当前的 `mcp-jobs`（第三方爬虫 MCP）。

| 对比项 | 旧 (mcp-jobs) | 新 (liepin-cli) |
|--------|---------------|-----------------|
| 定位 | 第三方多平台职位爬虫 | **猎聘官方应聘方 CLI** |
| 面向用户 | 匿名搜岗位 | **登录用户**搜职位 / 看简历 / 投递 |
| 通信方式 | stdio JSON-RPC MCP | **CLI 子命令 + JSON 输出** |
| 认证 | 无 | **User Token**（官网生成，90 天有效） |
| 覆盖平台 | 猎聘 + BOSS + 智联 + 51job | **仅猎聘** |
| 额外依赖 | Node.js + Playwright（npx 首次拉包） | Node.js + `liepin-cli` |
| 核心能力 | 搜索职位 / 看详情 URL | **搜职位 / 看简历 / 改简历 / 投递** |

> **不要混淆**：`@reconcrap/liepin-mcp` 是 **招聘方（HR）** 工具（搜候选人、Chrome 9222），与本方案无关。本方案对接 [猎聘 MCP 授权页](https://www.liepin.com/mcp/server#config) 的 **应聘方** 能力。

---

## 二、用户侧配置流程（运营 / 本机一次性）

Bot 所在机器需先完成以下步骤，否则 Tool 调用会报「未配置 Token」。

### 2.1 前置条件

1. 猎聘 **个人求职者账号**（非企业/HR 招聘端）
2. **简历已完善**（官网 MCP 页顶部提示「简历还不完善」时，生成 Token 常会失败）
3. 本机已安装 **Node.js 18+**

### 2.2 安装 liepin-cli

按猎聘 GitHub 仓库 README 安装（页面「CLI 安装说明」中的链接）：

```bash
# 示例：全局安装（以官方 README 为准）
npm install -g @liepin/cli
# 或 npx 方式（推荐写入 application.properties）
liepin-cli --help
```

### 2.3 获取并配置 Token

1. 浏览器打开 [https://www.liepin.com/mcp/server#config](https://www.liepin.com/mcp/server#config)
2. 用 **求职者账号** 登录
3. 点击「立即生成凭证」，复制 **User Token**（格式如 `liepin_user_token_xxxx`）
4. 任选一种配置方式（优先级：`--token` 参数 > 环境变量 > 本地配置文件）：

**方式 A：环境变量（推荐，适合 Spring Boot 部署）**

```bash
# Windows PowerShell
$env:LIEPIN_USER_TOKEN = "liepin_user_token_xxxx"

# Linux / macOS
export LIEPIN_USER_TOKEN=liepin_user_token_xxxx
```

或在 `application-local.properties` / 系统环境变量中注入（见 § 五）。

**方式 B：CLI 交互配置**

```bash
liepin-cli setup
# 或
liepin-cli auth setup
```

Token 写入 `~/.config/liepin-cli/config.json`（Windows 为 `%USERPROFILE%\.config\liepin-cli\config.json`）。

**方式 C：Token 失效后刷新**

```bash
liepin-cli auth open      # 打开授权页
liepin-cli auth setup     # 重新保存 Token
liepin-cli auth status    # 查看脱敏后的 Token 状态
```

### 2.4 手动冒烟（改代码前必做）

```bash
# 搜职位
liepin-cli job search --job-name "Java开发" --address "杭州" --output json

# 查看简历
liepin-cli resume get --output json

# 投递（job-id / job-kind 必须来自搜索结果，禁止猜测）
liepin-cli job apply --job-id 123456 --job-kind 2 --output json
```

### 2.5 限制与安全（官方 FAQ）

| 项目 | 限制 |
|------|------|
| API 调用频率 | 60 次 / 分钟（搜索、简历、投递共用） |
| Token 有效期 | 90 天，到期需重新生成 |
| 投递 | **不可逆**；Bot 必须先展示职位详情并征得用户明确确认 |
| 改简历 | 只补充缺失字段，不覆盖已有内容 |
| Token 泄露 | 在官网重置凭证，旧 Token 立即失效 |

---

## 三、架构（改后）

```
LlmService → ToolRegistry
                └── LiepinTool → LiepinCliClient → liepin-cli <子命令> [--output json]
                                      ↑
                         读取 LIEPIN_USER_TOKEN（env 或子进程 env 注入）
                         解析 stdout JSON / 文本 → 返回给 LLM
```

与旧版 `Mcp12306ProcessClient`（stdio JSON-RPC，**已弃用**）**不同**：`liepin-cli` 是 **一次性 CLI 进程**，每次 Tool 调用 spawn 子进程、读 stdout，不做 MCP `initialize → tools/call` 握手。

---

## 四、代码改造步骤

### 步骤 1：重写 `McpLiepinProcessClient.java` → 建议改名为 `LiepinCliClient.java`

**文件路径**：`src/main/java/com/example/demo/service/liepin/LiepinCliClient.java`

（若暂不 rename，可先改内容，类名与文件名保持一致即可。）

**目标**：封装 `liepin-cli` 子进程调用，对齐项目中「外部 CLI 集成」风格（参考 LiepinCliClient，12306 现已改为直连 HTTP 而非 MCP）。

**核心 API**：

```java
public String jobSearch(String jobName, String address, Integer page);
public String resumeGet();
public String jobApply(String jobId, String jobKind);
public String authStatus();   // 可选：诊断 Token
```

**实现要点**：

- 构造参数从 `@Value` 注入：
  - `liepin.cli.command`（默认 `liepin-cli`，Windows 可配完整路径或 `npx.cmd`）
  - `liepin.cli.args`（若用 npx：`npx,-y,@liepin/cli`，**以官方包名为准**）
  - `liepin.cli.process-timeout`（默认 `60s`）
  - `liepin.cli.user-token`（可选，映射 `LIEPIN_USER_TOKEN`；为空则依赖子进程继承环境变量）
- 每次调用：`ProcessBuilder` → 追加子命令与 `--output json` → 等待退出 → 读 stdout
- stderr 非空且 exitCode ≠ 0 时，将 stderr 拼入错误信息
- 保留 Windows `npx.cmd` / Node PATH 处理（可从现 `McpLiepinProcessClient` 复制）
- **删除** stdio JSON-RPC 相关代码（`initialize`、`tools/call`、`protocolVersion` 等）

**CLI 映射**：

| Java 方法 | CLI |
|-----------|-----|
| `jobSearch(...)` | `liepin-cli job search --job-name ... --address ... [--page N] --output json` |
| `resumeGet()` | `liepin-cli resume get --output json` |
| `jobApply(...)` | `liepin-cli job apply --job-id ... --job-kind ... --output json` |

> `job-kind` 必须使用搜索结果返回的编码，Tool 层禁止写死或猜测。

---

### 步骤 2：重写 `LiepinTool.java`

**文件路径**：`src/main/java/com/example/demo/agent/tool/impl/LiepinTool.java`

**不变**：`name()` 仍返回 `"liepin"`（ToolRegistry 注册名不改）。

**`description()` 更新为**：

> 猎聘求职（应聘方）：搜索职位、查看/完善简历、投递。需本机已配置 LIEPIN_USER_TOKEN。

**`parameters()` action 枚举**：

| action | 必填参数 | 说明 |
|--------|----------|------|
| `search` | `keyword` | 职位关键词；可选 `city`、`page` |
| `resume` | — | 获取当前用户简历 |
| `apply` | `job_id`, `job_kind` | 投递；**LLM 须先向用户确认** |

**删除**：`detail`（按 URL 看详情，`mcp-jobs` 能力；`liepin-cli` 以搜索 JSON 中的字段为准）。

**`execute()` 逻辑**：

- `search` → `client.jobSearch(keyword, city, page)`
- `resume` → `client.resumeGet()`
- `apply` → 校验 `job_id` / `job_kind` 非空 → `client.jobApply(...)`
- 统一 try-catch，Token 相关错误提示用户访问 MCP 授权页或执行 `liepin-cli auth setup`

**Prompt / 安全约束（写在 description 或系统提示中）**：

- 投递前必须展示职位摘要并获用户明确同意
- 不要批量 apply；注意 60 次/分钟限流

---

### 步骤 3：更新 `application.properties`

**删除（mcp-jobs）**：

```properties
liepin.mcp.command=npx
liepin.mcp.args=-y,mcp-jobs
liepin.mcp.process-timeout=60s
```

**替换为（liepin-cli）**：

```properties
# 猎聘应聘方 CLI（官方 liepin-cli），需 LIEPIN_USER_TOKEN
liepin.cli.command=liepin-cli
# 若未全局安装，可改为 npx + 包名（以官方 README 为准）：
# liepin.cli.command=npx
# liepin.cli.args=-y,@liepin/cli
liepin.cli.process-timeout=60s
# 可选：在此配置 Token；生产环境建议用环境变量 LIEPIN_USER_TOKEN，勿提交到 git
# liepin.cli.user-token=${LIEPIN_USER_TOKEN:}
```

> 配置 key 从 `liepin.mcp.*` 改为 `liepin.cli.*`；改代码时同步替换 `@Value` 引用。

---

### 步骤 4：测试

| 文件 | 内容 |
|------|------|
| `LiepinCliClientTest.java` | Mock ProcessBuilder 或 `@EnabledIfEnvironmentVariable(named = "LIEPIN_USER_TOKEN")` 集成测 |
| `LiepinToolTest.java` | action 参数校验、apply 缺参、search 缺 keyword |

**不依赖 Token 的单测**：参数校验、命令行拼接、exitCode ≠ 0 时错误信息。

---

## 五、部署清单

| 检查项 | 说明 |
|--------|------|
| Node.js | `node -v` ≥ 18 |
| liepin-cli | `liepin-cli --help` 可用，或 npx 可拉包 |
| LIEPIN_USER_TOKEN | 环境变量或 `liepin-cli setup` 已配置 |
| 简历 | 猎聘账号简历已完善 |
| 账号类型 | 求职者账号，非 HR 招聘端 |
| Token 有效期 | 90 天内；失败时 `auth open` → `auth setup` |

---

## 六、验证步骤

```bash
# 1. CLI 与 Token
liepin-cli auth status
liepin-cli job search --job-name "Java" --address "北京" --output json

# 2. 编译
mvn compile -q

# 3. 单测
mvn test -Dtest=LiepinToolTest,LiepinCliClientTest

# 4. 启动 Bot，微信发送：
#    「帮我在猎聘搜一下杭州的 Java 岗位」
#    「看一下我的猎聘简历」
#    （确认后再测投递）
```

---

## 七、不变项

以下内容**尽量不改动**：

- Tool 注册名：`"liepin"`
- `LiepinTool` 类名与 Spring `@Component` 注册
- 其他模块：天气、火车票、语音、记忆等零改动
- `pom.xml`：不增加 Java 依赖（liepin-cli 通过本机 Node 运行）

---

## 八、回滚

若 `liepin-cli` 不可用，可临时回滚到 `mcp-jobs`（仅搜职位、无登录）：

1. 恢复 `McpLiepinProcessClient` 的 stdio JSON-RPC 实现
2. 恢复 `application.properties` 中 `liepin.mcp.args=-y,mcp-jobs`
3. 恢复 `LiepinTool` 的 `search` / `detail` action

回滚后失去：官方简历、投递、账号个性化搜索结果。

---

## 九、参考链接

- 猎聘 MCP 授权配置：[https://www.liepin.com/mcp/server#config](https://www.liepin.com/mcp/server#config)
- liepin-cli 命令参考：`liepin-cli --help`、`liepin-cli job --help`、`liepin-cli resume --help`
- 招聘方 MCP（**勿接入本 Bot**）：`@reconcrap/liepin-mcp`（Chrome 9222 + HR 端）
