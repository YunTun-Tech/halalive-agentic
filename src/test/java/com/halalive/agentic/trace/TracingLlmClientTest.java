package com.halalive.agentic.trace;

import com.halalive.agentic.orchestration.llm.LlmClient;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TracingLlmClientTest {

    private final LlmClient.ChatRequest req = new LlmClient.ChatRequest(
            "m1", List.of(new LlmClient.Message("user", "hi")), List.of(), 0.2);

    @Test
    void recordsLlmSpanWhenScopeActive() {
        List<TraceSpan> spans = new ArrayList<>();
        TraceScope scope = TraceScope.start("t1", spans::add, true);
        LlmClient client = new TracingLlmClient(r -> new LlmClient.ChatResponse("ok", List.of(), 12, 8));
        try (SpanHandle root = scope.startRoot(TraceSpan.Kind.RUN, "r")) {
            client.complete(req);
        }
        TraceScope.detach();
        TraceSpan llm = spans.stream().filter(s -> s.kind() == TraceSpan.Kind.LLM).findFirst().orElseThrow();
        assertEquals("llm.m1", llm.name());
        assertEquals("m1", llm.model());
        assertEquals(20, llm.totalTokens());
        assertEquals("halalive", llm.attributes().get("gen_ai.system"));
        assertEquals(TraceSpan.STATUS_OK, llm.status());
    }

    @Test
    void recordsErrorSpanAndRethrows() {
        List<TraceSpan> spans = new ArrayList<>();
        TraceScope scope = TraceScope.start("t2", spans::add, true);
        LlmClient client = new TracingLlmClient(r -> {
            throw new IllegalStateException("model down");
        });
        assertThrows(IllegalStateException.class, () -> client.complete(req));
        TraceScope.detach();
        TraceSpan llm = spans.stream().filter(s -> s.kind() == TraceSpan.Kind.LLM).findFirst().orElseThrow();
        assertEquals(TraceSpan.STATUS_ERROR, llm.status());
        assertTrue(llm.error().contains("model down"));
    }

    @Test
    void passesThroughWithoutScope() {
        LlmClient client = new TracingLlmClient(r -> new LlmClient.ChatResponse("ok", List.of(), 1, 1));
        assertEquals("ok", client.complete(req).content());
    }
}
