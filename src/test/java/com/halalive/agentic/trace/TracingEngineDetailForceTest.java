package com.halalive.agentic.trace;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.llm.LlmClient;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TracingEngineDetailForceTest {

    private final Agent agent = AgentBuilder.builder().model("m").instructions("i").build();

    @Test
    void forceFlagCollectsRootDetailEvenWhenGloballyDisabled() {
        List<TraceDetail> details = new ArrayList<>();
        TracingEngine engine = new TracingEngine((a, ctx) -> CompletableFuture.completedFuture(
                AgentResult.builder().success(true).message("answer-1")
                        .output(Map.of("steps", 1)).startedAt(Instant.now()).completedAt(Instant.now()).build()),
                TraceRecorder.noop(), "demo", "REACT",
                SpanRecorder.noop(), TraceSampler.always(), null, details::add, false);

        Map<String, Object> ext = new LinkedHashMap<>();
        ext.put(TracingEngine.DETAIL_FORCE_KEY, true);
        engine.execute(agent, AgentContext.builder().input(Map.of("text", "hello"))
                .extensions(ext).build()).join();

        TraceDetail root = details.stream().filter(d -> "RUN".equals(d.kind())).findFirst().orElse(null);
        assertTrue(root != null, "force 开启必须采集根 detail");
        assertEquals("hello", root.payload().get("input"));
        assertEquals("answer-1", root.payload().get("output"));
        TraceScope.detach();
    }

    @Test
    void noDetailWithoutForceOrGlobalFlag() {
        List<TraceDetail> details = new ArrayList<>();
        TracingEngine engine = new TracingEngine((a, ctx) -> CompletableFuture.completedFuture(
                AgentResult.builder().success(true).message("ok").build()),
                TraceRecorder.noop(), "demo", "REACT",
                SpanRecorder.noop(), TraceSampler.always(), null, details::add, false);
        engine.execute(agent, AgentContext.builder().input(Map.of("text", "hi")).build()).join();
        assertTrue(details.isEmpty());
        TraceScope.detach();
    }

    @Test
    void llmClientRecordsRequestAndResponseDetail() {
        List<TraceDetail> details = new ArrayList<>();
        TraceScope scope = TraceScope.start("t-llm", SpanRecorder.noop(), true, details::add, true);
        LlmClient client = new TracingLlmClient(req -> new LlmClient.ChatResponse("reply",
                List.of(), 11, 7));
        try (SpanHandle root = scope.startRoot(TraceSpan.Kind.RUN, "r")) {
            client.complete(new LlmClient.ChatRequest("m1",
                    List.of(new LlmClient.Message("user", "hi a@b.com")), List.of(), 0.2));
        }
        TraceScope.detach();
        TraceDetail llm = details.stream().filter(d -> "LLM".equals(d.kind())).findFirst().orElseThrow();
        assertEquals("m1", llm.payload().get("model"));
        String json = String.valueOf(llm.payload());
        assertTrue(json.contains("[email]"), json);
        assertTrue(json.contains("reply"), json);
    }
}
