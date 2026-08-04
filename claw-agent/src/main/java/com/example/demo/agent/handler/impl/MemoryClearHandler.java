package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.skill.DomainSessionFacade;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 清空记忆命令处理器。
 *
 * <p>匹配「清空记忆」等指令，清除该用户的短期对话、工作记忆、长期记忆与知识库，便于测试。</p>
 */
@Order(1)
@Component
public class MemoryClearHandler implements MessageHandler {

    private final MemoryService memoryService;
    private final DomainSessionFacade domainSessionFacade;

    /**
     * @param memoryService        记忆门面
     * @param domainSessionFacade  域会话与绑定清理
     */
    public MemoryClearHandler(MemoryService memoryService,
                              DomainSessionFacade domainSessionFacade) {
        this.memoryService = memoryService;
        this.domainSessionFacade = domainSessionFacade;
    }

    @Override
    public boolean matches(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String trimmed = text.trim();
        return "清空记忆".equals(trimmed)
                || "清除记忆".equals(trimmed)
                || "clear memory".equalsIgnoreCase(trimmed)
                || "reset memory".equalsIgnoreCase(trimmed);
    }

    @Override
    public void handle(AgentContext ctx) throws Exception {
        String userId = ctx.getFromUserId();
        MemoryService.ClearMemoryResult result = memoryService.clearUserMemory(userId);
        domainSessionFacade.clearAll(userId);
        ctx.reply(String.format("""
                已清空你的记忆（测试重置）：
                • 短期对话与摘要
                • 工作记忆（上一轮任务）
                • 长期记忆 %d 条
                • 知识库分块 %d 条
                • 滴滴估价暂存
                • 滴滴上下车点暂存
                • 滴滴订单记录
                • 麦当劳订单记录
                • 滴滴 / 麦当劳 / 旅游 / 非遗 Skill 会话
                • 麦当劳账号绑定与 OTP
                """, result.longTermDeleted(), result.knowledgeDeleted()));
    }
}
