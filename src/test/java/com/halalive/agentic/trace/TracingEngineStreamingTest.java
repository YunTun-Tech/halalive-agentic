package com.halalive.agentic.trace;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.event.AgentEventBus;
import com.halalive.agentic.event.DefaultAgentEventBus;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.AgentStreamSink;
import com.halalive.agentic.orchestration.StreamingAgentEngine;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TracingEngineStreamingTest {

    private final Agent agent = AgentBuilder.builder().model("m").instructions("i").build();

    static final class FakeStreamingEngine implements AgentEngine, StreamingAgentEngine {
        final AtomicInteger streamCalls = new AtomicInteger();

        @Override
        public CompletableFuture<AgentResult> execute(Agent a, AgentContext ctx) {
            return CompletableFuture.completedFuture(result());
        }

        @Override
        public CompletableFuture<AgentResult> executeStream(Agent a, AgentContext ctx, AgentStreamSink sink) {
            streamCalls.incrementAndGet();
            if (sink != null) {
                sink.onToken("hello");
                sink.onFinish(result());
            }
            return CompletableFuture.completedFuture(result());
        }

        private AgentResult result() {
            return AgentResult.builder().success(true).message("hello")
                    .output(Map.of("steps", 1, "promptTokens", 30, "completionTokens", 12))
                    .startedAt(Instant.now()).completedAt(Instant.now()).build();
        }
    }

    @Test
    void streamingRunRecordsTraceRootSpanAndEvent() {
        FakeStreamingEngine delegate = new FakeStreamingEngine();
        InMemoryTraceRecorder traces = new InMemoryTraceRecorder();
        List<TraceSpan> spans = new ArrayList<>();
        DefaultAgentEventBus bus = new DefaultAgentEventBus();
        List<String> topics = new ArrayList<>();
        bus.subscribe("agent.run.completed", e -> topics.add(e.getTopic()));

        TracingEngine engine = new TracingEngine(delegate, traces, "a1", "REACT",
                spans::add, TraceSampler.always(), bus);
        StringBuilder streamed = new StringBuilder();
        AgentStreamSink sink = new AgentStreamSink() {
            @Override
            public void onToken(String token) {
                streamed.append(token);
            }
        };

        AgentResult r = engine.executeStream(agent, AgentContext.builder()
                .input(Map.of("text", "hi")).build(), sink).join();

        assertTrue(r.isSuccess());
        assertEquals(1, delegate.streamCalls.get(), "流式委托走 executeStream 而不是被剥掉");
        assertEquals("hello", streamed.toString());
        assertEquals(1, traces.size());
        TraceSpan root = spans.stream().filter(s -> s.kind() == TraceSpan.Kind.RUN).findFirst().orElse(null);
        assertNotNull(root, "必须记录 RUN 根 span");
        assertEquals("agent.run.a1", root.name());
        assertEquals(42, root.totalTokens());
        assertEquals("a1", root.attributes().get("agent.type"));
        assertEquals(List.of("agent.run.completed"), topics);
        TraceScope.detach();
    }
}
