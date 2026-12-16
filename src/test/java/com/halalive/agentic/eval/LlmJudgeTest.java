package com.halalive.agentic.eval;

import com.halalive.agentic.orchestration.llm.LlmClient;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmJudgeTest {

    @Test
    void parsesFirstJsonObjectFromNoisyOutput() {
        LlmClient client = req -> new LlmClient.ChatResponse(
                "前缀 {\"score\":4,\"pass\":true,\"rationale\":\"ok\"} 后缀", List.of(), 10, 5);
        LlmJudge.Verdict v = new LlmJudge().judge(client, "rubric", "in", "out");
        assertEquals(4, v.score());
        assertTrue(v.pass());
        assertEquals("ok", v.rationale());
    }

    @Test
    void proseOutputFailsClosed() {
        LlmClient client = req -> new LlmClient.ChatResponse("我觉得还可以", List.of(), 1, 1);
        LlmJudge.Verdict v = new LlmJudge().judge(client, "rubric", "in", "out");
        assertEquals(0, v.score());
        assertFalse(v.pass());
        assertEquals("judge output not json", v.rationale());
    }

    @Test
    void clientErrorFailsClosedWithoutThrowing() {
        LlmClient client = req -> {
            throw new IllegalStateException("down");
        };
        LlmJudge.Verdict v = new LlmJudge().judge(client, "rubric", "in", "out");
        assertEquals(0, v.score());
        assertFalse(v.pass());
        assertTrue(v.rationale().startsWith("judge error"));
        assertEquals(0, new LlmJudge().judge(null, "rubric", "in", "out").score());
    }

    @Test
    void calibrationComputesAgreementAndKappa() {
        JudgeCalibration.Result perfect = JudgeCalibration.calc(
                List.of(true, false, true, false), List.of(true, false, true, false));
        assertEquals(1.0, perfect.agreement(), 1e-9);
        assertEquals(1.0, perfect.kappa(), 1e-9);

        JudgeCalibration.Result opposite = JudgeCalibration.calc(
                List.of(true, true, true, true), List.of(false, false, false, false));
        assertEquals(0.0, opposite.agreement(), 1e-9);
        assertEquals(0.0, opposite.kappa(), 1e-9);

        JudgeCalibration.Result half = JudgeCalibration.calc(
                List.of(true, true, false, false), List.of(true, false, true, false));
        assertEquals(0.5, half.agreement(), 1e-9);
        assertEquals(0.0, half.kappa(), 1e-9);
    }
}
