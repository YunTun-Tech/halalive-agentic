package com.halalive.agentic.trace;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentEngine;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 轨迹：成功记录输入输出/步数/工具/token，失败记录错误。
 */
class TracingEngineTest {

    private final Agent agent = AgentBuilder.builder().model("m").instructions("i").build();
    private final InMemoryTraceRecorder recorder = new InMemoryTraceRecorder();

    @Test
    void recordsSuccessfulRun() {
        AgentEngine delegate = (a, ctx) -> CompletableFuture.completedFuture(AgentResult.builder()
                .success(true).message("MOQ 5000")
                .output(Map.of("steps", 2, "promptTokens", 100, "completionTokens", 40))
                .toolCalls(List.of(AgentResult.ToolCallRecord.builder()
                        .toolName("order_status").success(true).build()))
                .startedAt(Instant.now()).completedAt(Instant.now()).build());

        new TracingEngine(delegate, recorder, "cs-agent", "REACT")
                .execute(agent, AgentContext.builder().input(Map.of("text", "客户问MOQ")).build()).join();

        AgentTrace trace = recorder.all().get(0);
        assertEquals("cs-agent", trace.agentId());
        assertEquals("REACT", trace.mode());
        assertEquals("客户问MOQ", trace.input());
        assertEquals("MOQ 5000", trace.output());
        assertEquals(2, trace.steps());
        assertEquals(1, trace.toolCalls().size());
        assertEquals("order_status", trace.toolCalls().get(0).name());
        assertEquals(140, trace.totalTokens());
        assertTrue(trace.success());
    }

    @Test
    void recordsFailureWithError() {
        AgentEngine delegate = (a, ctx) -> CompletableFuture.failedFuture(new IllegalStateException("model down"));

        new TracingEngine(delegate, recorder, "trade-agent", "TOOL_CALLING")
                .execute(agent, AgentContext.builder().input(Map.of("text", "x")).build())
                .exceptionally(t -> null).join();

        AgentTrace trace = recorder.all().get(0);
        assertFalse(trace.success());
        assertTrue(trace.error().contains("model down"));
    }

    @Test
    void recorderKeepsOnlyCapacity() {
        InMemoryTraceRecorder small = new InMemoryTraceRecorder(2);
        AgentEngine delegate = (a, ctx) -> CompletableFuture.completedFuture(
                AgentResult.builder().success(true).message("ok").build());
        TracingEngine engine = new TracingEngine(delegate, small, "a", "REACT");

        for (int i = 0; i < 3; i++) {
            engine.execute(agent, AgentContext.builder().input(Map.of("text", "t" + i)).build()).join();
        }
        assertEquals(2, small.size());
        assertEquals("t2", small.all().get(1).input(), "旧轨迹被挤出");
    }
}
