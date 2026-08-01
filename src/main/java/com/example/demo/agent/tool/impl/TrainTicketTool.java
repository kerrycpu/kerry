package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.train.TrainQueryOutcome;
import com.example.demo.service.train.TrainQueryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 火车票余票查询 Tool，底层直连 12306 官方接口。
 */
@Slf4j
@Component
public class TrainTicketTool implements Tool {

    private static final int DEFAULT_LIMIT = 5;

    private final TrainQueryService trainQueryService;

    /**
     * @param trainQueryService 火车票查询服务
     */
    public TrainTicketTool(TrainQueryService trainQueryService) {
        this.trainQueryService = trainQueryService;
    }

    @Override
    public String name() {
        return "train_ticket";
    }

    @Override
    public String description() {
        return "查询12306火车余票。用户问火车票、高铁、动车、车次时刻时调用。"
                + "需要出发站、到达站、出发日期（yyyy-MM-dd）；相对日期需先换算为实际日期";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "from", Map.of("type", "string",
                                "description", "出发城市或车站，如 北京、北京南"),
                        "to", Map.of("type", "string",
                                "description", "到达城市或车站，如 上海、上海虹桥"),
                        "date", Map.of("type", "string",
                                "description", "出发日期 yyyy-MM-dd"),
                        "train_type", Map.of("type", "string",
                                "description", "可选车次筛选：G高铁/D动车/Z/T/K等，如 G"),
                        "limit", Map.of("type", "integer",
                                "description", "最多返回车次条数，默认 5")
                ),
                "required", List.of("from", "to", "date")
        );
    }

    @Override
    public String execute(String input) {
        String from = ToolJson.field(input, "from");
        String to = ToolJson.field(input, "to");
        String date = ToolJson.field(input, "date");
        String trainType = ToolJson.field(input, "train_type", "");
        int limit = parseLimit(ToolJson.field(input, "limit", ""));
        log.info("TrainTicketTool 开始查询: from={} to={} date={} type={} limit={}",
                from, to, date, trainType, limit);

        TrainQueryOutcome outcome = trainQueryService.query(from, to, date, trainType, limit);
        log.info("TrainTicketTool 查询结果: ok={} text={}",
                outcome.ok(), outcome.text() != null ? outcome.text().substring(0, Math.min(100, outcome.text().length())) : "null");
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        return "【" + from.trim() + " → " + to.trim() + " " + date.trim() + " 余票】\n\n"
                + outcome.text();
    }

    private static int parseLimit(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_LIMIT;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return value > 0 ? value : DEFAULT_LIMIT;
        } catch (NumberFormatException e) {
            return DEFAULT_LIMIT;
        }
    }
}
