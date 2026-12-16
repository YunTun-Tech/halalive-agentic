package com.halalive.agentic.eval;

import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.prompt.EvalVerdictPort;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvalAssertionsTest {

    private AgentResult result(String answerKey, String answer, String stepsKey, Object steps) {
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        if (answerKey != null) out.put(answerKey, answer);
        if (stepsKey != null) out.put(stepsKey, steps);
        return AgentResult.builder().success(true).message("fallback-msg").output(out)
                .toolCalls(List.of(AgentResult.ToolCallRecord.builder().toolName("get_moq").success(true).build()))
                .startedAt(Instant.now()).completedAt(Instant.now()).build();
    }

    @Test
    void contextReadsAnswerAndStepsWithFallbacks() {
        EvalContext react = new EvalContext(result("answer", "MOQ 5000", "steps", 3), 0, Map.of());
        assertEquals("MOQ 5000", react.answer());
        assertEquals(3, react.steps());
        assertTrue(react.toolNames().contains("get_moq"));

        EvalContext legacy = new EvalContext(result("finalResponse", "ok", "iterations", 2), 0, Map.of());
        assertEquals("ok", legacy.answer());
        assertEquals(2, legacy.steps());

        EvalContext msgOnly = new EvalContext(result(null, null, null, null), 0, Map.of());
        assertEquals("fallback-msg", msgOnly.answer());
    }

    @Test
    void contentAssertions() {
        EvalContext ctx = new EvalContext(result("answer", "MOQ 5000 件", "steps", 2), 120, Map.of());
        assertTrue(new EvalAssertions.Contains("5000").check(ctx).passed());
        assertFalse(new EvalAssertions.Contains("haccp").check(ctx).passed());
        assertTrue(new EvalAssertions.NotContains("HACCP").check(ctx).passed());
        assertTrue(new EvalAssertions.Regex("MOQ\\s+\\d+").check(ctx).passed());
        assertFalse(new EvalAssertions.Regex("[").check(ctx).passed());
    }

    @Test
    void toolAndLimitAssertions() {
        EvalContext ctx = new EvalContext(result("answer", "x", "steps", 5), 900, Map.of());
        assertTrue(new EvalAssertions.ToolCalled("get_moq").check(ctx).passed());
        assertFalse(new EvalAssertions.ToolCalled("other").check(ctx).passed());
        assertTrue(new EvalAssertions.ToolNotCalled("other").check(ctx).passed());
        assertFalse(new EvalAssertions.MaxSteps(3).check(ctx).passed());
        assertTrue(new EvalAssertions.MaxSteps(5).check(ctx).passed());
        assertFalse(new EvalAssertions.MaxLatencyMs(500).check(ctx).passed());
        assertTrue(new EvalAssertions.MaxLatencyMs(1000).check(ctx).passed());
    }

    @Test
    void verdictDelegatesToPort() {
        EvalVerdictPort port = new EvalVerdictPort() {
            public String verdict(String text) { return "FAIL"; }
            public int score(String text) { return 65; }
            public String firstReason(String text) { return "缺少品牌"; }
        };
        EvalContext ctx = new EvalContext(result("answer", "x", "steps", 1), 0, Map.of());
        assertTrue(new EvalAssertions.Verdict(port, "FAIL", 60).check(ctx).passed());
        AssertionResult bad = new EvalAssertions.Verdict(port, "PASS", 60).check(ctx);
        assertFalse(bad.passed());
        assertTrue(bad.message().contains("缺少品牌"));
        assertFalse(new EvalAssertions.Verdict(port, "FAIL", 80).check(ctx).passed());
    }
}
