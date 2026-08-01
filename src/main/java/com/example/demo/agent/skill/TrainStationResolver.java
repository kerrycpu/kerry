package com.example.demo.agent.skill;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.service.train.StationRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 用 LLM 将州/省/景区/地区映射为 12306 可识别的具体火车站名。
 */
@Slf4j
@Component
public class TrainStationResolver {

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final StationRegistry stationRegistry;

    /**
     * @param llmClient       LLM 客户端
     * @param objectMapper    JSON 解析器
     * @param stationRegistry 12306 站名表（校验 LLM 结果）
     */
    public TrainStationResolver(
            LlmClient llmClient,
            ObjectMapper objectMapper,
            StationRegistry stationRegistry) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.stationRegistry = stationRegistry;
    }

    /**
     * 将到达地映射为可查询余票的火车站名。
     *
     * @param destination 用户目的地（可能是州/景区，如「黔东南」「武功山」）
     * @param hint        用户或 LLM 提供的站名提示，可为空
     * @return 12306 站名；无法推断时回退 hint 或 destination
     */
    public String resolveToStation(String destination, String hint) {
        return resolveStation(destination, hint, true);
    }

    /**
     * 将出发地映射为可查询余票的火车站名。
     *
     * @param origin 用户出发地
     * @param hint   站名提示，可为空
     * @return 12306 站名
     */
    public String resolveFromStation(String origin, String hint) {
        return resolveStation(origin, hint, false);
    }

    private String resolveStation(String place, String hint, boolean isDestination) {
        String name = trim(place);
        String hintName = trim(hint);
        if (name.isEmpty() && hintName.isEmpty()) {
            return "";
        }
        if (!name.isEmpty() && isKnownStation(name)) {
            return name;
        }
        if (!hintName.isEmpty() && isKnownStation(hintName)) {
            return hintName;
        }
        if (name.isEmpty()) {
            return hintName;
        }

        String role = isDestination ? "到达" : "出发";
        String prompt = """
                用户铁路出行，需要查 12306 余票。12306 只认**具体火车站名**，不认州/省/地区/景区名。

                请推断「%s」地（%s）附近**最近、最主要的高铁/火车站**（优先高铁站）。
                规则：
                - 州/地区 → 代表性 hub 站（如 黔东南→凯里南，川西→成都东）
                - 山/景区 → 最近高铁枢纽（如 武功山→萍乡北，庐山→九江，黄山→黄山北）
                - 已是标准站名 → 原样返回
                - 只返回 JSON：{"station":"站名"}
                %s"""
                .formatted(name, role,
                        hintName.isEmpty() ? "" : "参考提示：" + hintName);

        try {
            LlmResponse resp = llmClient.call(prompt);
            String station = parseStation(resp.content());
            if (!station.isBlank()) {
                if (isKnownStation(station)) {
                    log.info("LLM 火车站映射: {} → {} (已校验)", name, station);
                    return station;
                }
                log.info("LLM 火车站映射: {} → {} (未在校验表，仍采用)", name, station);
                return station;
            }
        } catch (Exception e) {
            log.warn("LLM 火车站映射失败 place={}: {}", name, e.getMessage());
        }
        return !hintName.isEmpty() ? hintName : name;
    }

    private boolean isKnownStation(String name) {
        return stationRegistry.resolveCode(name).isPresent();
    }

    private String parseStation(String llmOutput) {
        if (llmOutput == null || llmOutput.isBlank()) {
            return "";
        }
        int start = llmOutput.indexOf('{');
        int end = llmOutput.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(llmOutput.substring(start, end + 1));
            JsonNode station = root.get("station");
            if (station != null && station.isString()) {
                return station.asText().trim();
            }
        } catch (Exception ignored) {
            // fall through
        }
        return "";
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
