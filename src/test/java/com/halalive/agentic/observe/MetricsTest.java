package com.halalive.agentic.observe;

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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 指标装饰器：成功/失败都打点；监控异常不外溢。
 */
class MetricsTest {

    private final InMemoryMetricsSink sink = new InMemoryMetricsSink();
    private final ExecutionMetrics metrics = new ExecutionMetrics(sink);
    private final Agent agent = AgentBuilder.builder().model("m").instructions("i").build();

    @Test
    void recordsSuccessWithStepsAndToolCalls() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(result(true, 3, 2));
        new MeteredEngine(engine, metrics, "cs-agent", "REACT")
                .execute(agent, AgentContext.builder().input(Map.of("text", "hi")).build()).join();

        Map<String, String> tags = Map.of("agent", "cs-agent", "mode", "REACT", "outcome", "success");
        assertEquals(1, sink.counter("agent_run_total", tags));
        assertEquals(1, sink.samples("agent_run_ms", tags).size());
        assertEquals(3.0, sink.samples("agent_steps", tags).get(0), 1e-9);
        assertEquals(2.0, sink.samples("agent_tool_calls", tags).get(0), 1e-9);
    }

    @Test
    void recordsTotalTokens() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(AgentResult.builder()
                .success(true).message("ok")
                .output(Map.of("steps", 1, "totalTokens", 1200))
                .startedAt(Instant.now()).completedAt(Instant.now()).build());
        new MeteredEngine(engine, metrics, "t", "REACT")
                .execute(agent, AgentContext.builder().input(Map.of("text", "x")).build()).join();

        assertEquals(1200, sink.counter("agent_tokens_total",
                Map.of("agent", "t", "mode", "REACT", "outcome", "success")));
    }

    @Test
    void recordsExceptionAsErrorOutcome() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.failedFuture(new IllegalStateException("boom"));
        new MeteredEngine(engine, metrics, "cs-agent", "REACT")
                .execute(agent, AgentContext.builder().input(Map.of("text", "hi")).build())
                .exceptionally(t -> null).join();

        assertEquals(1, sink.counter("agent_run_total",
                Map.of("agent", "cs-agent", "mode", "REACT", "outcome", "error")));
    }

    @Test
    void failingResultIsCountedAsFailed() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(result(false, 1, 0));
        new MeteredEngine(engine, metrics, "t", "PLAN_EXECUTE")
                .execute(agent, AgentContext.builder().input(Map.of("text", "x")).build()).join();

        assertEquals(1, sink.counter("agent_run_total",
                Map.of("agent", "t", "mode", "PLAN_EXECUTE", "outcome", "failed")));
    }

    @Test
    void sinkFailureNeverBreaksExecution() {
        MetricsSink broken = new MetricsSink() {
            @Override
            public void count(String name, Map<String, String> tags, long delta) {
                throw new IllegalStateException("monitoring down");
            }

            @Override
            public void observe(String name, Map<String, String> tags, double value) {
                throw new IllegalStateException("monitoring down");
            }
        };
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(result(true, 1, 0));

        AgentResult r = new MeteredEngine(engine, new ExecutionMetrics(broken), "x", "REACT")
                .execute(agent, AgentContext.builder().input(Map.of("text", "y")).build()).join();

        assertTrue(r.isSuccess(), "监控挂了不影响结果");
    }

    private AgentResult result(boolean success, int steps, int toolCalls) {
        return AgentResult.builder()
                .success(success)
                .message(success ? "ok" : "failed")
                .output(Map.of("steps", steps, "toolCalls", toolCalls))
                .startedAt(Instant.now()).completedAt(Instant.now())
                .build();
    }

    @SuppressWarnings("unused")
    private final List<Integer> unused = List.of();
}
