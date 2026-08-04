package com.example.demo.service.drawio;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Draw.io MCP 本地联调：需 Node.js + npx；默认跳过，加 {@code -Ddrawio.live=true} 启用。
 */
class DrawioMcpLiveTest {

    @Test
    void liveOpenDrawioMermaid() {
        Assumptions.assumeTrue(Boolean.getBoolean("drawio.live"), "加 -Ddrawio.live=true 启用");

        DrawioMcpClient client = new DrawioMcpClient(
                System.getProperty("drawio.mcp.command", "C:/Program Files/nodejs/npx.cmd"),
                "-y,@drawio/mcp", true, Duration.ofSeconds(60));

        ObjectNode args = new ObjectMapper().createObjectNode();
        args.put("content", """
                flowchart TD
                    A["用户"] --> B["登录"]
                    B --> C["首页"]
                """);

        String result = client.callTool("open_drawio_mermaid", args.toString());
        System.out.println(result);
        assertFalse(result.startsWith("错误"), result);
        assertTrue(result.contains("draw.io") || result.contains("http"),
                "应返回 draw.io 链接: " + result);
    }
}
