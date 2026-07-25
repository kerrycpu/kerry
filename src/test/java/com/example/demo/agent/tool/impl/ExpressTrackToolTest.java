package com.example.demo.agent.tool.impl;

import com.example.demo.service.express.ExpressOutcome;
import com.example.demo.service.express.ExpressService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * ExpressTrackTool 工具测试。
 */
class ExpressTrackToolTest {

    private final ExpressService expressService = mock(ExpressService.class);
    private final ExpressTrackTool tool = new ExpressTrackTool(expressService);

    @Test
    void execute_delegatesToService() {
        when(expressService.track("73115984252335", "圆通", ""))
                .thenReturn(ExpressOutcome.success("已签收"));

        String result = tool.execute("""
                {"tracking_no":"73115984252335","company":"圆通"}""");

        assertEquals("已签收", result);
        verify(expressService).track("73115984252335", "圆通", "");
    }

    @Test
    void execute_worksWithoutCompany() {
        when(expressService.track("73115984252335", "", ""))
                .thenReturn(ExpressOutcome.success("运输中"));

        String result = tool.execute("{\"tracking_no\":\"73115984252335\"}");

        assertEquals("运输中", result);
        verify(expressService).track("73115984252335", "", "");
    }
}
