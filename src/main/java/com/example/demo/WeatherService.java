package com.example.demo;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

@Slf4j
@Service
public class WeatherService {

    private static final String API_URL = "https://wttr.in/%s?format=j1";
    private final RestTemplate restTemplate = new RestTemplate();

    public String getWeather(String city) {
        if (city == null || city.isBlank()) {
            log.warn("查询天气失败：城市名为空");
            return "错误：请输入城市名，例如 weather 北京";
        }

        log.info("查询天气：{}", city);

        try {
            String url = String.format(API_URL, city);
            String json = restTemplate.getForObject(url, String.class);
            log.debug("API 返回：{}", json);

            String temp = extract(json, "temp_C");
            String feelsLike = extract(json, "FeelsLikeC");
            String humidity = extract(json, "humidity");
            String windSpeed = extract(json, "windspeedKmph");
            String weather = extractWeatherDesc(json);

            return String.format("""
                    城市: %s
                    天气: %s
                    温度: %s°C  (体感 %s°C)
                    湿度: %s%%
                    风速: %s km/h""",
                    city, weather, temp, feelsLike, humidity, windSpeed);

        } catch (Exception e) {
            log.error("查询天气失败：{}", e.getMessage());
            return "错误：无法获取天气数据，请检查城市名是否正确";
        }
    }

    /** 提取 JSON 中指定 key 对应的字符串值，例如 "temp_C": "30" → 30 */
    private String extract(String source, String key) {
        int keyIdx = source.indexOf("\"" + key + "\"");
        if (keyIdx == -1) return "未知";

        int colonIdx = source.indexOf(":", keyIdx);
        int quoteStart = source.indexOf("\"", colonIdx);
        int quoteEnd = source.indexOf("\"", quoteStart + 1);
        if (quoteStart == -1 || quoteEnd == -1) return "未知";

        return source.substring(quoteStart + 1, quoteEnd);
    }

    /** 提取天气描述，结构: "weatherDesc":[{"value":"晴"}] */
    private String extractWeatherDesc(String source) {
        int descIdx = source.indexOf("\"weatherDesc\"");
        if (descIdx == -1) return "未知";

        int valueIdx = source.indexOf("\"value\"", descIdx);
        if (valueIdx == -1) return "未知";

        return extract(source.substring(descIdx), "value");
    }

}
