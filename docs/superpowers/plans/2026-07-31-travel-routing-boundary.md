# Travel 路由边界 Implementation Plan

> **For agentic workers:** 按 Task 顺序执行；每 Task 完成后跑对应用例。

**Goal:** 单点查票走 Chat + `train_ticket`；多步规划走 Travel Skill；移除 SkillExecutor 旅游硬编码。

**Architecture:** `TravelIntent` 规则 → `TravelRouteContributor` 负向/正向快路 → `Skill.missingSlotsToAsk` 由各 Skill 自定缺失槽位。

**Tech Stack:** Java 21, Spring Boot, JUnit 5, Mockito

## Global Constraints

- Javadoc 中文，public/protected 方法补全 @param/@return
- 不跨层调用；路由在 `agent/routing/`，意图解析在 `agent/skill/travel/`
- 设计文档：`docs/design/travel-routing-boundary-design.md`

---

### Task 1: TravelIntent 规则类

**Files:**
- Create: `src/main/java/com/example/demo/agent/skill/travel/TravelIntent.java`
- Test: `src/test/java/com/example/demo/agent/skill/travel/TravelIntentTest.java`

**Interfaces:**
- Produces: `TravelIntent.isTrainOnlyQuery(String)`, `isTravelPlanningIntent(String)`, `isSingleMobilityQuery(String)`

- [ ] 写失败测试（查票→true，规划→false，A到B+日期→mobility）
- [ ] 实现 TravelIntent
- [ ] `mvn test -Dtest=TravelIntentTest` 通过

---

### Task 2: 路由快路 + RouteDecision.travel()

**Files:**
- Modify: `src/main/java/com/example/demo/agent/routing/RouteDecision.java`
- Modify: `src/main/java/com/example/demo/agent/routing/contributor/TravelRouteContributor.java`
- Modify: `src/test/java/com/example/demo/agent/routing/AgentMessageRouterTest.java`

- [ ] 增加 `RouteDecision.travel()`
- [ ] TravelRouteContributor.tryFastRoute 接入 TravelIntent
- [ ] 更新 routingRulesSection 反例文案
- [ ] AgentMessageRouterTest：`route_trainTicketQuery_usesChatFastPath`
- [ ] `mvn test -Dtest=AgentMessageRouterTest` 通过

---

### Task 3: Skill 槽位反问下沉

**Files:**
- Modify: `src/main/java/com/example/demo/agent/skill/Skill.java`
- Modify: `src/main/java/com/example/demo/agent/skill/impl/TravelSkill.java`
- Modify: `src/main/java/com/example/demo/agent/skill/SkillExecutor.java`
- Test: `src/test/java/com/example/demo/agent/skill/SkillExecutorTest.java`

- [ ] Skill 默认 `missingSlotsToAsk` 仅 required
- [ ] TravelSkill 覆盖规划逻辑（有 date 不强制 duration）
- [ ] beginSkillFlow 调用 skill.missingSlotsToAsk
- [ ] `mvn test -Dtest=SkillExecutorTest` 通过

---

### Task 4: 文档同步

**Files:**
- Modify: `docs/design/travel-skill-design.md`（增加 § 路由边界，指向新设计 doc）

- [ ] 文档与代码一致

---

### Task 5: 全量回归

- [ ] `mvn test -Dtest=TravelIntentTest,AgentMessageRouterTest,SkillExecutorTest`
- [ ] 必要时跑更广测试集
