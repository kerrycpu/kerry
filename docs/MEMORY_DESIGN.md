# 三记忆体系设计

## 一、整体架构

```
用户消息
    │
    ▼
┌──── 消息合并检查（回复前偷看队列）───────────────────────┐
│  同用户有新消息 → 合并上下文重新处理，不返回旧结果         │
│  无追加消息 → 正常返回                                   │
└──────────────────────────────────────────────────────────┘
    │
    ▼
┌──── MemoryService（系统层，LLM 无感知）───────────────────┐
│                                                          │
│  ① 查工作记忆：上一轮做的是什么？                          │
│  ② LLM 拆解步骤                                          │
│  ③ ≥5 步 → 搜长期记忆；<5 步 → 跳过                      │
│  ④ 拼 Prompt → LLM 调 Tool 执行 → 返回结果                │
│  ⑤ 记录工作记忆（供下一轮判断相关性）                      │
│                                                          │
└──────────────────────────────────────────────────────────┘
```

**核心原则：LLM 不决定用哪个记忆，系统代码按固定规则组装。LLM 只看完整 prompt，只管回复。**

> **补充**：多步骤出行规划走 `agent/skill/`（TravelSkill），执行状态在 `SkillContext` / `pendingConfirmations` 中，与下文「工作记忆」设计独立；Skill 步骤结果不写入 Redis 工作记忆。

---

## 二、三种记忆

### 1. 短期记忆（Short-Term Memory）

| 项 | 说明 |
|-----|------|
| **存什么** | 当前对话的上下文 |
| **容量** | 固定 20 轮（user + assistant 交替） |
| **超限策略** | 最早 5 轮 → 调小模型摘要 → 合并到已有摘要；后面再超限，新摘要和旧摘要合并 |
| **摘要模型** | 本地 Ollama `qwen2.5:1.5b`（轻量、中文好、毫秒级） |
| **存储位置** | Redis，TTL 2h |
| **对话结束后** | 自动过期消失 |
| **作用** | 让 LLM 知道"刚才在聊什么" |

**Prompt 格式：**

```
[对话摘要: 前面讨论了天气和火车票预订...]

[16] 用户: 帮我订票
[17] 助手: 请问去哪里
[18] 用户: 北京
[19] 助手: 已订好
[20] 用户: 那我穿什么    ← 当前消息
```

**摘要触发逻辑（代码写死）：**

```
每 append() 后:
  if 当前轮数 > 20:
    取最早 5 轮 → 调 qwen2.5:1.5b 总结
    if 已有旧摘要:
      输入: "旧摘要 + 这 5 轮对话 → 新摘要"
    Redis trim 掉那 5 轮
```

---

### 2. 工作记忆（Working Memory）

| 项 | 说明 |
|-----|------|
| **存什么** | 最近一次任务的执行记录：任务描述、拆了哪几步、每步结果 |
| **什么时候记录** | 每轮 LLM 执行完毕、返回用户结果后 |
| **什么时候用** | 下一轮用户消息来了，判断跟上一轮是否相关 |
| **简单任务（< 5 步）** | 一把梭执行，不展示计划，不搜长期记忆，不存长期记忆 |
| **复杂任务（≥ 5 步）** | 先展示拆解计划给用户确认 → 用户确认/调整 → 搜长期记忆找相似任务 → 一把梭执行 → 完成后同步到长期记忆 |
| **存储位置** | Redis，key: `task:{userId}:last`，TTL 2h |
| **对话结束后** | 自动过期消失 |

**工作记忆结构：**

```json
{
  "taskId": "uuid",
  "description": "规划下周北京行程",
  "complexity": "complex",
  "steps": [
    { "step": 1, "desc": "查询天气", "tool": "weather", "result": "北京 25°C 晴朗" },
    { "step": 2, "desc": "订火车票", "tool": "train_ticket", "result": "已订 G123" },
    { "step": 3, "desc": "订酒店", "tool": "amap", "result": "推荐 XX 酒店" },
    { "step": 4, "desc": "规划景点路线", "tool": "amap", "result": "故宫→天安门→..." },
    { "step": 5, "desc": "查询美食", "tool": "amap", "result": "推荐 XX 餐厅" }
  ],
  "similarTaskRef": null
}
```

**跨轮相关性判断：**

```
第1轮: "帮我规划北京行程"
  → 复杂任务 → 展示计划 → 用户确认 → 执行 → 返回结果
  → 工作记忆记录: task=北京行程规划, complexity=complex

第2轮: "酒店换便宜点的"
  → 查工作记忆: 上一轮是"北京行程规划"
  → LLM 判断: 相关 → 修改步骤③ → 重新订酒店 → 更新工作记忆

第2轮（另一种）: "明天天气怎么样"
  → 查工作记忆: 上一轮是"北京行程规划"
  → LLM 判断: 无关 → 清旧工作记忆 → 新任务 → 拆 1 步 → 简单任务
```

**执行模式：**

```
简单任务（< 5 步）：
  用户: "今天天气怎么样"
    → 不展示计划 → LLM 拆解 → 一条 prompt 内完成 → 返回结果

复杂任务（≥ 5 步）：
  用户: "帮我规划北京行程"
    → LLM 拆了 5 步 → 先回复: "我需要做：①查天气 ②订票 ③订酒店 ④规划景点 ⑤查美食。方便确认吗？"
    → 用户: "可以，酒店要便宜的"
    → 系统: "明白，已调整。正在执行..." → 搜长期记忆 → 一把梭执行 → 返回结果
```

---

### 3. 长期记忆（Long-Term Memory）

| 项 | 说明 |
|-----|------|
| **存什么** | 三类：①用户画像 ②用户喜好/偏好 ③历史复杂任务解决流程 |
| **数据来源** | ①"记住"主动记忆（已有） ②对话自动提取偏好（已有） ③复杂任务完成后同步 |
| **存储位置** | PostgreSQL + pgvector |
| **生命周期** | 永久 |
| **作用** | 让 LLM 知道"用户是谁 + 以前怎么解决的" |

**分类存储（加 type 字段区分）：**

```sql
ALTER TABLE long_term_memories ADD COLUMN type VARCHAR(32) DEFAULT 'profile';
-- 'profile'   = 用户画像（我不吃辣、在成都工作）
-- 'preference' = 用户喜好（喜欢日料、喜欢周杰伦）
-- 'workflow'   = 历史复杂任务流程
```

**complex 任务完成后的存储时机：**

```
复杂任务全部步骤执行完毕
  → 工作记忆 → 同步到长期记忆:
      type = 'workflow'
      fact = "北京行程规划: ①查天气→②订票→③订酒店→④规划景点→⑤查美食"
      embedding = EmbeddingService.embed(fact)
```

**Prompt 注入规则：**

```
简单任务（< 5 步）：
  仅注入用户画像 + 喜好（已有的 buildLongTermContext）

复杂任务（≥ 5 步）：
  注入用户画像 + 相似历史工作流，LLM 参考历史流程来做拆解
```

**Prompt 格式：**

```
用户画像：不吃辣、在成都工作、喜欢日本料理

相似历史任务：北京行程规划（①查天气→②订票→③订酒店→④规划景点→⑤查美食），可供参考。
```

---

## 三、消息合并（处理用户追加）

### 问题

```
t=0s   用户: "帮我规划北京行程"
t=1s   开始处理（LLM 拆解 + 调 Tool，约 10 秒）
t=3s   用户追加: "酒店要便宜的"
t=10s  第一轮完成 → 返回结果（不含便宜酒店）→ 用户收到错误结果
t=10s  处理追加消息 → 重新订酒店 → 用户收到第二条修正结果
```

用户收到两条消息，体验差且第一条是废的。

### 解决：回复前偷看队列

**不等待、不增加延迟**。正常处理，回复前检查同用户队列：

```
消息A "帮我规划北京行程"
  → 立即开始处理（不等）
  → LLM 拆解 → 调 Tool → 执行完毕
  → 准备回复前：
    case 1: 队列无同用户新消息 → 直接回复（零额外延迟）
    case 2: 队列有同用户新消息 "酒店要便宜的"
            → 丢弃A的结果
            → 合并: A的完整上下文 + B的追加
            → 重新调一次 LLM
            → 返回最终正确结果
```

**效果**：

| 场景 | 延迟 | LLM 调用次数 |
|------|------|:--:|
| 无追加（大多数情况） | 不变 | 不变 |
| 有追加 | 多一次 LLM 调用 | +1 |

---

## 四、存储汇总

| 记忆类型 | 存储 | Key/表 | TTL |
|----------|------|--------|-----|
| 短期记忆 | Redis | `chat:{userId}:msgs` | 2h |
| 短期摘要 | Redis | `chat:{userId}:summary` | 2h |
| 工作记忆 | Redis | `task:{userId}:last` | 2h |
| 长期画像 | PG pgvector | `long_term_memories` (type=profile) | 永久 |
| 长期喜好 | PG pgvector | `long_term_memories` (type=preference) | 永久 |
| 长期工作流 | PG pgvector | `long_term_memories` (type=workflow) | 永久 |

**不需要新存储**，工作记忆复用 Redis，长期记忆复用现有 PG pgvector。

---

## 五、PromptBuilder 组装规则

```java
public String buildPrompt(String userId, String query) {
    StringBuilder sb = new StringBuilder();
    sb.append(systemRole());              // 固定角色
    sb.append(lastTaskSection());         // 上一轮任务记录（供 LLM 判断相关性）
    sb.append(longTermProfileSection());  // 用户画像 + 喜好
    sb.append(longTermWorkflowSection()); // 仅复杂任务时，相似历史工作流
    sb.append(shortTermSummary());        // 滚动摘要（如有）
    sb.append(shortTermHistory());        // 最近 20 轮对话
    sb.append(query);                     // 当前用户消息
    return sb.toString();
}
```

每段要么有内容要么空字符串。LLM 不参与"该查哪个记忆"的决策。

---

## 六、实施计划

### Phase A：短期记忆滚动摘要（改造现有 Redis）

- [ ] 新增 `agent.memory.summary.model/url/key` 配置（`qwen2.5:1.5b` @ Ollama）
- [ ] `ConversationStore.append()` 加超限检测 + 摘要触发
- [ ] `PromptBuilder` 接收 summary 字段
- [ ] `ConversationRepository` 新增 `summary` 读写方法

### Phase B：工作记忆

- [ ] 新增 `WorkMemory` record（taskId + description + steps + complexity）
- [ ] 新增 `WorkMemoryStore`（Redis 读写，key: `task:{userId}:last`）
- [ ] `LlmService`：简单任务一把梭；复杂任务先展示计划 → 用户确认 → 再执行
- [ ] 执行完记录到工作记忆；≥5 步同步到长期记忆
- [ ] 消息合并：回复前偷看队列

### Phase C：长期记忆扩展

- [ ] `long_term_memories` 表加 `type` 字段
- [ ] `workflow` 类型的存储与检索
- [ ] `PromptBuilder` 按 type 分类注入

### Phase D：RAG 知识库（待定）

- [ ] 文档上传 → 解析 → 分块 → 向量化
- [ ] 独立 `type=document` 或单独表

---

## 七、待定问题

- [ ] 简单任务需要对用户确认吗，还是直接执行
- [ ] RAG：个人兴趣知识文档，具体内容和用途
- [ ] 工作记忆的 TTL 是否应该与短期记忆同步过期
