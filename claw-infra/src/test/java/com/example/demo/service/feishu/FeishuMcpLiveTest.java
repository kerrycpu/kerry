package com.example.demo.service.feishu;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 飞书 MCP 本地联调：需 feishu.app-id + feishu.app-secret；默认跳过，加 {@code -Dfeishu.live=true} 启用。
 *
 * <p>可通过 JVM 参数传入：{@code -Dfeishu.app-id=cli_xxx -Dfeishu.app-secret=xxx}</p>
 */
class FeishuMcpLiveTest {

    @Test
    void liveGetLoginStatus() {
        Assumptions.assumeTrue(Boolean.getBoolean("feishu.live"), "加 -Dfeishu.live=true 启用");

        String appId = System.getProperty("feishu.app-id", System.getenv("FEISHU_APP_ID"));
        String appSecret = System.getProperty("feishu.app-secret", System.getenv("FEISHU_APP_SECRET"));
        String uat = System.getProperty("feishu.user-access-token",
                System.getenv("FEISHU_USER_ACCESS_TOKEN") != null
                        ? System.getenv("FEISHU_USER_ACCESS_TOKEN") : "");
        String refresh = System.getProperty("feishu.user-refresh-token",
                System.getenv("FEISHU_USER_REFRESH_TOKEN") != null
                        ? System.getenv("FEISHU_USER_REFRESH_TOKEN") : "");
        Assumptions.assumeTrue(appId != null && !appId.isBlank(), "需 feishu.app-id 或 FEISHU_APP_ID");
        Assumptions.assumeTrue(appSecret != null && !appSecret.isBlank(), "需 feishu.app-secret 或 FEISHU_APP_SECRET");

        FeishuMcpClient client = new FeishuMcpClient(
                System.getProperty("feishu.mcp.command", "C:/Program Files/nodejs/npx.cmd"),
                "-y,feishu-user-plugin", true,
                Duration.ofSeconds(30), Duration.ofSeconds(60),
                appId, appSecret, "app", "", uat == null ? "" : uat, refresh == null ? "" : refresh);

        ObjectNode args = new ObjectMapper().createObjectNode();
        String result = client.callTool("get_login_status", args.toString());
        System.out.println(result);
        assertFalse(result.startsWith("错误"), result);
    }
}
