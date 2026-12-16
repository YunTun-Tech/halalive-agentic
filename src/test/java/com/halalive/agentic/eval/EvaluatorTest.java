package com.halalive.agentic.eval;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentEngine;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvaluatorTest {

    private final Agent agent = AgentBuilder.builder().model("m").instructions("i").build();

    private AgentResult ok(String msg, int steps, int pt, int ct) {
        return AgentResult.builder().success(true).message(msg)
                .output(Map.of("answer", msg, "steps", steps, "promptTokens", pt, "completionTokens", ct))
                .startedAt(Instant.now()).completedAt(Instant.now()).build();
    }

    private EvalDataset.Dataset dataset(EvalDataset.Case... cases) {
        return new EvalDataset.Dataset("d", 1, List.of(cases));
    }

    @Test
    void passesAllCasesAndReportsCiAndLatency() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(ok("MOQ 5000", 2, 10, 5));
        EvalReport r = new Evaluator().run(engine, agent, dataset(
                new EvalDataset.Case("c1", Map.of("text", "q1"), List.of(new EvalAssertions.Contains("5000")), List.of()),
                new EvalDataset.Case("c2", Map.of("text", "q2"), List.of(new EvalAssertions.MaxSteps(3)), List.of())));

        assertEquals(2, r.total());
        assertEquals(2, r.passed());
        assertEquals(1.0, r.passRate(), 1e-9);
        assertTrue(r.ciLow() > 0 && r.ciHigh() <= 1.0);
        assertTrue(r.p95Ms() >= r.p50Ms());
        assertEquals(30, r.totalTokens());
        assertTrue(r.toMarkdown().contains("通过 2/2 (100%)"));
        assertTrue(r.toMarkdown().contains("95%CI"));
    }

    @Test
    void failedAssertionIsReportedWithType() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.completedFuture(ok("不知道", 1, 1, 1));
        EvalReport r = new Evaluator().run(engine, agent, dataset(
                new EvalDataset.Case("c1", Map.of("text", "q"), List.of(new EvalAssertions.Contains("5000")), List.of())));
        EvalReport.Row row = r.rows().get(0);
        assertFalse(row.passed());
        assertTrue(row.failures().stream().anyMatch(f -> f.startsWith("contains: missing: 5000")), row.failures().toString());
    }

    @Test
    void slowCaseTimesOutWithoutHangingBatch() {
        AgentEngine engine = (a, ctx) -> CompletableFuture.supplyAsync(() -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException ignored) {
            }
            return ok("late", 1, 0, 0);
        });
        long t0 = System.currentTimeMillis();
        EvalReport r = new Evaluator().run(engine, agent, dataset(
                new EvalDataset.Case("c1", Map.of("text", "q"), List.of(), List.of())),
                new Evaluator.Options(1, 1, 100));
        long cost = System.currentTimeMillis() - t0;
        assertFalse(r.rows().get(0).passed());
        assertTrue(r.rows().get(0).error().contains("TimeoutException"), r.rows().get(0).error());
        assertTrue(cost < 450, "不能等慢用例自己跑完，耗时=" + cost);
    }

    @Test
    void runsCasesConcurrently() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger max = new AtomicInteger();
        AgentEngine engine = (a, ctx) -> CompletableFuture.supplyAsync(() -> {
            int cur = running.incrementAndGet();
            max.accumulateAndGet(cur, Math::max);
            try {
                Thread.sleep(60);
            } catch (InterruptedException ignored) {
            }
            running.decrementAndGet();
            return ok("ok", 1, 0, 0);
        });
        List<EvalDataset.Case> cases = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            cases.add(new EvalDataset.Case("c" + i, Map.of("text", "q" + i), List.of(), List.of()));
        }
        new Evaluator().run(engine, agent, new EvalDataset.Dataset("d", 1, cases),
                new Evaluator.Options(1, 4, 5000));
        assertTrue(max.get() >= 2, "maxConcurrent=" + max.get());
    }

    @Test
    void eachCaseGetsFreshSession() {
        List<Object> sessions = Collections.synchronizedList(new ArrayList<>());
        AgentEngine engine = (a, ctx) -> {
            sessions.add(ctx.getSession());
            return CompletableFuture.completedFuture(ok("ok", 1, 0, 0));
        };
        new Evaluator().run(engine, agent, dataset(
                new EvalDataset.Case("c1", Map.of("text", "q1"), List.of(), List.of()),
                new EvalDataset.Case("c2", Map.of("text", "q2"), List.of(), List.of())));
        assertEquals(2, sessions.size());
        assertNotNull(sessions.get(0));
        assertFalse(sessions.get(0) == sessions.get(1), "每个用例必须新 Session");
    }

    @Test
    void repeatsRunMultipleTimesAndFailFastOnFailure() {
        AtomicInteger calls = new AtomicInteger();
        AgentEngine engine = (a, ctx) -> {
            boolean fail = calls.incrementAndGet() == 2;
            return CompletableFuture.completedFuture(fail
                    ? AgentResult.builder().success(false).message("boom").build()
                    : ok("ok", 1, 0, 0));
        };
        EvalReport r = new Evaluator().run(engine, agent, dataset(
                new EvalDataset.Case("c1", Map.of("text", "q"), List.of(), List.of())),
                new Evaluator.Options(3, 1, 5000));
        assertEquals(0, r.passed(), "任一 repeat 失败即 FAIL");
        assertEquals(2, calls.get(), "失败后不再继续 repeat");
    }
}
