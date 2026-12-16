package com.halalive.agentic.trace;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceSpanTest {

    @Test
    void totalTokensAndStatusHelpers() {
        TraceSpan span = new TraceSpan("t1", "s1", null, TraceSpan.Kind.LLM, "llm.m",
                TraceSpan.STATUS_OK, 1L, 20L, 100, 40, 0.5, "m", null, null);
        assertEquals(140, span.totalTokens());
        assertFalse(span.isError());
        assertTrue(span.attributes().isEmpty());
    }

    @Test
    void attributesAreDefensivelyCopied() {
        Map<String, Object> attrs = new HashMap<>();
        attrs.put("k", "v");
        TraceSpan span = new TraceSpan("t", "s", null, TraceSpan.Kind.TOOL, "tool.x",
                TraceSpan.STATUS_ERROR, 0, 1, 0, 0, 0, null, "boom", attrs);
        attrs.put("k2", "v2");
        assertEquals(1, span.attributes().size());
        assertTrue(span.isError());
    }
}
