package com.example.demo.service.train.impl;

import com.example.demo.service.train.TrainQueryOutcome;
import com.example.demo.service.train.TrainQueryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 基于 Joooook/12306-mcp 的火车票查询实现。
 */
@Slf4j
@Service
public class Train12306McpService implements TrainQueryService {

    private static final Pattern DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern TRAIN_FILTER = Pattern.compile("^[GDZTKOFS]*$");

    private final Mcp12306ProcessClient mcpClient;
    private final boolean enabled;

    /**
     * @param mcpClient 12306 MCP stdio 客户端
     * @param enabled   是否启用火车票查询
     */
    public Train12306McpService(
            Mcp12306ProcessClient mcpClient,
            @Value("${train.mcp.enabled:true}") boolean enabled) {
        this.mcpClient = mcpClient;
        this.enabled = enabled;
    }

    @Override
    public TrainQueryOutcome query(String from, String to, String date,
                                   String trainFilter, int limit) {
        String normalizedFrom = trim(from);
        String normalizedTo = trim(to);
        String normalizedDate = trim(date);
        String normalizedFilter = trim(trainFilter);

        if (normalizedFrom.isBlank() || normalizedTo.isBlank()) {
            return TrainQueryOutcome.failure("请输入出发站和到达站");
        }
        if (normalizedDate.isBlank()) {
            return TrainQueryOutcome.failure("请输入出发日期（yyyy-MM-dd）");
        }
        if (!DATE.matcher(normalizedDate).matches()) {
            return TrainQueryOutcome.failure("日期格式应为 yyyy-MM-dd");
        }
        if (!normalizedFilter.isEmpty() && !TRAIN_FILTER.matcher(normalizedFilter).matches()) {
            return TrainQueryOutcome.failure("车次筛选仅支持 G/D/Z/T/K/O/F/S 组合");
        }
        if (!enabled) {
            return TrainQueryOutcome.failure("火车票查询未启用，请设置 train.mcp.enabled=true");
        }

        log.info("火车票查询：{} -> {} 日期={} 筛选={}", normalizedFrom, normalizedTo,
                normalizedDate, normalizedFilter.isEmpty() ? "无" : normalizedFilter);

        try {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("date", normalizedDate);
            args.put("fromStation", normalizedFrom);
            args.put("toStation", normalizedTo);
            args.put("format", "text");
            if (!normalizedFilter.isEmpty()) {
                args.put("trainFilterFlags", normalizedFilter);
            }
            if (limit > 0) {
                args.put("limitedNum", limit);
            }

            String text = mcpClient.callTool("get-tickets", args);
            if (text == null || text.isBlank()) {
                return TrainQueryOutcome.failure("未返回余票信息");
            }
            if (text.startsWith("Error:") || text.startsWith("Error：")) {
                return TrainQueryOutcome.failure(mapMcpError(text));
            }
            return TrainQueryOutcome.success(text.trim());
        } catch (IOException e) {
            log.warn("12306 MCP 调用失败: {}", e.getMessage());
            if (e.getMessage() != null && e.getMessage().contains("Cannot run program")) {
                return TrainQueryOutcome.failure(
                        "火车票查询需要 Node.js，请安装后执行 npx -y 12306-mcp 验证");
            }
            return TrainQueryOutcome.failure("火车票查询暂时不可用：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return TrainQueryOutcome.failure("火车票查询被中断");
        }
    }

    private static String mapMcpError(String text) {
        if (text.contains("Station not found")) {
            return "未找到对应车站，请使用标准站名（如 北京南、上海虹桥）";
        }
        if (text.contains("cannot be earlier than today")) {
            return "出发日期不能早于今天";
        }
        if (text.startsWith("Error:")) {
            return text.substring("Error:".length()).trim();
        }
        if (text.startsWith("Error：")) {
            return text.substring("Error：".length()).trim();
        }
        return text;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
