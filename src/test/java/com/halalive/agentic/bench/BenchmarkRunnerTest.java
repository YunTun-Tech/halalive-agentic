package com.halalive.agentic.bench;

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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 基准：逐条判定、汇总通过率、耗时分位、markdown 输出。
 */
class BenchmarkRunnerTest {

    private final Agent agent = AgentBuilder.builder().model("m").instructions("i").build();

    @Test
    void aggregatesTokensAndEstimatesCost() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(AgentResult.builder()
                .success(true).message("ok")
                .output(Map.of("steps", 1, "promptTokens", 1000, "completionTokens", 500))
                .startedAt(Instant.now()).completedAt(Instant.now()).build());

        BenchmarkReport report = new BenchmarkRunner().run(engine, agent,
                List.of(new BenchmarkCase("c1", "x")));

        assertEquals(1500, report.totalTokens());
        assertEquals(1000, report.rows().get(0).promptTokens());
        assertEquals(0.002, report.cost(0.001, 0.002), 1e-9);
        assertTrue(report.toMarkdown().contains("tokens 1500"));
    }

    @Test
    void gatePassesWithinThresholds() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(AgentResult.builder()
                .success(true).message("MOQ 5000")
                .output(Map.of("steps", 1))
                .startedAt(Instant.now()).completedAt(Instant.now()).build());

        BenchmarkReport report = new BenchmarkRunner().run(engine, agent,
                List.of(new BenchmarkCase("c1", "MOQ", "5000")));
        BenchmarkGate.GateResult gate = BenchmarkGate.evaluate(report, BenchmarkThresholds.defaults());

        assertTrue(gate.passed(), gate.reason());
    }

    @Test
    void gateReportsEachViolation() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(AgentResult.builder()
                .success(true).message("不知道")
                .output(Map.of("steps", 1))
                .startedAt(Instant.now()).completedAt(Instant.now()).build());

        BenchmarkReport report = new BenchmarkRunner().run(engine, agent,
                List.of(new BenchmarkCase("c1", "MOQ", "5000")));
        BenchmarkGate.GateResult gate = BenchmarkGate.evaluate(report,
                new BenchmarkThresholds(0.9, 5000, 0));

        assertTrue(!gate.passed());
        assertTrue(gate.reason().contains("passRate"));
        assertTrue(gate.reason().contains("c1 missing: 5000"));
    }


    @Test
    void aggregatesPassRateAndLatency() {
        AgentEngine engine = (a, ctx) -> {
            String q = String.valueOf(ctx.getInput().get("text"));
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            String answer = q.contains("MOQ") ? "MOQ 是 5000 件" : "不知道";
            return CompletableFuture.completedFuture(AgentResult.builder()
                    .success(true).message(answer)
                    .output(Map.of("steps", 2))
                    .startedAt(Instant.now()).completedAt(Instant.now()).build());
        };

        List<BenchmarkCase> cases = List.of(
                new BenchmarkCase("c1", "MOQ 多少", "MOQ"),
                new BenchmarkCase("c2", "MOQ 和交期", "5000"),
                new BenchmarkCase("c3", "有什么认证", "HACCP"));

        BenchmarkReport report = new BenchmarkRunner().run(engine, agent, cases);

        assertEquals(3, report.total());
        assertEquals(2, report.passed());
        assertEquals(2.0 / 3, report.passRate(), 1e-9);
        assertTrue(report.avgMs() >= 5);
        assertTrue(report.p95Ms() >= report.p50Ms());
        assertEquals("c3", report.rows().get(2).caseId());
        assertTrue(report.rows().get(2).error().contains("missing"));
    }

    @Test
    void repeatsRunEachCaseMultipleTimes() {
        AtomicInteger calls = new AtomicInteger();
        AgentEngine engine = (a, ctx) -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(AgentResult.builder()
                    .success(true).message("ok")
                    .output(Map.of("steps", 1))
                    .startedAt(Instant.now()).completedAt(Instant.now()).build());
        };

        new BenchmarkRunner(3).run(engine, agent, List.of(
                new BenchmarkCase("a", "x"), new BenchmarkCase("b", "y")));

        assertEquals(6, calls.get(), "2 用例 × 3 次");
    }

    @Test
    void markdownIsCopyPasteable() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(AgentResult.builder()
                .success(true).message("MOQ 5000")
                .output(Map.of("steps", 1))
                .startedAt(Instant.now()).completedAt(Instant.now()).build());

        String md = new BenchmarkRunner().run(engine, agent,
                List.of(new BenchmarkCase("c1", "MOQ", "5000"))).toMarkdown();

        assertTrue(md.startsWith("| 用例 | 结果 |"));
        assertTrue(md.contains("| c1 | PASS |"));
        assertTrue(md.contains("通过 1/1 (100%)"));
    }

    @Test
    void failureWithoutExpectationStillFailsOnEngineError() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.failedFuture(new IllegalStateException("boom"));

        BenchmarkReport report = new BenchmarkRunner().run(engine, agent,
                List.of(new BenchmarkCase("c1", "x")));

        assertEquals(0, report.passed());
        assertTrue(report.rows().get(0).error().contains("boom"));
    }
}
