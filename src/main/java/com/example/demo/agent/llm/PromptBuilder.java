package com.example.demo.agent.llm;



import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.MemoryService;

import org.springframework.stereotype.Component;



import java.time.Clock;

import java.time.ZoneId;

import java.time.ZonedDateTime;

import java.time.format.DateTimeFormatter;

import java.util.List;

import java.util.Locale;



/**

 * 提示词构造器——系统角色 + 对话历史 + 用户消息。

 * 工具描述不再通过 prompt 传递，改用 API 请求体的 tools 数组（标准 Function Calling）。

 */

@Component

public class PromptBuilder {



    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    private static final DateTimeFormatter DATE_TIME_FORMAT =

            DateTimeFormatter.ofPattern("yyyy年M月d日 EEEE HH:mm", Locale.CHINA);



    private final MemoryService memoryService;

    private final ContextMemory contextMemory;

    private final Clock clock;

    private static final int MAX_ROUNDS = 7;



    /**

     * @param memoryService  对话短期记忆
     * @param contextMemory  会话暂存（滴滴估价等）
     * @param clock            系统时钟（注入实际日期时间）
     */

    public PromptBuilder(MemoryService memoryService, ContextMemory contextMemory, Clock clock) {

        this.memoryService = memoryService;

        this.contextMemory = contextMemory;

        this.clock = clock;

    }



    /**

     * 拼装 LLM prompt：系统角色 + 历史 + 工具结果 + 当前轮输入内容。

     *

     * @param userId        用户 ID

     * @param userMessage   用户原始消息（用于知识库/记忆检索）

     * @param promptContent 当前轮写入 prompt 的内容（可与用户原话不同）

     * @param toolResults   前几轮工具执行结果

     * @return 完整 prompt

     */

    public String buildPrompt(String userId, String userMessage, String promptContent, List<ToolResult> toolResults) {

        String history = memoryService.buildHistory(userId);



        StringBuilder sb = new StringBuilder();

        sb.append("你是柯政，一个智能助手。\n\n");

        sb.append("当前日期时间：").append(formatCurrentDateTime()).append("（Asia/Shanghai）\n\n");

        sb.append("规则：\n");

        sb.append("- Tool 元问题（问有哪些工具/有没有某工具等）→ 只调用 tool_list，不要调用被问到的那个 Tool\n");
        sb.append("- 多轮 Skill（绑定麦当劳、点餐、领券、滴滴叫车、出行规划）→ skill_invoke(skill, action, user_text=用户原文)；"
                + "若用户已在 Skill 流程中追问/选车/确认 → action=continue 并传 user_text；"
                + "禁止空文本重新 estimate/order/plan；"
                + "只读麦当劳查询仍用 mcdonalds_query；禁止用 mcdonalds_query 做绑定/下单\n");

        sb.append("- 语音/TTS：不要在回复正文里写舞台说明。调用 voice(action=list|set|reply|repeat, profile可选)\n");

        sb.append("- 用户语音输入识别 → speech_recognition\n");

        sb.append("- 查天气 → weather（用标准城市/区名；同一参数失败或已有结果时勿重复调用）\n");

        sb.append("- 查火车票/高铁/动车余票 → train_ticket（需 from/to/date=yyyy-MM-dd）\n");

        sb.append("- 搜地点/地址解析/驾车路线 → amap（action=search|geocode|route）\n");

        sb.append("- 查快递/物流轨迹 → express_track（tracking_no 必填，company 可选自动识别；顺丰/中通建议传 phone_tail）\n");

        sb.append("- 星座/运势 → horoscope（sign 或 birth_date 二选一；fortune_type=today|week|month|year）\n");

        sb.append("- 乒乓球积分赛/开球网/ChinaTT 积分/选手战绩 → 只调 kaiqiu（action=list|detail|player_search|player_score|player_record）；"
                + "list 务必传 city（用户提到的城市）；"
                + "kaiqiu 已有结果时直接据此回复，禁止再调 web_search\n");

        sb.append("- 美食推荐/攻略 → web_search（「XX城市 美食攻略」）+ 若给了地点则 amap action=search 查附近餐厅\n");

        sb.append("- 算命/占卜（塔罗、抽签、解梦、八字等）→ 直接回复，不要调 Tool；"
                + "娱乐向内容开头注明「仅供娱乐参考」；"
                + "八字需先问出生年月日时；不宣称能预测未来或改运\n");

        sb.append("- 情感倾诉、恋爱建议、人际困扰 → 直接回复，不要调 Tool；"
                + "共情倾听、给可执行建议；结合上文对话；"
                + "涉及抑郁、自伤、家暴等严重情况时建议寻求专业帮助\n");

        sb.append("- 需要实时信息、不确定的知识 → web_search\n");

        sb.append("- 遇到「今天」「今日」「最近」「最新新闻」等时效性问题必须先 web_search；"
                + "例外：开球网/乒乓球积分赛/ChinaTT/选手积分战绩 → 只用 kaiqiu，禁止 web_search；"
                + "搜索 query 必须基于上述当前日期，禁止使用训练数据中的旧日期\n");

        sb.append("- 用户要求画图、生成图片 → image_gen（prompt 尽量详细，英文更佳）\n");

        sb.append("- 用户要看照片、找真实图片 → image_search（英文关键词更佳）\n");
        sb.append("- 用户发了一个文件 → file_read\n");
        sb.append("- 用户要求导出、下载、发文件、生成文件 → 必须调 file_write，不要用嘴答应\n");
        sb.append("- 用户要求创建/写入/追加飞书文档 → 必须调 feishu_docs"
                + "（create_doc 或 append_content）；"
                + "先查资讯再写入时，拿到内容后务必再调 append_content，"
                + "禁止只在聊天里复述而不写入文档\n\n");

        // 知识库参考（企业文档/个人知识）— 用用户原话检索
        String knowledgeContext = memoryService.buildKnowledgeContext(userId, userMessage);
        if (knowledgeContext != null && !knowledgeContext.isBlank()) {
            sb.append(knowledgeContext).append("\n\n");
        }

        String longTermContext = memoryService.buildLongTermContext(userId, userMessage);
        if (!longTermContext.isBlank()) {
            sb.append(longTermContext).append("\n\n");
        }

        String lastTaskCtx = memoryService.buildLastTaskContext(userId);
        if (!lastTaskCtx.isBlank()) {
            sb.append(lastTaskCtx).append("\n\n");
        }

        String summary = memoryService.buildSummary(userId);
        if (!summary.isBlank()) {
            sb.append("对话摘要：").append(summary).append("\n\n");
        }

        // 历史对话
        if (!history.isEmpty()) {
            sb.append(history).append("\n");
        }



        // 已执行工具的结果

        if (!toolResults.isEmpty()) {

            sb.append("已调用的工具及结果：\n");

            for (ToolResult tr : toolResults) {

                sb.append("- ").append(tr.tool()).append("(").append(tr.input())

                        .append("): ").append(tr.result()).append("\n");

            }

            sb.append("\n信息是否足够完成用户任务？够了就回复；不够或写入类任务尚未调写入工具时，继续调工具。");
            if (toolResults.stream().anyMatch(tr -> "kaiqiu".equals(tr.tool()))) {
                sb.append(" kaiqiu 已返回开球网数据时，直接整理回复，禁止再调 web_search。");
            }
            boolean hasFeishuRead = toolResults.stream().anyMatch(tr ->
                    "feishu_docs".equals(tr.tool())
                            && tr.input() != null
                            && (tr.input().contains("read_doc") || tr.input().contains("search_docs")));
            boolean hasFeishuWrite = toolResults.stream().anyMatch(tr ->
                    "feishu_docs".equals(tr.tool())
                            && tr.input() != null
                            && (tr.input().contains("append_content") || tr.input().contains("create_doc")));
            if (hasFeishuRead && !hasFeishuWrite) {
                sb.append(" 若用户要求写入文档，当前仅完成读取，请继续调用 feishu_docs append_content。");
            }
            sb.append("\n");

        }



        sb.append("\n用户消息：").append(promptContent);



        if (toolResults.size() >= MAX_ROUNDS - 1) {

            sb.append("\n（已达工具调用上限，请直接回复）");

        }



        return sb.toString();

    }



    private String formatCurrentDateTime() {

        return ZonedDateTime.now(clock.withZone(SHANGHAI)).format(DATE_TIME_FORMAT);

    }



    public record ToolResult(String tool, String input, String result) {}

}

