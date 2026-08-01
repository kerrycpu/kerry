package com.example.demo.agent.skill;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 用 LLM 将景区/目的地映射为天气 API 可识别的行政城市。
 *
 * <p>心知天气等接口只认行政区划（县/区级），不认「千岛湖」等景区名。</p>
 */
@Slf4j
@Component
public class WeatherCityResolver {

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    /**
     * @param llmClient    LLM 客户端
     * @param objectMapper JSON 解析器
     */
    public WeatherCityResolver(LlmClient llmClient, ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
    }

    /**
     * 将目的地映射为天气查询用的行政城市名。
     *
     * @param destination 用户目的地（可能是景区，如「千岛湖」）
     * @param cityHint    已有 city 提示，可为空
     * @return 行政城市名；失败时回退 cityHint 或 destination
     */
    public String resolve(String destination, String cityHint) {
        String dest = trim(destination);
        String hint = trim(cityHint);
        if (dest.isEmpty() && hint.isEmpty()) {
            return "";
        }
        if (dest.isEmpty()) {
            return hint;
        }

        String prompt = """
                用户要去「%s」旅游，需要查该地天气。
                天气 API 只认中国行政区划（地级市/县级市/区/县），不认景区、山、湖名称。

                请将目的地映射为**一个**天气 API 可查询的行政城市名。
                规则：
                - 景区/山/湖 → 所在县或县级市（如 千岛湖→淳安，庐山→九江，莫干山→德清）
                - 已是城市名 → 原样返回（去掉「市」「县」后缀）
                - 只返回 JSON，不要解释：{"city":"城市名"}
                %s"""
                .formatted(dest, hint.isEmpty() ? "" : "参考提示（可能错误或为空）：" + hint);

        try {
            LlmResponse resp = llmClient.call(prompt);
            String city = parseCity(resp.content());
            if (!city.isBlank()) {
                log.info("LLM 天气城市映射: {} → {}", dest, city);
                return city;
            }
        } catch (Exception e) {
            log.warn("LLM 天气城市映射失败 destination={}: {}", dest, e.getMessage());
        }
        return hint.isEmpty() ? dest : hint;
    }

    private String parseCity(String llmOutput) {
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
            JsonNode city = root.get("city");
            if (city != null && city.isString()) {
                return stripAdminSuffix(city.asText().trim());
            }
        } catch (Exception ignored) {
            // fall through
        }
        return "";
    }

    private static String stripAdminSuffix(String name) {
        if (name.endsWith("市") || name.endsWith("县") || name.endsWith("区")) {
            if (name.length() > 2) {
                return name.substring(0, name.length() - 1);
            }
        }
        return name;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
