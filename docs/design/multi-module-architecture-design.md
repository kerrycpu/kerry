# Maven 多模块架构设计（5 模块）

> 状态：**M6 收尾完成**（2026-08-04）  
> 分支：`feature/multi-module`  
> 前置：`docs/架构规范.md`、`docs/design/agent-capability-workflow-design.md`、`docs/design/culture-agent-design.md`  
> 决策：物理拆分为 **Maven 多模块、仍单进程启动**（非微服务）。  
> 废弃：早期「一域一 jar / 一接入一 jar」的 9 模块清单（过细）。

---

## 1. 目标与非目标

### 目标

1. 用 Maven 固化分层：**接入 / Master / 业务域 / 基础设施 / 组装**。  
2. **编译期**阻止 `infra → agent|domain`、以及 adapter 直掏 domain 实现。  
3. **业务域从 Master 抽出**到独立 `claw-domain`（一个 jar），包内再分 Capability / Workflow。  
4. 桌面 `desktop-app/` 保持独立前端工程，不并入 Maven。

### 非目标（本期）

- 不拆多进程。  
- 不改包名到 `com.xly.*`（可暂留 `com.example.demo.*`）。  
- 不在 M1 搬业务代码（代码仍在 `claw-app`）。  
- 不把 Travel/Culture/DiDi/MCD 再拆成四个 domain jar（域膨胀后再考虑）。

---

## 2. 目标模块图（5 模块）

```text
claw-parent (pom)
├── claw-infra      // service/*、第三方 HTTP/MCP、DB/Redis 访问实现
├── claw-agent      // Master：Dispatcher、Router、LLM、Tool、Memory 门面、通用 Handler
├── claw-domain     // 全部业务域（一个 jar）
│     · capability/travel、capability/culture
│     · workflow/didi、workflow/mcdonalds
│     ·（迁移期可暂用现有 agent/skill/* 包路径）
├── claw-adapter    // ilink + desktop 入站（子包区分）
└── claw-app        // DemoApplication + application.properties + 组装
```

运行时：

```text
claw-app（Spring Boot 可执行 jar）
  └─ 依赖 adapter + domain + agent + infra → 仍是一个进程
```

桌面：

```text
desktop-app/   （Tauri/Vite，仓库内并列，不进 parent modules）
```

### 划分标准（按什么分）

| 模块 | 标准 | 一句话 |
|------|------|--------|
| `claw-infra` | 出站 / 技术底座 | 对外 HTTP、MCP、持久化实现 |
| `claw-agent` | Master / 共享内核 | 裁决与编排骨架，不含具体叫车/点餐 FSM |
| `claw-domain` | 业务限界上下文（合包） | Capability + Workflow 实现与域内 Store |
| `claw-adapter` | 入站通道 | 消息怎么进系统 |
| `claw-app` | 进程组装 | 启动与配置 |

轻量 DDD：限界上下文用 **包** 表达；Maven 只保证分层，不强制一域一模块。

---

## 3. 依赖规则（编译强制）

| 模块 | 可依赖 | 禁止依赖 |
|------|--------|----------|
| `claw-infra` | Spring、第三方 SDK | `claw-agent` / `claw-domain` / `claw-adapter` |
| `claw-agent` | `claw-infra` | `claw-domain` 实现、`claw-adapter` |
| `claw-domain` | `claw-agent` + `claw-infra` | `claw-adapter`、`claw-app`；域内包互引实现类 |
| `claw-adapter` | `claw-agent`（Dispatcher 等） | `claw-domain` 实现类（经 agent SPI / 路由） |
| `claw-app` | 以上全部 | — |

**域内约定**（同 jar 内）：`capability/*` 与 `workflow/*` 互不直接依赖实现；跨域只经 Master（Router）或 agent 暴露的协作接口。

**SPI**：domain 提供 `SkillRouteContributor` / Capability·Workflow Executor 的 `@Component`；由 `claw-app` 扫 `com.example.demo` 或 AutoConfiguration 注册。

---

## 4. 分期迁移

### Phase M0 / M1

- [x] 分支 + 单体迁入 `claw-app`  
- [x] 空模块骨架（已从 9 收束为 **5**）  
- [x] `mvn -q verify` 曾通过；收束后需再验  

### Phase M2：`claw-infra`

- [x] 解耦 `service` → `agent`（`ReplySender`/`IlinkReplySender` 下沉；McD Token/OTP SPI；`McDonaldsOrderContext`；`McDonaldsMealOption` 随购物车下沉）
- [x] 移动 `service.**` + `culture/heritage-seed.json` 至 `claw-infra`
- [x] `mvn -q verify` 通过
- [ ] Redis / PG / H2 Trace 实现仍暂留 app/agent（M3 再迁）

### Phase M3：`claw-agent`

- [x] 迁入 Dispatcher / routing / llm / tool / handler / memory / skill（过渡）/ trace / scheduler
- [x] 桌面耦合类仍留 claw-app：DesktopStreamingReplySender、DesktopBindHandler
- [x] IlinkClientProvider SPI 解耦 scheduler → ilink
- [x] mvn -q verify 通过（以当次构建为准）

### Phase M4：`claw-domain`

- [x] SPI：`DomainSessionFacade` / `SkillInvokePort` / `DidiRouteIntent` / `McDonaldsRouteIntent`；Dispatcher/Clear 不再直依赖域实现
- [x] Travel / Culture Capability + DiDi / McDonalds Workflow（过渡期仍用 `agent/skill/*` 包路径）迁入 `claw-domain`
- [x] 域路由 Contributor、`SkillInvokeService`、`DidiTool`/`McDonaldsQueryTool`、麦当劳绑定 Store/Repository 迁入
- [x] `PendingDidi*` / 订单 Store 仍经 `ContextMemory` 留在 agent（肥包后续再拆）
- [x] `mvn -q verify` 通过
- [ ] 包名 rename 到 `capability/*` / `workflow/*`（可后续）

### Phase M5：`claw-adapter`

- [x] iLink（`ilink/**` + `IlinkClientProviderAdapter` + `QrController`）迁入
- [x] desktop（`desktop/**` + Desktop*Controller + 记忆/统计/模型设置 API + CORS + BindHandler + StreamingReplySender）迁入
- [x] `claw-adapter` 仅依赖 `claw-agent` + `claw-infra`（不依赖 `claw-domain`）
- [x] `claw-app` 仅留 `DemoApplication` / `shell` / `KnowledgeController` / 配置资源
- [x] `mvn -q verify` 通过

### Phase M6：收尾

- [x] 更新 `架构规范.md`「一点五、Maven 模块」（模块×包对照、依赖禁令、启动命令）
- [x] 同步 README / 相关设计文档中的启动命令为 `mvn -pl claw-app -am spring-boot:run`
- [x] 确认 `workingDirectory` = 仓库根（`claw-app` / surefire / spring-boot 插件）
- [x] `mvn -q verify` 绿；标签 `checkpoint/m6-done`

---

## 5. Spring 组装

- 启动类仅在 `claw-app`。  
- `application.properties` / `data/` 由 app 持有；`spring-boot:run` / surefire `workingDirectory` = 仓库根。  
- `@SpringBootApplication(scanBasePackages = "com.example.demo")` 即可扫到各 module（包名暂不改时）。

---

## 6. 逻辑概念 ↔ Maven

| 逻辑概念 | Maven 落点 |
|----------|------------|
| Master | `claw-agent` |
| Travel / Culture Capability | `claw-domain`（capability 包） |
| DiDi / MCD Workflow | `claw-domain`（workflow 包） |
| Tool 适配 | 接口在 agent；HTTP 在 infra |
| 微信 / 桌面接入 | `claw-adapter` |

逻辑文档：`agent-capability-workflow-design.md` 继续有效。

---

## 7. Memory 肥包怎么拆（配合多模块）

| 类型 | 落点 |
|------|------|
| `MemoryService`、对话短期记忆门面 | `claw-agent` |
| Redis / PG / H2 Trace **实现** | `claw-infra` |
| Didi / MCD 订单与绑定 Store | 随 Workflow → `claw-domain` |
| 通用 Pending 图片/语音/文件 | `claw-agent`（媒体暂存）或 infra |

---

## 8. 验收

- [x] 根工程 `packaging=pom`  
- [x] 仅 5 个子模块：`infra` / `agent` / `domain` / `adapter` / `app`  
- [x] `mvn -q verify` 绿（5 模块收束后）  
- [x] 无 `claw-domain-*` / `claw-adapter-*` / `claw-agent-core` 旧目录  
- [x] `架构规范.md` 已增加「一点五、Maven 模块」  

---

## 9. 审阅记录

| 日期 | 结论 |
|------|------|
| 2026-08-03 | 方案 A；M1 曾按 9 空模块落地 |
| 2026-08-04 | 用户认为 9 模块过多；确认 **5 模块**：抽出统一 `claw-domain`，不按域拆多个 jar |
| 2026-08-04 | M2–M5 落地；M6 文档与启动约定收尾完成 |
