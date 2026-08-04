package com.example.demo.agent.tool.impl;

import com.example.demo.service.liepin.LiepinCliClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LiepinToolTest {

    private final LiepinCliClient client = mock(LiepinCliClient.class);
    private final LiepinTool tool = new LiepinTool(client);

    @Test
    void execute_searchRequiresKeyword() {
        String result = tool.execute("{\"action\":\"search\"}");
        assertTrue(result.contains("keyword"));
    }

    @Test
    void execute_applyRequiresJobKind() throws Exception {
        String result = tool.execute("{\"action\":\"apply\",\"job_id\":\"123\"}");
        assertTrue(result.contains("job_kind"));
    }

    @Test
    void execute_searchDelegatesToClient() throws Exception {
        when(client.jobSearch("Java", "杭州", 2)).thenReturn("{\"jobs\":[]}");

        String result = tool.execute("""
                {"action":"search","keyword":"Java","city":"杭州","page":"2"}""");

        assertTrue(result.contains("jobs"));
        verify(client).jobSearch("Java", "杭州", 2);
    }

    @Test
    void execute_resumeDelegatesToClient() throws Exception {
        when(client.resumeGet()).thenReturn("{\"name\":\"张三\"}");

        String result = tool.execute("{\"action\":\"resume\"}");

        assertTrue(result.contains("张三"));
    }

    @Test
    void execute_tokenErrorIncludesSetupHint() throws Exception {
        when(client.resumeGet()).thenThrow(new java.io.IOException("未配置 LIEPIN_USER_TOKEN"));

        String result = tool.execute("{\"action\":\"resume\"}");

        assertTrue(result.contains("LIEPIN_USER_TOKEN"));
        assertTrue(result.contains("liepin.com/mcp/server"));
    }
}
