package com.example.demo.agent.routing.contributor;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.pending.PendingImage;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.routing.SkillStepCard;
import com.example.demo.agent.skill.culture.CultureCapabilityExecutor;
import com.example.demo.agent.skill.culture.CultureTaskStore;
import com.example.demo.agent.CapabilityPrefsStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 非遗文化路由贡献者：Capability 路径（讲解 / 识图）。
 */
@Component
@Order(25)
public class CultureRouteContributor implements SkillRouteContributor {

    private final CultureTaskStore cultureTaskStore;
    private final CultureCapabilityExecutor cultureCapabilityExecutor;
    private final ContextMemory contextMemory;
    private final CapabilityPrefsStore capabilityPrefsStore;
    private final boolean capabilityPath;

    /**
     * @param cultureTaskStore           Culture 任务上下文
     * @param cultureCapabilityExecutor  执行器
     * @param contextMemory              取 pending 图描述
     * @param capabilityPath             是否启用 Culture 路径
     */
    public CultureRouteContributor(
            CultureTaskStore cultureTaskStore,
            CultureCapabilityExecutor cultureCapabilityExecutor,
            ContextMemory contextMemory,
            CapabilityPrefsStore capabilityPrefsStore,
            @Value("${agent.culture.capability-path:true}") boolean capabilityPath) {
        this.cultureTaskStore = cultureTaskStore;
        this.cultureCapabilityExecutor = cultureCapabilityExecutor;
        this.contextMemory = contextMemory;
        this.capabilityPrefsStore = capabilityPrefsStore;
        this.capabilityPath = capabilityPath;
    }

    @Override
    public void enrichContext(String userId, RouteContextBuilder builder) {
        if (cultureTaskStore.hasActive(userId)) {
            cultureTaskStore.get(userId).ifPresentOrElse(
                    ctx -> {
                        String ask = ctx.pendingAsk();
                        builder.culturePending(true,
                                ask.isBlank() ? "ACTIVE" : ask,
                                ask.isBlank()
                                        ? ("继续了解「" + (ctx.topic().isBlank() ? "非遗" : ctx.topic()) + "」或换话题")
                                        : "请告诉我你想了解的非遗或传统文化主题");
                    },
                    () -> builder.culturePending(false, "", ""));
            return;
        }
        builder.culturePending(false, "", "");
    }

    @Override
    public Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx) {
        if (!capabilityPath || ctx.culturePending()) {
            return Optional.empty();
        }
        String m = userMessage == null ? "" : userMessage;
        if (looksLikeCultureIntent(m)) {
            return Optional.of(RouteDecision.culture());
        }
        return Optional.empty();
    }

    @Override
    public Optional<RouteDecision> tryContinueFastRoute(String userMessage, RouteContext ctx) {
        return Optional.empty();
    }

    @Override
    public List<SkillStepCard> stepCards(RouteContext ctx) {
        if (!ctx.culturePending()) {
            return List.of();
        }
        String state = ctx.culturePendingState() == null ? "" : ctx.culturePendingState();
        String waiting = ctx.culturePendingQuestion() == null || ctx.culturePendingQuestion().isBlank()
                ? "继续非遗话题，或换打车/出行"
                : ctx.culturePendingQuestion();
        return List.of(new SkillStepCard(
                "culture",
                state.isBlank() ? "PENDING" : state,
                waiting,
                List.of("苏绣", "京剧脸谱", "剪纸", "讲讲敦煌"),
                List.of("快车", "国庆北京5天", "点个巨无霸"),
                List.of("explain", "identify", "abort")));
    }

    @Override
    public String contextSection(RouteContext ctx) {
        return "- 非遗 Culture 待处理：" + ctx.culturePending() + "\n"
                + "- 非遗状态：" + blankToDash(ctx.culturePendingState()) + "\n"
                + "- 非遗上轮追问：" + blankToDash(ctx.culturePendingQuestion());
    }

    @Override
    public String routingRulesSection() {
        return """
                - culture：非遗/传统文化讲解、戏曲脸谱剪纸刺绣等知识；图文问「这是什么」且像文物民俗
                - continue_culture：仅当用户在回答非遗追问，或紧随识图讲解的短追问
                - 纯行程车票天气 → travel/chat；打车点餐 → didi/mcdonalds
                - 反例：「国庆北京5天」→ travel；「介绍苏绣」→ culture""";
    }

    @Override
    public boolean dispatch(String userId, String text, ReplySender sender, RouteDecision decision)
            throws IOException {
        if (!capabilityPath) {
            return false;
        }
        if (capabilityPrefsStore.getDisabledSkills(userId).contains("culture")) {
            sender.sendText(userId, "\u975e\u9057\u76f8\u5173\u80fd\u529b\u672a\u5f00\u542f\uff0c\u8bf7\u5728\u80fd\u529b\u603b\u89c8\u4e2d\u5f00\u542f\u540e\u4f7f\u7528\u3002");
            return true;
        }
        return switch (decision.route()) {
            case CULTURE, CONTINUE_CULTURE -> {
                String visualDesc = resolveVisualDesc(userId);
                yield cultureCapabilityExecutor.handle(userId, text, visualDesc, sender);
            }
            default -> false;
        };
    }

    private String resolveVisualDesc(String userId) {
        return cultureTaskStore.get(userId)
                .map(c -> c.lastVisualDesc())
                .filter(s -> !s.isBlank())
                .orElseGet(() -> {
                    List<PendingImage> pending = contextMemory.takeAllPendingImages(userId);
                    if (pending == null || pending.isEmpty()) {
                        return "";
                    }
                    return pending.stream()
                            .map(PendingImage::visualDesc)
                            .filter(s -> s != null && !s.isBlank())
                            .collect(Collectors.joining("\n"));
                });
    }

    static boolean looksLikeCultureIntent(String m) {
        if (m == null || m.isBlank()) {
            return false;
        }
        return m.contains("非遗") || m.contains("苏绣") || m.contains("剪纸")
                || m.contains("脸谱") || m.contains("京剧") || m.contains("敦煌")
                || m.contains("青花瓷") || m.contains("传统文化") || m.contains("文化遗产")
                || ((m.contains("介绍") || m.contains("讲讲") || m.contains("什么是"))
                && (m.contains("绣") || m.contains("戏") || m.contains("文化")
                || m.contains("瓷") || m.contains("雕") || m.contains("年画")));
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }
}
