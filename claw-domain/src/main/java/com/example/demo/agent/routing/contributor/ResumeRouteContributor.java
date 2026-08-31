package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.skill.resume.ResumeIntent;
import com.example.demo.agent.skill.resume.ResumeWorkflowGraph;
import com.example.demo.service.reply.ReplySender;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Optional;

/**
 * 一页简历路由贡献者：快路 / LLM 规则 / 分发至 {@link ResumeWorkflowGraph}。
 *
 * <p>顺序须早于麦当劳/出行：长简历正文常含「订单状态」「打车」「点餐」，
 * 否则会被那些快路抢走。生成成功后保留会话草稿，短修订走同一 Workflow。</p>
 */
@Component
@Order(3)
public class ResumeRouteContributor implements SkillRouteContributor {

    private final ResumeWorkflowGraph resumeWorkflowGraph;
    private final ContextMemory contextMemory;

    /**
     * @param resumeWorkflowGraph 简历 Workflow 图
     * @param contextMemory       读取上一版简历草稿
     */
    public ResumeRouteContributor(
            ResumeWorkflowGraph resumeWorkflowGraph, ContextMemory contextMemory) {
        this.resumeWorkflowGraph = resumeWorkflowGraph;
        this.contextMemory = contextMemory;
    }

    @Override
    public void enrichContext(String userId, RouteContextBuilder builder) {
        // 草稿只用于快路与 LLM 规则文案，不写入 RouteContext 字段
    }

    @Override
    public Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx) {
        if (ResumeIntent.looksLikeResumeRequest(userMessage)) {
            return Optional.of(RouteDecision.resume());
        }
        if (ctx != null && contextMemory.hasResumeDraft(ctx.userId())
                && (ResumeIntent.looksLikeResumeRevision(userMessage)
                || ResumeIntent.looksLikeResumePhotoMessage(userMessage))) {
            return Optional.of(RouteDecision.resume());
        }
        return Optional.empty();
    }

    @Override
    public String contextSection(RouteContext ctx) {
        if (ctx != null && contextMemory.hasResumeDraft(ctx.userId())) {
            return "- 简历 Resume：有上一版草稿。用户说改技能/分段/教育、或发证件照贴头像 → resume，不要当闲聊";
        }
        return "- 简历 Resume：无进行中会话";
    }

    @Override
    public String routingRulesSection() {
        return """
                - resume：生成/优化/压缩/做一页简历；用户粘贴完整简历正文也走 resume
                - 有上一版草稿时：改专业技能、分段、教育背景、去掉重复、发证件照贴头像 → resume
                - 反例：查天气、出行规划、打车点餐 → weather/travel/didi/mcdonalds/chat
                - 仅提到「简历」而无生成/优化/修改、也不是粘贴正文 → 优先 chat，勿轻易 ENTER""";
    }

    @Override
    public boolean dispatch(String userId, String text, ReplySender sender, RouteDecision decision)
            throws IOException {
        if (decision.route() != AgentRoute.RESUME) {
            return false;
        }
        resumeWorkflowGraph.invoke(userId, text, sender);
        return true;
    }
}
