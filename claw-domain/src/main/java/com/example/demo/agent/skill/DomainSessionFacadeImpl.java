package com.example.demo.agent.skill;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.McDonaldsBindOtpStore;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.routing.AgentMessageRouter;
import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.skill.culture.CultureTaskStore;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.skill.didi.DidiSkillExecutor;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSessionStore;
import com.example.demo.agent.skill.travel.TravelTaskStore;
import com.example.demo.service.reply.ReplySender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 域会话清理与滴滴规则兜底实现（随域代码迁入 claw-domain）。
 */
@Slf4j
@Component
public class DomainSessionFacadeImpl implements DomainSessionFacade {

    private final SkillExecutor skillExecutor;
    private final TravelTaskStore travelTaskStore;
    private final CultureTaskStore cultureTaskStore;
    private final DidiRideSessionStore didiRideSessionStore;
    private final McDonaldsSessionStore mcdSessionStore;
    private final McDonaldsUserBindingStore mcdBindingStore;
    private final McDonaldsBindOtpStore mcdBindOtpStore;
    private final ContextMemory contextMemory;
    private final DidiSkillExecutor didiSkillExecutor;

    /**
     * @param skillExecutor         通用 Skill 执行器（清 travel pending）
     * @param travelTaskStore       Travel 任务
     * @param cultureTaskStore      Culture 任务
     * @param didiRideSessionStore  滴滴会话
     * @param mcdSessionStore       麦当劳会话
     * @param mcdBindingStore       麦当劳绑定
     * @param mcdBindOtpStore       麦当劳 OTP
     * @param contextMemory         滴滴估价等暂存
     * @param didiSkillExecutor     滴滴规则兜底
     */
    public DomainSessionFacadeImpl(
            SkillExecutor skillExecutor,
            TravelTaskStore travelTaskStore,
            CultureTaskStore cultureTaskStore,
            DidiRideSessionStore didiRideSessionStore,
            McDonaldsSessionStore mcdSessionStore,
            McDonaldsUserBindingStore mcdBindingStore,
            McDonaldsBindOtpStore mcdBindOtpStore,
            ContextMemory contextMemory,
            DidiSkillExecutor didiSkillExecutor) {
        this.skillExecutor = skillExecutor;
        this.travelTaskStore = travelTaskStore;
        this.cultureTaskStore = cultureTaskStore;
        this.didiRideSessionStore = didiRideSessionStore;
        this.mcdSessionStore = mcdSessionStore;
        this.mcdBindingStore = mcdBindingStore;
        this.mcdBindOtpStore = mcdBindOtpStore;
        this.contextMemory = contextMemory;
        this.didiSkillExecutor = didiSkillExecutor;
    }

    @Override
    public void applyRouteClearFlags(String userId, RouteDecision decision) {
        RouteDecision safe = AgentMessageRouter.sanitizeClearFlags(decision);
        if (safe.clearTravelPending()) {
            skillExecutor.clearPending(userId);
            travelTaskStore.clear(userId);
            log.info("已清除旅游 Skill pending userId={}", userId);
        }
        if (safe.clearDidiSession()) {
            didiRideSessionStore.clear(userId);
            contextMemory.clearPendingDidiRide(userId);
            contextMemory.clearPendingDidiLocation(userId);
            log.info("已清除滴滴 Skill 会话 userId={}", userId);
        }
        if (safe.clearMcdSession()) {
            mcdSessionStore.clear(userId);
            log.info("已清除麦当劳 Skill 会话 userId={}", userId);
        }
        if (safe.route() == AgentRoute.TRAVEL
                || safe.route() == AgentRoute.DIDI
                || safe.route() == AgentRoute.MCDONALDS) {
            cultureTaskStore.clear(userId);
        }
    }

    @Override
    public void clearAll(String userId) {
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
    }

    @Override
    public boolean tryDidiRuleFallback(String userId, String text, ReplySender sender) throws IOException {
        return didiSkillExecutor.tryHandleRuleBased(userId, text, sender);
    }
}
