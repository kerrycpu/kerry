package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.memory.McDonaldsBindOtpStore;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.skill.SkillExecutor;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSessionStore;
import com.example.demo.agent.skill.travel.TravelTaskStore;
import com.example.demo.agent.skill.culture.CultureTaskStore;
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
    private final ContextMemory contextMemory;
    private final DidiRideSessionStore didiRideSessionStore;
    private final SkillExecutor skillExecutor;
    private final McDonaldsSessionStore mcdSessionStore;
    private final McDonaldsUserBindingStore mcdBindingStore;
    private final McDonaldsBindOtpStore mcdBindOtpStore;
    private final TravelTaskStore travelTaskStore;
    private final CultureTaskStore cultureTaskStore;

    /**
     * @param memoryService         记忆门面
     * @param contextMemory         会话暂存（滴滴估价等）
     * @param didiRideSessionStore  滴滴 Skill 会话
     * @param skillExecutor         旅游 Skill 执行器
     * @param mcdSessionStore       麦当劳 Skill 会话
     * @param mcdBindingStore       麦当劳账号绑定
     * @param mcdBindOtpStore       麦当劳绑定 OTP
     * @param travelTaskStore       Travel Capability 任务
     * @param cultureTaskStore      Culture Capability 任务
     */
    public MemoryClearHandler(MemoryService memoryService, ContextMemory contextMemory,
                            DidiRideSessionStore didiRideSessionStore,
                            SkillExecutor skillExecutor,
                            McDonaldsSessionStore mcdSessionStore,
                            McDonaldsUserBindingStore mcdBindingStore,
                            McDonaldsBindOtpStore mcdBindOtpStore,
                            TravelTaskStore travelTaskStore,
                            CultureTaskStore cultureTaskStore) {
        this.memoryService = memoryService;
        this.contextMemory = contextMemory;
        this.didiRideSessionStore = didiRideSessionStore;
        this.skillExecutor = skillExecutor;
        this.mcdSessionStore = mcdSessionStore;
        this.mcdBindingStore = mcdBindingStore;
        this.mcdBindOtpStore = mcdBindOtpStore;
        this.travelTaskStore = travelTaskStore;
        this.cultureTaskStore = cultureTaskStore;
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
        contextMemory.clearPendingDidiRide(userId);
        contextMemory.clearPendingDidiLocation(userId);
        contextMemory.clearDidiOrders(userId);
        contextMemory.clearMcDonaldsOrders(userId);
        didiRideSessionStore.clear(userId);
        skillExecutor.clearPending(userId);
        travelTaskStore.clear(userId);
        cultureTaskStore.clear(userId);
        mcdSessionStore.clear(userId);
        mcdBindingStore.clear(userId);
        mcdBindOtpStore.clearByUserId(userId);
        ctx.reply(String.format("""
                已清空你的记忆（测试重置）：
                • 短期对话与摘要
                • 工作记忆（上一轮任务）
                • 长期记忆 %d 条
                • 知识库分块 %d 条
                • 滴滴估价暂存
                • 滴滴上下车点暂存
                • 滴滴订单记录
                • 滴滴 Skill 会话
                • 旅游 Skill 待处理
                • 非遗 Culture 任务
                • 麦当劳 Skill 会话
                • 麦当劳账号绑定（手机号 + Token）

                可以重新开始测试了。""",
                result.longTermDeleted(), result.knowledgeDeleted()));
    }
}
