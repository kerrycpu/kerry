package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.skill.resume.ResumeIntent;
import com.example.demo.agent.skill.resume.ResumeWorkflowExecutor;
import com.example.demo.service.reply.ReplySender;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Optional;

/**
 * 一页简历路由贡献者：快路 / LLM 规则 / 分发至 {@link ResumeWorkflowExecutor}。
 *
 * <p>顺序须早于麦当劳/出行：长简历正文常含「订单状态」「打车」「点餐」，
 * 否则会被那些快路抢走。一期无 CONTINUE_RESUME。</p>
 */
@Component
@Order(3)
public class ResumeRouteContributor implements SkillRouteContributor {

    private final ResumeWorkflowExecutor resumeWorkflowExecutor;

    /**
     * @param resumeWorkflowExecutor 简历 Workflow 编排器
     */
    public ResumeRouteContributor(ResumeWorkflowExecutor resumeWorkflowExecutor) {
        this.resumeWorkflowExecutor = resumeWorkflowExecutor;
    }

    @Override
    public void enrichContext(String userId, RouteContextBuilder builder) {
        // 一期无进行中简历会话
    }

    @Override
    public Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx) {
        if (ResumeIntent.looksLikeResumeRequest(userMessage)) {
            return Optional.of(RouteDecision.resume());
        }
        return Optional.empty();
    }

    @Override
    public String contextSection(RouteContext ctx) {
        return "- 简历 Resume：无进行中会话";
    }

    @Override
    public String routingRulesSection() {
        return """
                - resume：生成/优化/压缩/做一页简历；用户粘贴完整简历正文也走 resume
                - 反例：查天气、出行规划、打车点餐 → weather/travel/didi/mcdonalds/chat
                - 仅提到「简历」而无生成/优化、也不是粘贴正文 → 优先 chat，勿轻易 ENTER""";
    }

    @Override
    public boolean dispatch(String userId, String text, ReplySender sender, RouteDecision decision)
            throws IOException {
        if (decision.route() != AgentRoute.RESUME) {
            return false;
        }
        resumeWorkflowExecutor.handle(userId, text, sender);
        return true;
    }
}
