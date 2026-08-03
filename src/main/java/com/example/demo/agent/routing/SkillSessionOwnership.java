package com.example.demo.agent.routing;

import com.example.demo.agent.skill.didi.DidiRideSession;

/**
 * 三 Skill 统一的会话归属判定（SSO）。
 *
 * <p>{@code IDLE}/{@code DONE} 不算进行中；Travel 以 pending 为准。
 * Router 与 {@code SkillInvokeService} 必须共用本类，避免定义漂移。</p>
 */
public final class SkillSessionOwnership {

    private SkillSessionOwnership() {
    }

    /**
     * 滴滴会话是否进行中。
     *
     * @param stateName 状态名；可为 null
     * @return true 表示应走续聊/归属裁决
     */
    public static boolean isDidiActive(String stateName) {
        if (stateName == null || stateName.isBlank()) {
            return false;
        }
        return !"IDLE".equals(stateName) && !"DONE".equals(stateName);
    }

    /**
     * 滴滴会话是否进行中。
     *
     * @param state 状态枚举；可为 null
     * @return true 表示进行中
     */
    public static boolean isDidiActive(DidiRideSession.State state) {
        return state != null
                && state != DidiRideSession.State.IDLE
                && state != DidiRideSession.State.DONE;
    }

    /**
     * 麦当劳会话是否进行中。
     *
     * @param stateName 状态名；可为 null
     * @return true 表示进行中
     */
    public static boolean isMcdActive(String stateName) {
        if (stateName == null || stateName.isBlank()) {
            return false;
        }
        return !RouteContext.MCD_IDLE.equals(stateName) && !"DONE".equals(stateName);
    }

    /**
     * 是否存在任一进行中的 Skill 会话。
     *
     * @param ctx 路由上下文
     * @return true 表示至少有一个 Skill 进行中
     */
    public static boolean hasActiveSkillSession(RouteContext ctx) {
        if (ctx == null) {
            return false;
        }
        if (ctx.travelPending() || ctx.culturePending()) {
            return true;
        }
        return isDidiActive(ctx.didiSessionState()) || isMcdActive(ctx.mcdSessionState());
    }
}
