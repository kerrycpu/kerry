package com.example.demo.service.calendar.impl;

import com.example.demo.service.calendar.CalendarOutcome;
import com.example.demo.service.calendar.CalendarService;
import com.example.demo.service.tian.TianApiClient;
import com.example.demo.service.tian.TianApiClient.TianApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * 天行数据万年历实现。
 */
@Slf4j
@Service
public class TianCalendarService implements CalendarService {

    private final TianApiClient apiClient;

    public TianCalendarService(TianApiClient apiClient) {
        this.apiClient = apiClient;
    }

    @Override
    public CalendarOutcome query(String date) {
        String normalized = normalizeDate(date);
        log.info("万年历查询: {}", normalized);

        try {
            JsonNode result = apiClient.call("jiejiari",
                    Map.of("date", normalized));
            JsonNode list = result.path("list");
            if (!list.isArray() || list.isEmpty()) {
                return CalendarOutcome.failure("未查询到 " + normalized + " 的日历信息");
            }
            JsonNode item = list.get(0);

            StringBuilder sb = new StringBuilder();
            sb.append("【").append(normalized).append(" ");
            sb.append(item.path("weekdaycn").asText("")).append("】\n");
            sb.append("• 农历：").append(item.path("lunardate").asText("")).append("\n");

            String holiday = item.path("holidayname").asText("");
            if (!holiday.isBlank()) {
                sb.append("• 🎉 节假日：").append(holiday);
                String vacation = item.path("vacationname").asText("");
                if (!vacation.isBlank()) {
                    sb.append("（").append(vacation).append("）");
                }
                sb.append("\n");
            } else {
                // 判断是否为周末
                String weekday = item.path("weekday").asText("");
                if ("6".equals(weekday) || "7".equals(weekday)) {
                    sb.append("• 周末休息日\n");
                } else {
                    sb.append("• 工作日\n");
                }
            }

            sb.append("• 生肖：").append(item.path("shengxiao").asText("")).append("\n");

            String yi = item.path("yi").asText("");
            String ji = item.path("ji").asText("");
            if (!yi.isBlank()) {
                sb.append("• 宜：").append(yi).append("\n");
            }
            if (!ji.isBlank()) {
                sb.append("• 忌：").append(ji).append("\n");
            }

            // 距离春节天数
            LocalDate target = LocalDate.parse(normalized);
            LocalDate springFestival = nextSpringFestival(target);
            long daysUntil = ChronoUnit.DAYS.between(target, springFestival);
            if (daysUntil >= 0 && daysUntil <= 365) {
                sb.append("• 距离春节还有 ").append(daysUntil).append(" 天\n");
            }

            return CalendarOutcome.success(sb.toString().trim());
        } catch (TianApiException e) {
            log.warn("万年历查询失败: {}", e.getMessage());
            return CalendarOutcome.failure(e.getMessage());
        } catch (Exception e) {
            log.warn("万年历查询异常: {}", e.getMessage());
            return CalendarOutcome.failure("万年历查询暂时不可用：" + e.getMessage());
        }
    }

    private static String normalizeDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return LocalDate.now().toString();
        }
        String trimmed = raw.trim();
        if (trimmed.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return trimmed;
        }
        // 处理「今天」「明天」「后天」
        LocalDate today = LocalDate.now();
        return switch (trimmed) {
            case "今天" -> today.toString();
            case "明天" -> today.plusDays(1).toString();
            case "后天" -> today.plusDays(2).toString();
            default -> trimmed;
        };
    }

    /** 推算下一个春节日期（简化：固定 2027-01-26，后续可用 API 或算法） */
    private static LocalDate nextSpringFestival(LocalDate from) {
        // 2027 春节：1 月 26 日
        LocalDate sf2027 = LocalDate.of(2027, 1, 26);
        if (!from.isAfter(sf2027)) {
            return sf2027;
        }
        return LocalDate.of(2028, 2, 15); // 2028 春节约 2 月 15 日
    }
}
