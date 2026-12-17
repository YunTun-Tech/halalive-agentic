package com.halalive.agentic.trace;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceDetailTest {

    @Test
    void captureIsNoopWhenDetailDisabled() {
        List<TraceDetail> out = new ArrayList<>();
        TraceScope scope = TraceScope.start("t1", SpanRecorder.noop(), true, out::add, false);
        try (SpanHandle h = scope.start(TraceSpan.Kind.LLM, "llm.m")) {
            h.detail(Map.of("k", "v"));
        }
        TraceScope.detach();
        assertTrue(out.isEmpty());
    }

    @Test
    void captureSanitizesAndRecordsWhenEnabled() {
        List<TraceDetail> out = new ArrayList<>();
        TraceScope scope = TraceScope.start("t1", SpanRecorder.noop(), true, out::add, true);
        try (SpanHandle h = scope.start(TraceSpan.Kind.LLM, "llm.m")) {
            h.detail(Map.of("msg", "mail a@b.com sk-abcdef123456", "big", "x".repeat(5000)));
        }
        TraceScope.detach();
        assertEquals(1, out.size());
        TraceDetail d = out.get(0);
        assertEquals("t1", d.traceId());
        assertEquals("LLM", d.kind());
        String msg = String.valueOf(d.payload().get("msg"));
        assertTrue(msg.contains("[email]"), msg);
        assertTrue(msg.contains("[key]"), msg);
        assertEquals(DetailSanitizer.MAX_STRING, String.valueOf(d.payload().get("big")).length());
    }

    @Test
    void recorderFailureNeverThrows() {
        TraceScope scope = TraceScope.start("t", SpanRecorder.noop(), true, d -> {
            throw new IllegalStateException("db down");
        }, true);
        try (SpanHandle h = scope.start(TraceSpan.Kind.TOOL, "tool.x")) {
            h.detail(Map.of("a", 1));
        }
        TraceScope.detach();
    }
}
