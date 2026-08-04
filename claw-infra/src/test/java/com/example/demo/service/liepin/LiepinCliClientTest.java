package com.example.demo.service.liepin;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiepinCliClientTest {

    @Test
    void buildCommandLine_includesJsonOutput() {
        LiepinCliClient client = new LiepinCliClient("liepin-cli", "", java.time.Duration.ofSeconds(30), "");
        List<String> cmd = client.buildCommandLine(List.of("job", "search", "--job-name", "Java"));

        assertEquals("liepin-cli", cmd.get(0));
        assertTrue(cmd.contains("--output"));
        assertEquals("json", cmd.get(cmd.size() - 1));
    }

    @Test
    void buildCommandLine_injectsTokenWhenConfigured() {
        LiepinCliClient client = new LiepinCliClient(
                "liepin-cli", "", java.time.Duration.ofSeconds(30), "liepin_user_token_test");
        List<String> cmd = client.buildCommandLine(List.of("resume", "get"));

        assertEquals("--token", cmd.get(1));
        assertEquals("liepin_user_token_test", cmd.get(2));
    }

    @Test
    void buildCommandLine_supportsNpxPrefix() {
        LiepinCliClient client = new LiepinCliClient("npx", "-y,liepin-cli", java.time.Duration.ofSeconds(30), "");
        List<String> cmd = client.buildCommandLine(List.of("auth", "status"));

        assertTrue(cmd.get(0).endsWith("npx") || cmd.get(0).endsWith("npx.cmd"));
        assertEquals("-y", cmd.get(1));
        assertEquals("liepin-cli", cmd.get(2));
    }
}
