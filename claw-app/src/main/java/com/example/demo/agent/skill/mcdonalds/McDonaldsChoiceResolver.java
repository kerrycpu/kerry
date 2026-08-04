package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.service.mcdonalds.McDonaldsMealOption;

import com.example.demo.service.mcdonalds.McDonaldsCartState;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 麦当劳 Skill 用户回复解析：规则快路 + LLM 自然语言兜底（对齐滴滴 {@code extractRideSlots}）。
 */
@Slf4j
@Component
public class McDonaldsChoiceResolver {

    private static final Pattern PHONE = Pattern.compile("1\\d{10}");

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    /**
     * @param llmClient    LLM 客户端
     * @param objectMapper JSON
     */
    public McDonaldsChoiceResolver(LlmClient llmClient, ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
    }

    /**
     * 从用户自然语言中解析选项序号（1-based）。
     *
     * @param userMessage     用户消息
     * @param optionLabels    展示给用户的选项文案（与序号一一对应）
     * @param stepDescription 当前步骤说明
     * @return 序号；无法解析时 -1
     */
    public int resolveChoiceIndex(String userMessage, List<String> optionLabels, String stepDescription) {
        if (optionLabels == null || optionLabels.isEmpty()) {
            return -1;
        }
        int ruleIndex = McDonaldsCartState.parseChoiceIndex(userMessage, optionLabels.size());
        if (ruleIndex > 0) {
            return ruleIndex;
        }
        if (userMessage == null || userMessage.isBlank()) {
            return -1;
        }
        return resolveChoiceIndexByLlm(userMessage, optionLabels, stepDescription);
    }

    /**
     * 从自然语言中提取新建外送地址字段。
     *
     * @param userMessage 用户消息
     * @return 字段齐全时返回；否则 empty
     */
    public Optional<NewAddress> extractNewAddress(String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return Optional.empty();
        }
        Optional<NewAddress> piped = parsePipedAddress(userMessage);
        if (piped.isPresent()) {
            return piped;
        }
        String prompt = """
                从用户消息中提取麦当劳外送新建地址所需字段。
                用户可能用口语描述，如「杭州西湖区，张三，13812345678，清竹园9号楼2单元508」。
                严格返回 JSON：
                {"city":"","contactName":"","phone":"","address":"","addressDetail":""}
                用户消息：%s
                只返回 JSON，没提到的字段留空。""".formatted(userMessage.trim());

        try {
            LlmResponse resp = llmClient.call(prompt);
            JsonNode root = objectMapper.readTree(extractJson(resp.content()));
            NewAddress address = new NewAddress(
                    textOrEmpty(root, "city"),
                    textOrEmpty(root, "contactName"),
                    textOrEmpty(root, "phone"),
                    textOrEmpty(root, "address"),
                    textOrEmpty(root, "addressDetail"));
            log.info("McDonalds 新建地址提取: city={} contact={} phone={}",
                    address.city(), address.contactName(), maskPhone(address.phone()));
            return address.isComplete() ? Optional.of(address) : Optional.empty();
        } catch (Exception e) {
            log.warn("McDonalds 新建地址 LLM 解析失败: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 从全量菜单中解析用户想点的餐品（规则匹配失败后 LLM 兜底）。
     *
     * @param userMessage 用户消息
     * @param catalog     当前门店菜单
     * @return 命中餐品
     */
    public Optional<McDonaldsMealOption> resolveMealFromCatalog(
            String userMessage, List<McDonaldsMealOption> catalog) {
        if (userMessage == null || userMessage.isBlank() || catalog == null || catalog.isEmpty()) {
            return Optional.empty();
        }
        List<McDonaldsMealOption> top = McDonaldsMealMatcher.matchTop3(userMessage, catalog);
        if (top.size() == 1) {
            return Optional.of(top.get(0));
        }
        if (top.size() > 1) {
            int idx = resolveChoiceIndex(userMessage, top.stream().map(McDonaldsMealOption::name).toList(), "选择餐品");
            if (idx > 0 && idx <= top.size()) {
                return Optional.of(top.get(idx - 1));
            }
        }

        int sampleSize = Math.min(catalog.size(), 80);
        StringBuilder menuLines = new StringBuilder();
        for (int i = 0; i < sampleSize; i++) {
            McDonaldsMealOption option = catalog.get(i);
            menuLines.append(option.code()).append("|").append(option.name());
            if (!option.price().isBlank()) {
                menuLines.append("|").append(option.price());
            }
            menuLines.append('\n');
        }
        String prompt = """
                用户在麦当劳点餐，请从下列菜单中选出最匹配的一项。
                菜单格式：code|name|price
                %s
                用户说：%s
                严格返回 JSON：{"code":"","name":""}
                无法匹配时 code 留空。只返回 JSON。""".formatted(menuLines.toString().trim(), userMessage.trim());

        try {
            LlmResponse resp = llmClient.call(prompt);
            JsonNode root = objectMapper.readTree(extractJson(resp.content()));
            String code = textOrEmpty(root, "code");
            if (code.isBlank()) {
                return Optional.empty();
            }
            for (McDonaldsMealOption option : catalog) {
                if (code.equals(option.code())) {
                    log.info("McDonalds 餐品 LLM 匹配: code={} name={}", code, option.name());
                    return Optional.of(option);
                }
            }
            String name = textOrEmpty(root, "name");
            if (!name.isBlank()) {
                return catalog.stream()
                        .filter(o -> o.name().contains(name) || name.contains(o.name()))
                        .findFirst();
            }
        } catch (Exception e) {
            log.warn("McDonalds 餐品 LLM 匹配失败: {}", e.getMessage());
        }
        return Optional.empty();
    }

    /**
     * 是否像用户在描述新建地址（含手机号或明确说新建）。
     *
     * @param userMessage 用户消息
     * @return true 表示可尝试提取新建地址
     */
    public boolean looksLikeNewAddressIntent(String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return false;
        }
        String msg = userMessage.trim();
        if (msg.contains("新建") || msg.contains("新地址") || msg.contains("添加地址")) {
            return true;
        }
        return PHONE.matcher(msg).find()
                && (msg.contains("地址") || msg.contains("小区") || msg.contains("号楼") || msg.contains("单元"));
    }

    private int resolveChoiceIndexByLlm(String userMessage, List<String> optionLabels, String stepDescription) {
        StringBuilder optLines = new StringBuilder();
        for (int i = 0; i < optionLabels.size(); i++) {
            optLines.append(i + 1).append(". ").append(optionLabels.get(i)).append('\n');
        }
        String prompt = """
                麦当劳点餐流程中，系统向用户展示了若干选项，用户用自然语言回复。
                当前步骤：%s
                选项列表：
                %s
                用户回复：%s

                请判断用户选择了哪一项。支持「第一个」「就西湖那个」「选2号店」等口语。
                若无法确定，index 填 0。
                严格返回 JSON：{"index":1}
                index 为 1 到 %d 的整数。只返回 JSON。""".formatted(
                stepDescription, optLines.toString().trim(), userMessage.trim(), optionLabels.size());

        try {
            LlmResponse resp = llmClient.call(prompt);
            JsonNode root = objectMapper.readTree(extractJson(resp.content()));
            int index = root.path("index").asInt(0);
            log.info("McDonalds 选项 LLM 解析 step={} index={} msg={}", stepDescription, index, userMessage);
            return index >= 1 && index <= optionLabels.size() ? index : -1;
        } catch (Exception e) {
            log.warn("McDonalds 选项 LLM 解析失败: {}", e.getMessage());
            return -1;
        }
    }

    private Optional<NewAddress> parsePipedAddress(String userMessage) {
        if (!userMessage.contains("|")) {
            return Optional.empty();
        }
        String[] parts = userMessage.split("\\|", -1);
        if (parts.length < 5) {
            return Optional.empty();
        }
        NewAddress address = new NewAddress(
                parts[0].trim(),
                parts[1].trim(),
                parts[2].trim(),
                parts[3].trim(),
                parts[4].trim());
        return address.isComplete() ? Optional.of(address) : Optional.empty();
    }

    private static String textOrEmpty(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node != null && node.isTextual()) {
            return node.asText("").trim();
        }
        return "";
    }

    private static String extractJson(String llmOutput) {
        if (llmOutput == null) {
            return "{}";
        }
        int start = llmOutput.indexOf('{');
        int end = llmOutput.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return llmOutput.substring(start, end + 1).trim();
        }
        return "{}";
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    /**
     * 新建外送地址字段（对应 MCP {@code delivery-create-address}）。
     *
     * @param city          城市
     * @param contactName   联系人
     * @param phone         手机号
     * @param address       地址
     * @param addressDetail 门牌号
     */
    public record NewAddress(
            String city, String contactName, String phone, String address, String addressDetail) {

        /**
         * @return 是否满足 MCP 必填
         */
        public boolean isComplete() {
            return !city.isBlank() && !contactName.isBlank() && PHONE.matcher(phone).matches()
                    && !address.isBlank() && !addressDetail.isBlank();
        }
    }
}
