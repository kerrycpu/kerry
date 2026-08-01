package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.ReplySender;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;

import java.io.IOException;
import java.util.Optional;

/**
 * Skill 路由贡献者：填充上下文、规则快路、LLM 提示片段与分发执行。
 */
public interface SkillRouteContributor {

    /**
     * 读取用户 Skill 状态并写入 {@link RouteContext} 构建器。
     *
     * @param userId  用户 ID
     * @param builder 可变上下文构建器
     */
    void enrichContext(String userId, RouteContextBuilder builder);

    /**
     * 规则快路（优先于 LLM）。
     *
     * @param userMessage 用户消息
     * @param ctx         路由上下文
     * @return 命中时返回决策
     */
    Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx);

    /**
     * 贡献 LLM 路由 prompt 中的【当前上下文】段落。
     *
     * @param ctx 路由上下文
     * @return 上下文描述文本
     */
    String contextSection(RouteContext ctx);

    /**
     * 贡献 LLM 路由 prompt 中的【路由规则】段落。
     *
     * @return 规则文本
     */
    String routingRulesSection();

    /**
     * 按路由决策执行 Skill。
     *
     * @param userId   用户 ID
     * @param text     用户消息
     * @param sender   用户回复发送器
     * @param decision 路由决策
     * @return true 表示已处理
     */
    boolean dispatch(String userId, String text, ReplySender sender, RouteDecision decision) throws IOException;

    /**
     * 可变 {@link RouteContext} 构建器。
     */
    final class RouteContextBuilder {
        private String userId = "";
        private String didiSessionState = "IDLE";
        private boolean travelPending;
        private String travelPendingState = "";
        private String travelPendingQuestion = "";
        private String mcdSessionState = RouteContext.MCD_IDLE;
        private String recentMcdOrderId = "";
        private String recentMcdOrderStatus = "";

        /**
         * @param userId 用户 ID
         */
        public void userId(String userId) {
            this.userId = userId == null ? "" : userId;
        }

        /**
         * @param state 滴滴会话状态名
         */
        public void didiSessionState(String state) {
            this.didiSessionState = state == null ? "IDLE" : state;
        }

        /**
         * @param pending           是否有旅游 pending
         * @param state             旅游状态
         * @param supplementQuestion 旅游追问
         */
        public void travelPending(boolean pending, String state, String supplementQuestion) {
            this.travelPending = pending;
            this.travelPendingState = state == null ? "" : state;
            this.travelPendingQuestion = supplementQuestion == null ? "" : supplementQuestion;
        }

        /**
         * @param state 麦当劳会话状态名
         */
        public void mcdSessionState(String state) {
            this.mcdSessionState = state == null ? RouteContext.MCD_IDLE : state;
        }

        /**
         * @param orderId 最近麦当劳订单号
         * @param status  订单状态
         */
        public void recentMcdOrder(String orderId, String status) {
            this.recentMcdOrderId = orderId == null ? "" : orderId;
            this.recentMcdOrderStatus = status == null ? "" : status;
        }

        /**
         * @return 不可变上下文
         */
        public RouteContext build() {
            return new RouteContext(
                    userId,
                    didiSessionState,
                    travelPending,
                    travelPendingState,
                    travelPendingQuestion,
                    mcdSessionState,
                    recentMcdOrderId,
                    recentMcdOrderStatus);
        }
    }
}
