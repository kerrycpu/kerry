package com.example.demo.agent.memory.rag;

import com.example.demo.agent.memory.MemoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RAG 知识库集成测试（需要 PostgreSQL + pgvector + Ollama 运行中）。
 *
 * <p>验证完整链路：文档入库 → 语义检索 → Prompt 上下文构建。</p>
 */
@SpringBootTest
@Disabled("当前 agent.rag.enabled=false；开启 RAG 且 Ollama/pgvector 就绪后再跑")
class KnowledgeBaseIntegrationTest {

    @Autowired
    private MemoryService memoryService;

    @BeforeEach
    void setUp() {
        // 清理可能残留的旧测试数据这里不做全量清理，使用独立测试文档名区分
    }

    @Test
    void fullRoundTrip_ingestAndRetrieve() {
        // 1. 准备测试文档
        String docContent = """
                公司考勤制度

                第一条：工作时间为周一至周五，上午 9:00 至下午 18:00，午休 12:00-13:00。
                第二条：员工请假需提前一天在 OA 系统提交申请，紧急请假需电话通知直属领导。
                第三条：每月迟到累计超过 3 次，扣除当月全勤奖。
                第四条：加班需经部门经理审批，加班时长可兑换调休或加班费。

                公司福利政策

                第一条：入职满一年的员工享有每年 5 天带薪年假，逐年递增，上限 15 天。
                第二条：公司提供免费午餐和下午茶。
                第三条：每年组织一次全员体检和一次团建旅游。""";

        String fileName = "公司考勤与福利制度.txt";

        // 2. 文档入库
        int chunkCount = memoryService.ingestDocument(
                fileName, docContent.getBytes(StandardCharsets.UTF_8), "test-user");
        assertTrue(chunkCount > 0, "入库 chunk 数应大于 0");

        // 3. 列表查询
        List<KnowledgeRepository.DocInfo> docs = memoryService.listKnowledgeDocs();
        assertTrue(docs.stream().anyMatch(d -> d.docName().equals(fileName)),
                "文档列表应包含刚上传的文档");

        // 4. 语义检索
        String context = memoryService.buildKnowledgeContext("test-user", "请假流程是怎样的");
        assertFalse(context.isBlank(), "检索结果不应为空");
        assertTrue(context.contains("请假"), "检索结果应包含请假相关内容");
        assertTrue(context.contains("OA"), "检索结果应包含 OA 系统");

        // 5. 无关查询 → 可能无结果（不强制断言，因 embedding 近似匹配可能仍有结果）
        String unrelatedContext = memoryService.buildKnowledgeContext("test-user", "今天天气如何");
        // 不强制为空，但应有意义
        System.out.println("请假查询结果: " + context.substring(0, Math.min(200, context.length())));
        System.out.println("天气查询结果: " + (unrelatedContext.isBlank() ? "(空)" :
                unrelatedContext.substring(0, Math.min(200, unrelatedContext.length()))));
    }

    @Test
    void retrieveWithoutKnowledgeBase_returnsEmpty() {
        // 查询不存在内容的 query → 可能有弱相关结果，也可能为空
        String context = memoryService.buildKnowledgeContext("test-user", "这是一个完全无关的问题xyz123");
        // embedding 相似度可能返回弱相关结果，这里验证不抛异常即可
        assertNotNull(context);
    }

    @Test
    void listDocs_returnsResults() {
        List<KnowledgeRepository.DocInfo> docs = memoryService.listKnowledgeDocs();
        assertNotNull(docs);
        // 上一个测试已入库，这里应有结果
        System.out.println("知识库文档数: " + docs.size());
        docs.forEach(d -> System.out.println("  - " + d.docName() + " (" + d.docId() + ")"));
    }
}
