package com.halalive.agentic.trace;

import com.halalive.agentic.agent.AgentContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceScopeTest {

    @Test
    void nestedSpansLinkParentAndCloseIdempotently() {
        List<TraceSpan> out = new ArrayList<>();
        TraceScope scope = TraceScope.start("trace-1", out::add, true);
        try (SpanHandle root = scope.startRoot(TraceSpan.Kind.RUN, "agent.run.crm")) {
            try (SpanHandle step = scope.start(TraceSpan.Kind.STEP, "react.step.1")) {
                try (SpanHandle llm = scope.start(TraceSpan.Kind.LLM, "llm.m")) {
                    llm.tokens(10, 5);
                }
            }
            root.tokens(10, 5);
        }
        assertEquals(3, out.size());
        TraceSpan llm = out.stream().filter(s -> s.kind() == TraceSpan.Kind.LLM).findFirst().orElseThrow();
        TraceSpan step = out.stream().filter(s -> s.kind() == TraceSpan.Kind.STEP).findFirst().orElseThrow();
        TraceSpan root = out.stream().filter(s -> s.kind() == TraceSpan.Kind.RUN).findFirst().orElseThrow();
        assertNull(root.parentSpanId());
        assertEquals(root.spanId(), step.parentSpanId());
        assertEquals(step.spanId(), llm.parentSpanId());
        assertEquals("trace-1", llm.traceId());
        assertEquals(15, llm.totalTokens());
        TraceScope.detach();
    }

    @Test
    void errorSpanIsKeptEvenWhenNotSampled() {
        List<TraceSpan> out = new ArrayList<>();
        TraceScope scope = TraceScope.start("t", out::add, false);
        try (SpanHandle root = scope.startRoot(TraceSpan.Kind.RUN, "r")) {
            try (SpanHandle tool = scope.start(TraceSpan.Kind.TOOL, "tool.x")) {
                tool.error("boom");
            }
        }
        assertEquals(1, out.size(), "仅 ERROR span 被保留");
        assertEquals("tool.x", out.get(0).name());
        assertEquals(TraceSpan.STATUS_ERROR, out.get(0).status());
        TraceScope.detach();
    }

    @Test
    void scopeFlowsIntoWorkerThreadViaContext() throws Exception {
        List<TraceSpan> out = new ArrayList<>();
        TraceScope scope = TraceScope.start("t-ctx", out::add, true);
        Map<String, Object> ext = new LinkedHashMap<>();
        ext.put(TraceScope.EXT_KEY, scope);
        AgentContext ctx = AgentContext.builder().extensions(ext).build();
        assertEquals(scope, TraceScope.from(ctx));

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            String seen = pool.submit(() -> {
                TraceScope s = TraceScope.from(ctx);
                assertNotNull(s);
                try (SpanHandle h = s.start(TraceSpan.Kind.TOOL, "tool.pool")) {
                    h.attr("k", "v");
                }
                return s.traceId();
            }).get();
            assertEquals("t-ctx", seen);
        } finally {
            pool.shutdownNow();
            TraceScope.detach();
        }
        assertTrue(out.stream().anyMatch(s -> s.name().equals("tool.pool")));
    }
}
