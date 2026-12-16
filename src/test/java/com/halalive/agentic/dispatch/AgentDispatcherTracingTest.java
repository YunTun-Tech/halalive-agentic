package com.halalive.agentic.dispatch;

import com.halalive.agentic.blueprint.AgentBlueprint;
import com.halalive.agentic.blueprint.BlueprintRegistry;
import com.halalive.agentic.blueprint.ExecutionMode;
import com.halalive.agentic.observe.InMemoryMetricsSink;
import com.halalive.agentic.orchestration.llm.LlmClient;
import com.halalive.agentic.trace.InMemoryTraceRecorder;
import com.halalive.agentic.trace.TraceSampler;
import com.halalive.agentic.trace.TraceSpan;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentDispatcherTracingTest {

    @Test
    void dispatcherWiresTraceMetricsAndSpans() {
        BlueprintRegistry registry = BlueprintRegistry.empty();
        registry.register(AgentBlueprint.builder()
                .id("demo").model("m").instructions("i")
                .mode(ExecutionMode.REACT).build());
        LlmClient llm = req -> new LlmClient.ChatResponse("pong", List.of(), 7, 3);

        InMemoryTraceRecorder traces = new InMemoryTraceRecorder();
        InMemoryMetricsSink sink = new InMemoryMetricsSink();
        List<TraceSpan> spans = new ArrayList<>();

        AgentDispatcher dispatcher = new AgentDispatcher(registry, llm, sink, traces,
                spans::add, TraceSampler.always(), null);

        var result = dispatcher.execute("demo", "task-1", Map.of("text", "ping"));

        assertTrue(result.isSuccess());
        assertTrue(traces.size() >= 1, "整轮 AgentTrace 必须有");
        assertTrue(spans.stream().anyMatch(s -> s.kind() == TraceSpan.Kind.RUN), "根 span 必须有");
        assertNotNull(sink.counters().keySet().stream()
                .filter(k -> k.startsWith("agent_run_total")).findFirst().orElse(null),
                "指标必须打点");
    }
}
