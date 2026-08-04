package com.example.demo.agent.routing.contributor;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.routing.SkillStepCard;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Skill 路由贡献者：填充上下文、硬格式快路、Step Card、LLM 提示与分发。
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
     * 规则快路（无 active 会话时用于 ENTER；active 时不走本方法的语义续聊）。
     *
     * @param userMessage 用户消息
     * @param ctx         路由上下文
     * @return 命中时返回决策
     */
    Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx);

    /**
     * 硬格式续聊快路（LLM-First 方案 B 唯一 active 规则例外：手机号/OTP/Token）。
     *
     * <p>禁止在此做「取消/确认/外送/地名」等语义 CONTINUE。</p>
     *
     * @param userMessage 用户消息
     * @param ctx         路由上下文
     * @return 命中时返回 continue_* 决策
     */
    default Optional<RouteDecision> tryContinueFastRoute(String userMessage, RouteContext ctx) {
        return Optional.empty();
    }

    /**
     * 当前进行中步骤的自描述（供 LLM-First 路由）。
     *
     * @param ctx 路由上下文
     * @return Step Cards；无进行中步骤时 empty list
     */
    default List<SkillStepCard> stepCards(RouteContext ctx) {
        return List.of();
    }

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
        private String didiOrigin = "";
        private String didiDestination = "";
        private String didiCity = "";
        private boolean travelPending;
        private String travelPendingState = "";
        private String travelPendingQuestion = "";
        private String mcdSessionState = RouteContext.MCD_IDLE;
        private String recentMcdOrderId = "";
        private String recentMcdOrderStatus = "";
        private String recentDidiOrderId = "";
        private String recentDidiOrderStatus = "";
        private boolean culturePending;
        private String culturePendingState = "";
        private String culturePendingQuestion = "";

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
         * @param origin      出发地
         * @param destination 目的地
         * @param city        城市
         */
        public void didiRoute(String origin, String destination, String city) {
            this.didiOrigin = origin == null ? "" : origin;
            this.didiDestination = destination == null ? "" : destination;
            this.didiCity = city == null ? "" : city;
        }

        /**
         * @param pending            是否有旅游 pending
         * @param state              旅游状态
         * @param supplementQuestion 旅游追问
         */
        public void travelPending(boolean pending, String state, String supplementQuestion) {
            this.travelPending = pending;
            this.travelPendingState = state == null ? "" : state;
            this.travelPendingQuestion = supplementQuestion == null ? "" : supplementQuestion;
        }

        /**
         * @param pending            是否有非遗 Culture pending
         * @param state              Culture 状态
         * @param supplementQuestion Culture 追问
         */
        public void culturePending(boolean pending, String state, String supplementQuestion) {
            this.culturePending = pending;
            this.culturePendingState = state == null ? "" : state;
            this.culturePendingQuestion = supplementQuestion == null ? "" : supplementQuestion;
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
         * @param orderId 最近可取消滴滴订单号
         * @param status  订单状态
         */
        public void recentDidiOrder(String orderId, String status) {
            this.recentDidiOrderId = orderId == null ? "" : orderId;
            this.recentDidiOrderStatus = status == null ? "" : status;
        }

        /**
         * @return 不可变上下文
         */
        public RouteContext build() {
            return new RouteContext(
                    userId,
                    didiSessionState,
                    didiOrigin,
                    didiDestination,
                    didiCity,
                    travelPending,
                    travelPendingState,
                    travelPendingQuestion,
                    mcdSessionState,
                    recentMcdOrderId,
                    recentMcdOrderStatus,
                    recentDidiOrderId,
                    recentDidiOrderStatus,
                    culturePending,
                    culturePendingState,
                    culturePendingQuestion);
        }
    }
}
