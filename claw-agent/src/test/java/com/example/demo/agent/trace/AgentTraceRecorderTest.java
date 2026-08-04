package com.example.demo.agent.trace;

import com.example.demo.agent.memory.h2.TraceStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * AgentTraceRecorder 链路记录测试。
 */
class AgentTraceRecorderTest {

    private TraceStore traceStore;
    private AgentTraceRecorder recorder;

    @BeforeEach
    void setUp() {
        traceStore = mock(TraceStore.class);
        recorder = new AgentTraceRecorder(traceStore);
    }

    @Test
    void finish_persistsFullSession() {
        recorder.begin("user-1", "北京天气", "text");
        recorder.setHandler("ChatHandler");
        recorder.mark("text");
        recorder.mark("llm");
        recorder.tool("weather", "北京", "晴");
        recorder.setFinalReply("北京今天晴");
        recorder.finish();

        verify(traceStore).saveTraceSession(any(AgentTraceSession.class));
    }

    @Test
    void finish_noOpWhenNotStarted() {
        recorder.finish();
        verifyNoInteractions(traceStore);
    }
}
