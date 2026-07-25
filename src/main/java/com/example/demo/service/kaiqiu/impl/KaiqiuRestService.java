package com.example.demo.service.kaiqiu.impl;

import com.example.demo.service.kaiqiu.KaiqiuOutcome;
import com.example.demo.service.kaiqiu.KaiqiuService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 开球网 REST 代理实现（参考 kaiqiu-pc 上游接口）。
 *
 * @see <a href="https://github.com/zeropo/kaiqiu-pc">zeropo/kaiqiu-pc</a>
 */
@Slf4j
@Service
public class KaiqiuRestService implements KaiqiuService {

    private static final String DEFAULT_BASE_URL =
            "https://kaiqiuwang.cc/xcx/public/index.php/api";

    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String account;
    private final String password;
    private final String openId;
    private final String defaultLat;
    private final String defaultLng;
    private final Duration authCacheTtl;
    private final RestTemplate restTemplate;

    private volatile AuthSession authSession;
    private final Object authLock = new Object();

    /**
     * Spring 注入构造函数。
     */
    @Autowired
    public KaiqiuRestService(
            ObjectMapper objectMapper,
            @Value("${kaiqiu.api.base-url:" + DEFAULT_BASE_URL + "}") String baseUrl,
            @Value("${kaiqiu.api.account:}") String account,
            @Value("${kaiqiu.api.password:}") String password,
            @Value("${kaiqiu.api.open-id:}") String openId,
            @Value("${kaiqiu.api.default-lat:30.21}") String defaultLat,
            @Value("${kaiqiu.api.default-lng:120.21}") String defaultLng,
            @Value("${kaiqiu.auth.cache-ttl:PT30M}") Duration authCacheTtl,
            @Value("${kaiqiu.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${kaiqiu.http.read-timeout:PT8S}") Duration readTimeout) {
        this(objectMapper, baseUrl, account, password, openId, defaultLat, defaultLng,
                authCacheTtl, createRestTemplate(connectTimeout, readTimeout));
    }

    /**
     * 测试用构造函数。
     */
    KaiqiuRestService(
            ObjectMapper objectMapper,
            String baseUrl,
            String account,
            String password,
            String openId,
            String defaultLat,
            String defaultLng,
            Duration authCacheTtl,
            RestTemplate restTemplate) {
        this.objectMapper = objectMapper;
        this.baseUrl = trimTrailingSlash(baseUrl);
        this.account = blankToEmpty(account);
        this.password = blankToEmpty(password);
        this.openId = blankToEmpty(openId);
        this.defaultLat = defaultLat;
        this.defaultLng = defaultLng;
        this.authCacheTtl = authCacheTtl;
        this.restTemplate = restTemplate;
    }

    @Override
    public KaiqiuOutcome listMatches(String city, int page) {
        int safePage = Math.max(page, 1);
        try {
            Map<String, String> body = new LinkedHashMap<>();
            body.put("lat", defaultLat);
            body.put("lng", defaultLng);
            body.put("sort", "2");
            body.put("page", String.valueOf(safePage));
            if (city != null && !city.isBlank()) {
                body.put("city", city.trim());
                body.put("cityName", city.trim());
            }
            JsonNode root = postForm("/match/lists", body, false);
            return parseApiRoot(root, this::formatMatchList);
        } catch (Exception e) {
            log.error("开球网赛事列表查询失败：{}", e.getClass().getSimpleName());
            return KaiqiuOutcome.failure("开球网查询暂时不可用，请稍后重试");
        }
    }

    @Override
    public KaiqiuOutcome getMatchDetail(String matchId) {
        if (matchId == null || matchId.isBlank()) {
            return KaiqiuOutcome.failure("请输入赛事 ID（match_id）");
        }
        try {
            Map<String, String> query = Map.of(
                    "id", matchId.trim(),
                    "lat", defaultLat,
                    "lng", defaultLng);
            JsonNode root = get("/enter/detail", query, false);
            return parseApiRoot(root, this::formatMatchDetail);
        } catch (Exception e) {
            log.error("开球网赛事详情查询失败：{}", e.getClass().getSimpleName());
            return KaiqiuOutcome.failure("开球网查询暂时不可用，请稍后重试");
        }
    }

    @Override
    public KaiqiuOutcome searchPlayer(String keyword, int page) {
        if (keyword == null || keyword.isBlank()) {
            return KaiqiuOutcome.failure("请输入选手名关键词");
        }
        int safePage = Math.max(page, 1);
        try {
            Map<String, String> query = Map.of(
                    "key", keyword.trim(),
                    "page", String.valueOf(safePage));
            JsonNode root = get("/user/lists", query, false);
            return parseApiRoot(root, node -> formatPlayerSearch(node, keyword.trim()));
        } catch (Exception e) {
            log.error("开球网选手搜索失败：{}", e.getClass().getSimpleName());
            return KaiqiuOutcome.failure("开球网查询暂时不可用，请稍后重试");
        }
    }

    @Override
    public KaiqiuOutcome getPlayerScore(String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return KaiqiuOutcome.failure("请输入选手比赛用名");
        }
        return resolveFirstPlayer(playerName.trim())
                .map(player -> {
                    if (hasCredentials()) {
                        String uid = player.path("uid").asText("");
                        KaiqiuOutcome detailed = fetchAdvProfile(uid, playerName.trim());
                        if (detailed.ok()) {
                            return detailed;
                        }
                    }
                    return KaiqiuOutcome.success(formatPlayerFromSearch(player, playerName.trim()));
                })
                .orElseGet(() -> KaiqiuOutcome.failure(
                        "未找到选手「" + playerName.trim() + "」，请确认比赛用名"));
    }

    @Override
    public KaiqiuOutcome getPlayerRecord(String playerName, int page) {
        KaiqiuOutcome configCheck = requireCredentials(
                "查询详细战绩需配置 KAIQIU_ACCOUNT、KAIQIU_PASSWORD、KAIQIU_OPEN_ID");
        if (configCheck != null) {
            return configCheck;
        }
        int safePage = Math.max(page, 1);
        return resolveFirstPlayer(playerName == null ? "" : playerName.trim())
                .map(player -> fetchPlayerGames(
                        player.path("uid").asText(""),
                        playerName.trim(),
                        safePage))
                .orElseGet(() -> KaiqiuOutcome.failure(
                        "未找到选手「" + playerName.trim() + "」，请确认比赛用名"));
    }

    private KaiqiuOutcome fetchAdvProfile(String uid, String playerName) {
        try {
            JsonNode root = get("/User/adv_profile", Map.of("uid", uid), true);
            return parseApiRoot(root, node -> formatAdvProfile(node, playerName, uid));
        } catch (Exception e) {
            log.error("开球网选手积分详情查询失败：{}", e.getClass().getSimpleName());
            return KaiqiuOutcome.failure("开球网查询暂时不可用，请稍后重试");
        }
    }

    private KaiqiuOutcome fetchPlayerGames(String uid, String playerName, int page) {
        try {
            JsonNode root = get("/User/getGames", Map.of(
                    "uid", uid,
                    "page", String.valueOf(page)), true);
            return parseApiRoot(root, node -> formatPlayerGames(node, playerName, page));
        } catch (Exception e) {
            log.error("开球网选手战绩查询失败：{}", e.getClass().getSimpleName());
            return KaiqiuOutcome.failure("开球网查询暂时不可用，请稍后重试");
        }
    }

    private Optional<JsonNode> resolveFirstPlayer(String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode root = get("/user/lists", Map.of("key", playerName, "page", "1"), false);
            if (root.path("code").asInt(-1) != 1) {
                return Optional.empty();
            }
            JsonNode list = extractPageList(root.path("data"));
            if (!list.isArray() || list.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(list.get(0));
        } catch (Exception e) {
            log.error("开球网解析选手信息失败：{}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private KaiqiuOutcome parseApiRoot(JsonNode root, java.util.function.Function<JsonNode, String> formatter) {
        int code = root.path("code").asInt(-1);
        String msg = root.path("msg").asText("");
        if (code != 1) {
            return KaiqiuOutcome.failure(msg.isBlank() ? "开球网返回错误（code=" + code + "）" : msg);
        }
        JsonNode data = root.path("data");
        return KaiqiuOutcome.success(formatter.apply(data));
    }

    private String formatMatchList(JsonNode data) {
        JsonNode list = extractPageList(data);
        if (!list.isArray() || list.isEmpty()) {
            return "未找到符合条件的积分赛";
        }
        StringBuilder sb = new StringBuilder("开球网积分赛列表：\n");
        int index = 0;
        for (JsonNode item : list) {
            index++;
            sb.append(index).append(". ")
                    .append(item.path("title").asText("未知赛事"))
                    .append("\n   ID：").append(item.path("eventid").asText("-"))
                    .append(" | 状态：").append(item.path("status").asText("-"))
                    .append("\n   时间：").append(item.path("starttime").asText("-"))
                    .append(" | 报名截止：").append(item.path("deadline").asText("-"))
                    .append("\n   地点：").append(formatLocation(item))
                    .append(" | 球馆：").append(item.path("arena_name").asText("-"))
                    .append(" | 报名：").append(item.path("membernum").asText("0")).append("人\n");
        }
        return sb.toString().trim();
    }

    private String formatMatchDetail(JsonNode data) {
        JsonNode detail = data.path("detail");
        if (detail.isMissingNode() || detail.isNull()) {
            detail = data;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("赛事：").append(detail.path("title").asText("未知赛事"))
                .append("\nID：").append(detail.path("eventid").asText("-"))
                .append("\n状态：").append(mapIfEnd(detail.path("ifend").asText("")))
                .append("\n时间：").append(detail.path("starttime").asText("-"))
                .append(" ~ ").append(detail.path("endtime").asText("-"))
                .append("\n报名：").append(detail.path("startenrolltime").asText("-"))
                .append(" 至 ").append(detail.path("deadline").asText("-"))
                .append("\n地点：").append(formatLocation(detail))
                .append("\n球馆：").append(detail.path("arena_name").asText("-"))
                .append("\n联系人：").append(detail.path("contact").asText("-"))
                .append(" ").append(detail.path("mobile").asText(""))
                .append("\n已报名：").append(detail.path("membernum").asText("0")).append("人");

        JsonNode items = data.path("items");
        if (items.isArray() && !items.isEmpty()) {
            sb.append("\n\n报名项目：\n");
            for (JsonNode item : items) {
                sb.append("- ").append(item.path("name").asText("项目"))
                        .append("（").append(item.path("match_type").asText("-")).append("）")
                        .append(" | ").append(item.path("condition").asText("-"))
                        .append(" | 费用 ").append(item.path("cost").asText("0")).append("元")
                        .append(" | ").append(item.path("curr_count").asText("0"))
                        .append("/").append(item.path("count").asText("0")).append("人\n");
            }
        }
        return sb.toString().trim();
    }

    private String formatPlayerSearch(JsonNode data, String keyword) {
        JsonNode list = extractPageList(data);
        if (!list.isArray() || list.isEmpty()) {
            return "未找到与「" + keyword + "」匹配的选手";
        }
        StringBuilder sb = new StringBuilder("选手搜索「" + keyword + "」结果：\n");
        int index = 0;
        for (JsonNode item : list) {
            index++;
            if (index > 10) {
                sb.append("…（仅展示前 10 条）");
                break;
            }
            sb.append(index).append(". ")
                    .append(displayName(item))
                    .append(" | UID：").append(item.path("uid").asText("-"))
                    .append(" | 积分：").append(item.path("score").asText("-"))
                    .append(" | ").append(item.path("residecity").asText(""))
                    .append("\n");
        }
        return sb.toString().trim();
    }

    private String formatAdvProfile(JsonNode data, String playerName, String uid) {
        StringBuilder sb = new StringBuilder();
        sb.append("选手：").append(data.path("realname").asText(playerName))
                .append("（").append(data.path("username").asText(playerName)).append("）")
                .append("\nUID：").append(uid)
                .append("\nChinaTT 积分：").append(data.path("score").asText("-"))
                .append(" | 历史最高：").append(data.path("maxscore").asText("-"))
                .append("\n全站排名：").append(data.path("rank").asText("-"))
                .append(" | 胜率：").append(data.path("rate").asText("-"))
                .append("\n胜负：").append(data.path("win").asText("0")).append("胜 ")
                .append(data.path("lose").asText("0")).append("负 / 共")
                .append(data.path("total").asText("0")).append("场")
                .append("\n所在：").append(data.path("resideprovince").asText(""))
                .append(" ").append(data.path("city").asText(""));
        return sb.toString().trim();
    }

    private String formatPlayerGames(JsonNode data, String playerName, int page) {
        JsonNode list = extractPageList(data);
        if (!list.isArray() || list.isEmpty()) {
            return "选手「" + playerName + "」暂无战绩记录";
        }
        StringBuilder sb = new StringBuilder("选手「" + playerName + "」战绩（第" + page + "页）：\n");
        int index = 0;
        for (JsonNode game : list) {
            index++;
            if (index > 15) {
                sb.append("…（仅展示前 15 条）");
                break;
            }
            sb.append("- ").append(game.path("dateline").asText("未知日期"))
                    .append(" | ").append(game.path("username1").asText("-"))
                    .append(" vs ").append(game.path("username2").asText("-"))
                    .append(" | 结果 ").append(mapGameResult(game.path("result1").asText("")))
                    .append(" | 积分变化 ").append(game.path("score1").asText("-"))
                    .append("\n");
        }
        return sb.toString().trim();
    }

    private String formatPlayerFromSearch(JsonNode player, String playerName) {
        StringBuilder sb = new StringBuilder();
        sb.append("选手：").append(displayName(player))
                .append("\nUID：").append(player.path("uid").asText("-"))
                .append("\nChinaTT 积分：").append(player.path("score").asText("-"))
                .append(" | 历史最高：").append(player.path("maxscore").asText("-"))
                .append(" | 历史最低：").append(player.path("minscore").asText("-"))
                .append("\n所在：").append(player.path("resideprovince").asText(""))
                .append(" ").append(player.path("residecity").asText(""));
        if (!hasCredentials()) {
            sb.append("\n\n（基础积分信息；配置开球网账号后可查看排名、胜率与详细战绩）");
        }
        return sb.toString().trim();
    }

    private JsonNode postForm(String path, Map<String, String> fields, boolean authenticated) throws Exception {
        if (authenticated) {
            ensureAuth();
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        fields.forEach(form::add);

        HttpHeaders headers = authenticated ? authHeaders() : publicHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        long started = System.nanoTime();
        try {
            String json = restTemplate.exchange(
                    URI.create(baseUrl + path),
                    HttpMethod.POST,
                    new HttpEntity<>(form, headers),
                    String.class).getBody();
            return objectMapper.readTree(json);
        } finally {
            log.info("LATENCY stage=kaiqiu_post path={} kaiqiuPostMs={}",
                    path, (System.nanoTime() - started) / 1_000_000);
        }
    }

    private JsonNode get(String path, Map<String, String> query, boolean authenticated) throws Exception {
        if (authenticated) {
            ensureAuth();
        }
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + path);
        query.forEach((key, value) -> {
            if (value != null && !value.isBlank()) {
                builder.queryParam(key, value);
            }
        });
        URI uri = builder.build().encode().toUri();

        long started = System.nanoTime();
        try {
            HttpHeaders headers = authenticated ? authHeaders() : publicHeaders();
            String json = restTemplate.exchange(
                    uri, HttpMethod.GET, new HttpEntity<>(headers), String.class).getBody();
            return objectMapper.readTree(json);
        } finally {
            log.info("LATENCY stage=kaiqiu_get path={} kaiqiuGetMs={}",
                    path, (System.nanoTime() - started) / 1_000_000);
        }
    }

    private void ensureAuth() throws Exception {
        AuthSession cached = authSession;
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return;
        }
        synchronized (authLock) {
            cached = authSession;
            if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
                return;
            }
            authSession = login();
        }
    }

    private AuthSession login() throws Exception {
        if (account.isBlank() || password.isBlank() || openId.isBlank()) {
            throw new IllegalStateException("开球网账号未配置");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("account", account);
        form.add("password", password);
        form.add("open_id", openId);

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        String json = restTemplate.exchange(
                URI.create(baseUrl + "/user/login"),
                HttpMethod.POST,
                new HttpEntity<>(form, headers),
                String.class).getBody();

        JsonNode root = objectMapper.readTree(json);
        if (root.path("code").asInt(-1) != 1) {
            throw new IllegalStateException(root.path("msg").asText("开球网登录失败"));
        }
        JsonNode userinfo = root.path("data").path("userinfo");
        String token = userinfo.path("token").asText("");
        if (token.isBlank()) {
            throw new IllegalStateException("开球网登录未返回 token");
        }
        String userId = firstNonBlank(
                userinfo.path("user_id").asText(""),
                userinfo.path("id").asText(""));
        log.info("开球网静默登录成功 userId={}", blankToDash(userId));
        return new AuthSession(token, userId, Instant.now().plus(authCacheTtl));
    }

    private HttpHeaders authHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        AuthSession session = authSession;
        if (session != null && session.token() != null && !session.token().isBlank()) {
            headers.set("token", session.token());
            if (session.userId() != null && !session.userId().isBlank()) {
                headers.set("user_id", session.userId());
            }
        }
        return headers;
    }

    private HttpHeaders publicHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        return headers;
    }

    private boolean hasCredentials() {
        return !account.isBlank() && !password.isBlank() && !openId.isBlank();
    }

    private KaiqiuOutcome requireCredentials(String purpose) {
        if (!hasCredentials()) {
            return KaiqiuOutcome.failure(
                    purpose + "，请在 application-local.properties 设置 "
                            + "KAIQIU_ACCOUNT、KAIQIU_PASSWORD、KAIQIU_OPEN_ID");
        }
        return null;
    }

    private static JsonNode extractPageList(JsonNode data) {
        if (data.isArray()) {
            return data;
        }
        JsonNode nested = data.path("data");
        if (nested.isArray()) {
            return nested;
        }
        return data.path("list");
    }

    private static String formatLocation(JsonNode node) {
        String province = node.path("province").asText("");
        String city = node.path("city").asText("");
        String location = node.path("location").asText("");
        List<String> parts = new ArrayList<>();
        if (!province.isBlank()) {
            parts.add(province);
        }
        if (!city.isBlank() && !city.equals(province)) {
            parts.add(city);
        }
        if (!location.isBlank()) {
            parts.add(location);
        }
        return parts.isEmpty() ? "-" : String.join(" ", parts);
    }

    private static String displayName(JsonNode item) {
        String realname = item.path("realname").asText("");
        String username = item.path("username2").asText("");
        if (!realname.isBlank()) {
            return realname;
        }
        if (!username.isBlank()) {
            return username;
        }
        return item.path("username").asText("未知");
    }

    private static String mapIfEnd(String code) {
        return switch (code) {
            case "0" -> "进行中";
            case "1" -> "已结束";
            case "2" -> "已结束且积分已计算";
            default -> code.isBlank() ? "未知" : "状态码 " + code;
        };
    }

    private static String mapGameResult(String result) {
        return switch (result) {
            case "2" -> "胜";
            case "1" -> "负";
            case "0" -> "平/未完成";
            default -> result.isBlank() ? "-" : result;
        };
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return DEFAULT_BASE_URL;
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String blankToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "-" : value.trim();
    }

    private static RestTemplate createRestTemplate(
            Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }

    private record AuthSession(String token, String userId, Instant expiresAt) {}
}
