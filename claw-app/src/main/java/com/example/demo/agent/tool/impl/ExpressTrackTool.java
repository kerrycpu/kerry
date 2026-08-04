package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.express.ExpressOutcome;
import com.example.demo.service.express.ExpressService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 快递物流查询 Tool：调用天聚数行快递物流查询 API。
 */
@Component
public class ExpressTrackTool implements Tool {

    private final ExpressService expressService;

    /**
     * @param expressService 快递查询服务
     */
    public ExpressTrackTool(ExpressService expressService) {
        this.expressService = expressService;
    }

    @Override
    public String name() {
        return "express_track";
    }

    @Override
    public String description() {
        return "查询快递物流轨迹。用户问快递、物流、运单、包裹到哪了时调用。"
                + "tracking_no 必填；company 可选（如 圆通、顺丰、中通，不传则自动识别）；"
                + "phone_tail 可选（顺丰、中通等需手机后四位）。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "tracking_no", Map.of(
                                "type", "string",
                                "description", "快递单号"),
                        "company", Map.of(
                                "type", "string",
                                "description", "快递公司，如 圆通、顺丰；可省略以自动识别"),
                        "phone_tail", Map.of(
                                "type", "string",
                                "description", "收寄人手机后四位，顺丰/中通查询时建议填写")
                ),
                "required", List.of("tracking_no")
        );
    }

    @Override
    public String execute(String input) {
        String trackingNo = ToolJson.field(input, "tracking_no", "");
        String company = ToolJson.field(input, "company", "");
        String phoneTail = ToolJson.field(input, "phone_tail", "");
        ExpressOutcome outcome = expressService.track(trackingNo, company, phoneTail);
        return outcome.ok() ? outcome.text() : outcome.errorMessage();
    }
}
