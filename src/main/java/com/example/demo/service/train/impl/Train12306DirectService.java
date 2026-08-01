package com.example.demo.service.train.impl;

import com.example.demo.service.train.StationRegistry;
import com.example.demo.service.train.TrainQueryOutcome;
import com.example.demo.service.train.TrainQueryService;
import com.example.demo.service.train.TrainTicketParser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 直连 12306 新接口（queryG 等）的火车票查询实现。
 */
@Slf4j
@Service
public class Train12306DirectService implements TrainQueryService {

    private static final Pattern DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern TRAIN_FILTER = Pattern.compile("^[GDZTKOFS]*$");

    private final Train12306ApiClient apiClient;
    private final StationRegistry stationRegistry;
    private final boolean enabled;

    /**
     * @param apiClient       12306 HTTP 客户端
     * @param stationRegistry 车站名解析
     * @param enabled         是否启用火车票查询
     */
    public Train12306DirectService(
            Train12306ApiClient apiClient,
            StationRegistry stationRegistry,
            @Value("${train.enabled:true}") boolean enabled) {
        this.apiClient = apiClient;
        this.stationRegistry = stationRegistry;
        this.enabled = enabled;
    }

    @Override
    public TrainQueryOutcome query(String from, String to, String date,
                                   String trainFilter, int limit) {
        String normalizedFrom = trim(from);
        String normalizedTo = trim(to);
        String normalizedDate = trim(date);
        String normalizedFilter = trim(trainFilter);

        TrainQueryOutcome validationError = validateInput(
                normalizedFrom, normalizedTo, normalizedDate, normalizedFilter);
        if (validationError != null) {
            return validationError;
        }
        if (!enabled) {
            return TrainQueryOutcome.failure("火车票查询未启用，请设置 train.enabled=true");
        }

        Optional<String> fromCode = stationRegistry.resolveCode(normalizedFrom);
        Optional<String> toCode = stationRegistry.resolveCode(normalizedTo);
        if (fromCode.isEmpty() || toCode.isEmpty()) {
            return TrainQueryOutcome.failure("未找到对应车站，请使用标准站名（如 北京南、上海虹桥）");
        }

        log.info("火车票查询：{}({}) -> {}({}) 日期={} 筛选={}",
                normalizedFrom, fromCode.get(), normalizedTo, toCode.get(),
                normalizedDate, normalizedFilter.isEmpty() ? "无" : normalizedFilter);

        try {
            List<String> rows = apiClient.queryTicketRows(fromCode.get(), toCode.get(), normalizedDate);
            List<String> lines = TrainTicketParser.parseAndFormat(rows, normalizedFilter, limit);
            if (lines.isEmpty()) {
                return TrainQueryOutcome.failure("未查询到符合条件的车次");
            }
            return TrainQueryOutcome.success(String.join("\n", lines));
        } catch (Train12306ApiClient.Train12306ApiException e) {
            log.warn("12306 查询失败: {}", e.getMessage());
            return TrainQueryOutcome.failure(e.getMessage());
        } catch (Exception e) {
            log.warn("12306 查询异常: {}", e.getMessage());
            return TrainQueryOutcome.failure("火车票查询暂时不可用：" + e.getMessage());
        }
    }

    private static TrainQueryOutcome validateInput(
            String from, String to, String date, String trainFilter) {
        if (from.isBlank() || to.isBlank()) {
            return TrainQueryOutcome.failure("请输入出发站和到达站");
        }
        if (date.isBlank()) {
            return TrainQueryOutcome.failure("请输入出发日期（yyyy-MM-dd）");
        }
        if (!DATE.matcher(date).matches()) {
            return TrainQueryOutcome.failure("日期格式应为 yyyy-MM-dd");
        }
        if (!trainFilter.isEmpty() && !TRAIN_FILTER.matcher(trainFilter).matches()) {
            return TrainQueryOutcome.failure("车次筛选仅支持 G/D/Z/T/K/O/F/S 组合");
        }
        return null;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
