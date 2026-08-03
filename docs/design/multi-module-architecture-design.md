# Maven 多模块架构设计（方案 A）

> 状态：**设计草案，待审阅后再迁代码**（2026-08-03）  
> 分支：`feature/multi-module`  
> 前置：`docs/架构规范.md`、`docs/design/agent-capability-workflow-design.md`、`docs/design/culture-agent-design.md`  
> 决策：物理拆分为 **Maven 多模块、仍单进程启动**（非微服务）。

---

## 1. 目标与非目标

### 目标

1. 用 Maven 模块边界固化分层：接入 / Agent 核心 / 领域包 / 基础设施。  
2. **编译期**阻止 `service` 依赖 `agent`、领域包互相乱引用。  
3. 新领域（Culture、以后科研等）以独立 module 接入，对齐 Capability 方向。  
4. 桌面 `desktop-app` 保持独立前端工程，不并入 Maven。

### 非目标（本期）

- 不拆多进程 / 多部署单元。  
- 不改包名到 `com.xly.*`（可保留 `com.example.demo.*`，降低迁移噪音；二期再 rename）。  
- 不一次把所有领域拆干净（先「薄切」再「领域切」）。  
- 不在本期重构业务逻辑。

---

## 2. 目标模块图

```text
claw-parent (pom)
├── claw-bom                 // 可选：依赖版本对齐
├── claw-infra               // service/* + 第三方客户端
├── claw-agent-core          // Dispatcher、Router、LLM、Tool 接口/注册、Memory 门面
├── claw-domain-travel       // Travel Capability
├── claw-domain-culture      // Culture Capability
├── claw-domain-didi         // DiDi Workflow
├── claw-domain-mcdonalds    // McDonalds Workflow
├── claw-adapter-ilink       // ilink 接入
├── claw-adapter-desktop     // desktop/ + 相关 controller
├── claw-adapter-shell       // CLI（可选一期并入 app）
└── claw-app                 // DemoApplication + application.properties + 组装依赖
```

运行时：

```text
claw-app（Spring Boot 可执行 jar）
  ├─ 依赖所有 adapter + domain + agent-core + infra
  └─ 仍是一个进程、一套配置
```

桌面：

```text
desktop-app/   （Tauri/Vite，仓库内并列，不进 parent modules）
```

---

## 3. 依赖规则（必须可编译强制）

| 模块 | 可依赖 | 禁止依赖 |
|------|--------|----------|
| `claw-infra` | Spring、第三方 SDK、工具库 | 任何 `claw-agent-*` / `claw-domain-*` / adapter |
| `claw-agent-core` | `claw-infra`（仅接口/DTO 时尽量再拆；一期允许依赖 infra 实现） | domain 实现、adapter |
| `claw-domain-*` | `claw-agent-core` + `claw-infra` | 其他 domain、adapter、app |
| `claw-adapter-*` | `claw-agent-core`（调用 Dispatcher） | domain 实现类（经 core SPI/接口） |
| `claw-app` | 以上全部（组装） | — |

**领域包互调**：只通过 Master（Router）或 `agent-core` 暴露的协作接口；禁止 `domain-travel` import `domain-culture` 实现类（跨域二期再用显式 Facade）。

**SPI 注册**：各 domain 提供 `SkillRouteContributor` / Capability Executor 的 Spring `@Component`；`claw-app` 做 component scan 或 `spring.factories` / AutoConfiguration。

---

## 4. 分期迁移（薄切 → 领域切）

### Phase M0：设计与分支（当前）

- [x] 分支 `feature/multi-module`  
- [ ] 本文定稿  
- [ ] **不迁业务代码**，直至审阅通过  

### Phase M1：父工程 + 空模块骨架

1. 根 `pom.xml` 改为 `packaging=pom`，`modules` 列表。  
2. 新建各 module 空 `pom` + 占位 `src`。  
3. 原单体代码暂时仍全部留在 `claw-app`（或临时 module `claw-legacy`），保证 `mvn -pl claw-app spring-boot:run` 仍可跑。  
4. CI / 本地：`mvn -q verify` 绿。

### Phase M2：抽出 `claw-infra`

1. 移动 `com.example.demo.service.**` → `claw-infra`。  
2. `claw-app` 依赖 `claw-infra`。  
3. 单测跟随迁移。  

### Phase M3：抽出 `claw-agent-core`

1. 移动 `agent` 中与领域无关部分：`AgentDispatcher`、`routing`、`llm`、`tool`（接口+Registry）、`memory`、`handler` 通用部分。  
2. Domain 相关类先留 app 或打成临时包，避免循环。  

### Phase M4：按领域切 module

顺序建议（依赖少的先）：

1. `claw-domain-culture`（新、边界清）  
2. `claw-domain-travel`  
3. `claw-domain-didi`  
4. `claw-domain-mcdonalds`  

每切一个：更新 scan、跑该域单测 + 烟雾启动。

### Phase M5：抽出 adapter

1. `claw-adapter-ilink`  
2. `claw-adapter-desktop`（含 `desktop` 包 + Desktop*Controller）  
3. shell 视情况并入 app 或独立  

### Phase M6：收尾

1. 删除 legacy 单体路径  
2. 更新 `架构规范.md` 增加「Maven 模块」章节  
3. README 启动方式：`mvn -pl claw-app -am spring-boot:run`  

---

## 5. Spring 组装约定

- **启动类**仅在 `claw-app`。  
- `application.properties` / `data/` 路径仍由 app 持有。  
- Component scan 建议：

```java
@SpringBootApplication(scanBasePackages = "com.example.demo")
```

各 module 共用同一根包名时，**可不改包名**即可扫到；若包名不变，模块边界主要靠 Maven 依赖，不靠包前缀。

- 各 domain 可选：

```java
@AutoConfiguration
@ComponentScan("com.example.demo.agent.skill.culture")
public class CultureDomainAutoConfiguration {}
```

由 `claw-app` 引入或 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 注册。

---

## 6. 与现有「逻辑多 Agent」的关系

| 逻辑概念 | Maven 落点 |
|----------|------------|
| Master | `claw-agent-core` |
| Travel / Culture Capability | `claw-domain-travel` / `claw-domain-culture` |
| DiDi / MCD Workflow | `claw-domain-didi` / `claw-domain-mcdonalds` |
| Tool 执行 + service | Tool 适配在 core 或 domain；HTTP 在 `claw-infra` |
| 微信 / 桌面接入 | `claw-adapter-*` |

逻辑分层文档（Capability/Workflow）**继续有效**；本设计只解决**物理工程边界**。

---

## 7. 风险与缓解

| 风险 | 缓解 |
|------|------|
| 迁移中长时间不可运行 | M1 保留 app 可跑；每 Phase 可合并回试 |
| 循环依赖（memory↔skill） | 先抽接口到 core；实现留 domain/infra |
| IDE / 热部署更脆 | 习惯 `mvn -pl claw-app -am compile` 冷启动 |
| 测试 classpath | 各 module 自带 test；集成测试放 `claw-app` |
| 与未提交 Culture 改动交织 | 本分支可先提交 Culture，再开 M1；或 Culture 合入后再迁 |

---

## 8. 验收（M1 完成即算骨架成功）

- [ ] 根工程 `packaging=pom`，`mvn -q verify` 通过  
- [ ] `claw-app` 可 `spring-boot:run`，微信/桌面主路径不回归  
- [ ] 依赖树中不存在 `claw-infra` → `claw-agent-core`  
- [ ] 文档：`架构规范.md` 增加模块说明（M6）  

---

## 9. 建议的下一步（需你确认）

1. **审阅本文** → 回复「按 M1 开工」或修改模块清单。  
2. 开工后 **只做 M1 骨架**（空模块 + 代码仍在 app），不一口气搬完。  
3. Culture 相关未提交改动：建议先单独 commit 到本分支或 `feature/desktop-agent`，再与模块迁移分开，避免难回滚。

---

## 10. 审阅记录

| 日期 | 结论 |
|------|------|
| 2026-08-03 | 用户选择方案 **A（Maven 多模块）**；分支 `feature/multi-module` 已创建；本文待确认后实施 M1 |
