# M5 claw-adapter Implementation Plan

> **For agentic workers:** Execute task-by-task; verify with `mvn -q verify` before commit.

**Goal:** Move iLink + desktop inbound adapters from `claw-app` into `claw-adapter` without depending on `claw-domain`.

**Architecture:** Keep existing package names (`com.example.demo.ilink` / `desktop` / `controller`). Adapter depends on `claw-agent` + `claw-infra` only. `claw-app` remains boot + config + shell + KnowledgeController.

**Tech Stack:** Maven multi-module, Spring Boot 4.x, wechat-ilink-sdk

## Global Constraints

- `claw-adapter` **must not** depend on `claw-domain`
- Do not rename packages in M5
- Leave dirty desktop LLM TokenUsage (`LlmClient`/`LlmService`) out of the M5 commit unless required to compile
- `desktop-app/` frontend stays outside Maven
- Tag: `checkpoint/m5-claw-adapter-done`

---

### Task 1: claw-adapter POM

**Files:**
- Modify: `claw-adapter/pom.xml`

**Produces:** Module compiles with agent + infra + webmvc + ilink SDK + jdbc/test as needed

- [ ] Add dependencies: `claw-agent`, `claw-infra`, `spring-boot-starter`, `spring-boot-starter-webmvc`, `spring-boot-starter-jdbc` (if stores need it), `lombok`, `wechat-ilink-sdk`, test starter
- [ ] Surefire `workingDirectory` = parent basedir (repo root)
- [ ] Do **not** add `claw-domain`

---

### Task 2: Move inbound sources

**Files (git mv, keep packages):**

Main:
- `claw-app/.../ilink/**` → `claw-adapter/.../ilink/**`
- `claw-app/.../desktop/**` → `claw-adapter/.../desktop/**`
- Controllers: `DesktopBindController`, `DesktopChatController`, `DesktopMediaController`, `DesktopProfileController`, `MemoryManageController`, `ModelConfigController`, `StatsController`, `QrController`
- `config/DesktopCorsConfig.java`
- `agent/DesktopStreamingReplySender.java`
- `agent/handler/impl/DesktopBindHandler.java`

Tests:
- matching `ilink/**`, `desktop/**`, `controller/Desktop*`, `DesktopStreamingReplySenderTest`, `DesktopBindHandlerTest`

**Stay in claw-app:**
- `DemoApplication`, `shell/**`, `KnowledgeController`, `resources/**`, `SchemaSqlInitTest`, `DemoApplicationTests`

---

### Task 3: Verify + docs + commit

- [ ] `mvn -q verify`
- [ ] Update `docs/design/multi-module-architecture-design.md` M5 checkbox
- [ ] Update `docs/架构规范.md` progress line
- [ ] Commit + tag `checkpoint/m5-claw-adapter-done`
