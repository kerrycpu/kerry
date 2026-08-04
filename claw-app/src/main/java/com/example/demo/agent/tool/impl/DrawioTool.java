package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.agent.tool.support.OutboundImageSupport;
import com.example.demo.agent.tool.support.OutboundReplySupport;
import com.example.demo.service.drawio.DrawioMcpClient;
import com.example.demo.service.drawio.MermaidFromDescription;
import com.example.demo.service.drawio.MermaidRenderService;
import com.example.demo.service.reply.ReplyService;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * 图表生成 Tool：Mermaid → 渲染图片发到微信。
 *
 * <p>不在 Tool 内二次调用 LLM；优先使用调用方传入的 {@code mermaid}，
 * 否则本地解析 {@code description} 中的步骤链。渲染默认异步以缩短等待。</p>
 */
@Slf4j
@Component
public class DrawioTool implements Tool {

    private final DrawioMcpClient mcpClient;
    private final MermaidRenderService mermaidRenderService;
    private final ContextMemory contextMemory;
    private final ReplyService replyService;
    private final Executor imageOutboundExecutor;
    private final ObjectMapper objectMapper;
    private final String replyMode;
    private final boolean asyncEnabled;

    /**
     * @param mcpClient              Draw.io MCP（search / 可选编辑链接）
     * @param mermaidRenderService   Mermaid → 图片字节
     * @param contextMemory          会话暂存与 reply client
     * @param replyService           延迟文字回复
     * @param imageOutboundExecutor  异步发图线程池
     * @param objectMapper           JSON 构建
     * @param replyMode              image | link | both
     * @param asyncEnabled           是否异步渲染发图
     */
    public DrawioTool(
            DrawioMcpClient mcpClient,
            MermaidRenderService mermaidRenderService,
            ContextMemory contextMemory,
            ReplyService replyService,
            @Qualifier("imageGenTaskExecutor") Executor imageOutboundExecutor,
            ObjectMapper objectMapper,
            @Value("${drawio.reply-mode:image}") String replyMode,
            @Value("${drawio.async.enabled:true}") boolean asyncEnabled) {
        this.mcpClient = mcpClient;
        this.mermaidRenderService = mermaidRenderService;
        this.contextMemory = contextMemory;
        this.replyService = replyService;
        this.imageOutboundExecutor = imageOutboundExecutor;
        this.objectMapper = objectMapper;
        this.replyMode = replyMode == null ? "image" : replyMode.toLowerCase(Locale.ROOT);
        this.asyncEnabled = asyncEnabled;
    }

    @Override
    public String name() {
        return "drawio";
    }

    @Override
    public String description() {
        return "生成流程图/时序图并发送图片到聊天。action=create 只调用一次。"
                + "优先直接传 mermaid 完整源码（最快）；或传简短 description（用→连接步骤）。"
                + "action=search 搜索图形库。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "action", Map.of("type", "string",
                                "enum", List.of("create", "search"),
                                "description", "create=生成图表, search=搜索图形库"),
                        "diagram_type", Map.of("type", "string",
                                "enum", List.of("flowchart", "sequence", "class",
                                        "er", "architecture", "mindmap", "network"),
                                "description", "图表类型（create 时必填）"),
                        "mermaid", Map.of("type", "string",
                                "description", "完整 Mermaid 源码（create 推荐，最快）"),
                        "description", Map.of("type", "string",
                                "description", "步骤描述，用→连接，如 开始→登录→首页（无 mermaid 时用）"),
                        "query", Map.of("type", "string",
                                "description", "搜索关键词（search 时必填）")),
                "required", List.of("action"));
    }

    @Override
    public boolean supports(String userId, String userMessage) {
        return mcpClient.isEnabled();
    }

    @Override
    public String execute(String input) {
        return execute(null, input);
    }

    @Override
    public String execute(String userId, String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) {
            return "错误：缺少 action（create/search）";
        }
        try {
            return switch (action) {
                case "create" -> createDiagram(userId, input);
                case "search" -> searchShapes(input);
                default -> "错误：不支持 " + action;
            };
        } catch (Exception e) {
            log.error("DrawioTool 异常: {}", e.getMessage());
            return "错误：图表生成异常 — " + e.getMessage();
        }
    }

    private String createDiagram(String userId, String input) {
        String diagramType = ToolJson.field(input, "diagram_type", "flowchart");
        String mermaid = ToolJson.field(input, "mermaid", "").trim();
        String description = ToolJson.field(input, "description", "").trim();

        if (mermaid.isBlank()) {
            if (description.isBlank()) {
                return "错误：create 需要 mermaid 或 description";
            }
            mermaid = MermaidFromDescription.toFlowchart(truncateDescription(description));
            if (mermaid == null) {
                return "错误：无法从 description 解析步骤，请改用 mermaid 字段传入 flowchart TD 源码";
            }
        }

        String label = diagramTypeLabel(diagramType);

        if (wantsImage()) {
            if (asyncEnabled && userId != null && !userId.isBlank()) {
                ILinkClient client = contextMemory.getReplyClient(userId);
                String finalMermaid = mermaid;
                contextMemory.markOutboundInFlight(userId);
                imageOutboundExecutor.execute(() -> deliverDiagramAsync(userId, client, finalMermaid, label));
                return "SUCCESS: 流程图正在生成，图片约 3–5 秒内自动发送。"
                        + "请简短回复用户稍候查看，勿再调用 drawio。";
            }
            return renderAndDeliverSync(userId, mermaid, label);
        }

        if (wantsLink()) {
            ObjectNode args = objectMapper.createObjectNode();
            args.put("content", mermaid);
            String linkResult = mcpClient.callTool("open_drawio_mermaid", args.toString());
            if (!linkResult.startsWith("错误")) {
                return "📝 draw.io 编辑链接：\n" + linkResult;
            }
            return formatFallback(diagramType, mermaid, linkResult);
        }

        return formatFallback(diagramType, mermaid, "未配置输出模式");
    }

    private void deliverDiagramAsync(String userId, ILinkClient client, String mermaid, String label) {
        try {
            long t0 = System.nanoTime();
            byte[] image = mermaidRenderService.renderPng(mermaid);
            log.info("LATENCY stage=drawio_render_async ms={} ok={}", (System.nanoTime() - t0) / 1_000_000,
                    image != null);
            if (image == null) {
                OutboundImageSupport.notifyText(client, userId,
                        "流程图渲染失败，请简化步骤后重试。");
                return;
            }
            if (client != null) {
                OutboundImageSupport.sendImages(client, userId, List.of(image), "diagram", "流程图发送");
            } else {
                contextMemory.saveOutboundImages(userId, List.of(image));
            }
        } finally {
            OutboundReplySupport.finish(userId, client, contextMemory, replyService);
        }
    }

    private String renderAndDeliverSync(String userId, String mermaid, String label) {
        long t0 = System.nanoTime();
        byte[] image = mermaidRenderService.renderPng(mermaid);
        log.info("LATENCY stage=drawio_render ms={} ok={} mermaidLen={}",
                (System.nanoTime() - t0) / 1_000_000, image != null, mermaid.length());
        if (image != null && userId != null && !userId.isBlank()) {
            contextMemory.saveOutboundImages(userId, List.of(image));
            return "SUCCESS: " + label + "图片已发送到聊天。请直接告知用户，勿再调用 drawio。";
        }
        if (image != null) {
            return "SUCCESS: " + label + "已渲染。";
        }
        return "错误：图片渲染失败。请用文字概括流程，勿再调用 drawio。";
    }

    private String truncateDescription(String description) {
        if (description.length() <= 400) {
            return description;
        }
        return description.substring(0, 400);
    }

    private boolean wantsImage() {
        return "image".equals(replyMode) || "both".equals(replyMode);
    }

    private boolean wantsLink() {
        return "link".equals(replyMode) || "both".equals(replyMode);
    }

    private String searchShapes(String input) {
        String query = ToolJson.field(input, "query", "");
        if (query.isBlank()) {
            return "错误：请提供搜索关键词";
        }
        ObjectNode args = objectMapper.createObjectNode();
        args.put("query", query);
        return "🔍 图形库搜索结果：\n" + mcpClient.callTool("search_shapes", args.toString());
    }

    private String formatFallback(String diagramType, String mermaid, String reason) {
        return "⚠️ 图表生成失败（" + reason + "），Mermaid 源码：\n```mermaid\n"
                + mermaid + "\n```\n\n可在 draw.io → 插入 → 高级 → Mermaid 粘贴查看 "
                + diagramTypeLabel(diagramType);
    }

    private String diagramTypeLabel(String t) {
        return switch (t) {
            case "flowchart" -> "流程图";
            case "sequence" -> "时序图";
            case "class" -> "类图";
            case "er" -> "ER 图";
            case "architecture" -> "架构图";
            case "mindmap" -> "思维导图";
            case "network" -> "网络拓扑图";
            default -> "图表";
        };
    }
}
