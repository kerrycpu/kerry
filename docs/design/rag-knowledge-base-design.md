# RAG 知识库检索增强设计

## 1. 背景

### 当前状况
项目已具备完整的记忆体系（短期对话 + 工作记忆 + 长期记忆），但缺少对企业文档和个人知识库的检索支持。用户无法上传文档并基于文档内容提问。

### 已有基础
- **Embedding 服务**：`EmbeddingService`，通过 Ollama `nomic-embed-text` 生成向量
- **向量存储**：PostgreSQL + pgvector，表 `long_term_memories`
- **文档解析依赖**：PDFBox 3.0.3、POI 5.3.0 已在 pom.xml
- **Prompt 注入点**：`PromptBuilder.buildPrompt()` 已有长期记忆注入逻辑

### 预期结果
- 用户可上传文档（PDF/DOCX/TXT），自动解析分块入库
- 每次对话自动检索相关知识库内容，注入 Prompt 增强回答
- 支持聊天上传和 REST API 上传两种方式
- 预留 Rerank 扩展点，以后可插入专用精排模型

---

## 2. 需求

### 功能需求
| 编号 | 功能 | 说明 |
|------|------|------|
| F1 | 文档上传 | 支持 PDF、DOCX、TXT |
| F2 | 自动解析分块 | 上传后自动解析文本、分块、向量化、入库 |
| F3 | 语义检索 | 每次用户提问自动检索相关知识块 |
| F4 | Prompt 注入 | 检索结果注入系统 prompt，供 LLM 参考 |
| F5 | 聊天上传 | 用户在微信中发文件自动入库 |
| F6 | API 上传 | REST API 支持批量导入 |
| F7 | 文档管理 | 查看已上传文档列表、删除文档 |

### 检索策略
- 每次用户提问都做语义检索（不做按需判断）
- 粗检索 top-8，直接注入 Prompt，不做 Rerank
- 预留 `RerankService` 接口，以后可插入专用精排模型

### 非功能需求
- 分块大小：500 字/块，50 字重叠
- 检索上限：8 条
- 支持全局知识库（所有用户共享）和用户私有文档

---

## 3. 架构设计

### 整体架构

```
文件上传（聊天/API）
    │
    ▼
┌──────────────────────────────────┐
│       RAG 知识库层 (新增)          │
│                                  │
│  KnowledgeBaseService (门面)      │
│    ├── DocumentParserService      │  ← LangChain4j DocumentLoader + TextSplitter
│    ├── EmbeddingService (复用)     │  ← 现有 Ollama embedding
│    ├── KnowledgeRepository        │  ← pgvector 新表 knowledge_chunks
│    └── RerankService (预留接口)    │  ← 以后可插入精排模型
│                                  │
└──────────────┬───────────────────┘
               ▼
┌──────────────────────────────────┐
│        PromptBuilder (改造)       │
│  + 知识库上下文注入               │
│  排在系统规则之后、长期记忆之前    │
└──────────────────────────────────┘
```

### 数据流

**写入流**：
```
文件字节流
  → LangChain4j ApachePdfBox/ApachePoi DocumentParser → Document 对象
  → LangChain4j DocumentByParagraphSplitter (500字/块, 50字重叠) → List<TextSegment>
  → EmbeddingService.embed() 逐块向量化
  → KnowledgeRepository.batchInsert() → knowledge_chunks 表
```

**检索流**：
```
用户 query
  → EmbeddingService.embed(query)
  → KnowledgeRepository.searchSimilar(userId|null, vector, limit=8)
  → 按余弦距离排序返回
  → PromptBuilder 格式化为上下文块
```

### Prompt 注入格式

```
你是柯政，一个智能助手。

当前日期时间：...（Asia/Shanghai）

规则：
...

[知识库参考]
以下是与用户问题相关的知识库内容，请参考这些内容回答问题：
---
文档《员工手册》：
考勤制度：工作日为周一至周五，上班时间 9:00-18:00...
---
文档《产品说明》：
产品A 支持 1080P 高清输出，续航 8 小时...
---

用户画像：不吃辣、在成都工作...

对话摘要：...
对话历史：...
用户消息：...
```

---

## 4. 技术决策

| 决策 | 选择 | 原因 |
|------|------|------|
| 文档解析 | LangChain4j `DocumentParser` | 简历加分，API 简洁，统一抽象 |
| 文本分块 | LangChain4j `DocumentByParagraphSplitter` | 标准分段策略，带重叠窗口 |
| 向量存储 | 新建独立表 `knowledge_chunks` | 与用户长期记忆分离，独立管理 |
| Embedding | 复用现有 `EmbeddingService` | 保持 API 统一，Ollama 不变 |
| 检索 | 手动 SQL（pgvector `<=>` 运算符） | 逻辑简单，无需额外抽象层 |
| Rerank | 暂不加，预留接口 | LLM 做 rerank 逻辑矛盾，专用模型运维成本高；8 条 chunk LLM 能自行甄别 |
| LangChain4j 深度 | 仅用 DocumentParser/TextSplitter | 不过度引入抽象，核心逻辑自己控 |

### 为何不用 LangChain4j 全套 RAG

LangChain4j 提供了 `EmbeddingStore`、`ContentRetriever`、`RetrievalAugmentor` 等完整抽象，但：
- 检索逻辑非常简单（一条 SQL），不需要抽象层
- 过度抽象增加调试难度
- 现有 `EmbeddingService` 和 pgvector 已经很成熟
- 只取文档解析/分块这两个纯工具组件，性价比最高

---

## 5. 实施计划

### Phase 1：基础设施（pom.xml + 配置 + 数据库）

- [ ] `pom.xml`：新增 LangChain4j 依赖
- [ ] `application.properties`：新增 RAG 配置项
- [ ] `schema-knowledge.sql`：knowledge_chunks 建表 DDL
- [ ] 验证依赖下载、表创建成功

### Phase 2：数据层（KnowledgeRepository + 实体）

- [ ] `KnowledgeChunk.java`：分块 record
- [ ] `KnowledgeRepository.java`：pgvector CRUD + 语义检索

### Phase 3：文档解析（DocumentParserService）

- [ ] `DocumentParserService.java`：LangChain4j 解析 + 分块
- [ ] 支持 PDF、DOCX、TXT

### Phase 4：检索门面（KnowledgeBaseService + RerankService）

- [ ] `RerankService.java`：预留接口（当前为直通实现）
- [ ] `KnowledgeBaseService.java`：写入 + 检索门面


### Phase 5：Prompt 集成

- [ ] `PromptBuilder.java`：注入知识库上下文
- [ ] 确保上下文块格式正确

### Phase 6：上传入口

- [ ] `ChatHandler.java`：聊天文件上传自动入库
- [ ] `KnowledgeController.java`：REST API（上传/列表/删除）

### Phase 7：测试

- [ ] `DocumentParserServiceTest.java`
- [ ] `KnowledgeBaseServiceTest.java`
- [ ] `KnowledgeRepositoryTest.java`

---

## 6. 数据库设计

```sql
CREATE TABLE IF NOT EXISTS knowledge_chunks (
    id           BIGSERIAL PRIMARY KEY,
    doc_id       VARCHAR(64) NOT NULL,
    doc_name     VARCHAR(512) NOT NULL,
    chunk_index  INT NOT NULL,
    content      TEXT NOT NULL,
    embedding    VECTOR(768) NOT NULL,
    user_id      VARCHAR(64),
    created_at   TIMESTAMP DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_knowledge_chunks_doc_id
    ON knowledge_chunks(doc_id);

CREATE INDEX IF NOT EXISTS idx_knowledge_chunks_embedding
    ON knowledge_chunks USING ivfflat (embedding vector_cosine_ops)
    WITH (lists = 100);
```

### 字段说明

| 字段 | 说明 |
|------|------|
| `doc_id` | 文档唯一标识（UUID），一个文档对应多个 chunk |
| `doc_name` | 原始文件名，用于 Prompt 引用标注 |
| `chunk_index` | 分块序号，0-based |
| `content` | 分块文本 |
| `embedding` | 768 维向量（nomic-embed-text） |
| `user_id` | NULL = 全局知识库；有值 = 用户私有文档 |

---

## 7. 配置项

```properties
# RAG 知识库
agent.rag.enabled=true
agent.rag.chunk.max-chars=500
agent.rag.chunk.overlap-chars=50
agent.rag.retrieval.max-results=8
```

---

## 8. 风险与后续扩展

### 风险
- **分块质量**：段落分割可能切断语义完整段落，需观察实际效果
- **向量维度**：nomic-embed-text 固定 768 维，换模型需重建表
- **大文件**：超大文档（>100 页）解析耗时长，可能需异步处理

### 后续扩展
- **Rerank**：`RerankService` 接口已留好，可插入 BGE-Reranker sidecar
- **混合检索**：关键词 BM25 + 向量语义混合检索
- **文档更新**：同 doc_id 替换 chunks
- **OCR**：图片 PDF 的文字识别
- **多模态**：图片知识库检索
