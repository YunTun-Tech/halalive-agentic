package com.halalive.agentic.orchestration.workflow;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工作流：依赖顺序、并行、重试、失败策略、DAG 校验。
 */
class WorkflowEngineTest {

    private final WorkflowEngine engine = new WorkflowEngine();

    @Test
    void runsInDependencyOrderAndSharesState() {
        List<String> order = new CopyOnWriteArrayList<>();
        List<WorkflowNode> nodes = List.of(
                WorkflowNode.of("fetch", Set.of(), st -> {
                    order.add("fetch");
                    return CompletableFuture.completedFuture("raw");
                }),
                WorkflowNode.of("clean", Set.of("fetch"), st -> {
                    order.add("clean");
                    return CompletableFuture.completedFuture(st.get("fetch") + "-clean");
                }),
                WorkflowNode.of("save", Set.of("clean"), st -> {
                    order.add("save");
                    return CompletableFuture.completedFuture(st.get("clean") + "-saved");
                }));

        WorkflowEngine.WorkflowResult result = engine.run(new WorkflowDefinition("etl", nodes), Map.of()).join();

        assertTrue(result.success());
        assertEquals(List.of("fetch", "clean", "save"), order);
        assertEquals("raw-clean-saved", result.results().get("save"));
    }

    @Test
    void independentNodesRunInParallel() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger maxConcurrent = new AtomicInteger();
        List<WorkflowNode> nodes = List.of(
                slow("a", running, maxConcurrent),
                slow("b", running, maxConcurrent),
                slow("c", running, maxConcurrent));

        WorkflowEngine.WorkflowResult result = engine.run(new WorkflowDefinition("parallel", nodes), Map.of()).join();

        assertTrue(result.success());
        assertEquals(3, result.results().size());
        assertTrue(maxConcurrent.get() >= 2, "无依赖节点应并行，实测最大并发=" + maxConcurrent.get());
    }

    @Test
    void retrySucceedsAfterTransientFailures() {
        AtomicInteger attempts = new AtomicInteger();
        WorkflowNode flaky = WorkflowNode.retryable("flaky", Set.of(), 2, st -> {
            int n = attempts.incrementAndGet();
            if (n < 3) {
                return CompletableFuture.failedFuture(new IllegalStateException("boom " + n));
            }
            return CompletableFuture.completedFuture("ok after " + n);
        });

        WorkflowEngine.WorkflowResult result = engine.run(new WorkflowDefinition("retry", List.of(flaky)), Map.of()).join();

        assertTrue(result.success());
        assertEquals(3, attempts.get());
        assertEquals("ok after 3", result.results().get("flaky"));
    }

    @Test
    void failFastStopsAndReportsError() {
        WorkflowNode boom = WorkflowNode.of("boom", Set.of(), st ->
                CompletableFuture.failedFuture(new IllegalStateException("downstream broken")));
        WorkflowNode after = WorkflowNode.of("after", Set.of("boom"), st ->
                CompletableFuture.completedFuture("never"));

        WorkflowEngine.WorkflowResult result = engine.run(
                new WorkflowDefinition("fail", List.of(boom, after), true), Map.of()).join();

        assertFalse(result.success());
        assertEquals("downstream broken", result.errors().get("boom"));
        assertFalse(result.results().containsKey("after"), "上游失败，下游不执行");
    }

    @Test
    void nonFailFastKeepsOtherBranches() {
        WorkflowNode boom = WorkflowNode.of("boom", Set.of(), st ->
                CompletableFuture.failedFuture(new IllegalStateException("x")));
        WorkflowNode other = WorkflowNode.of("other", Set.of(), st ->
                CompletableFuture.completedFuture("fine"));

        WorkflowEngine.WorkflowResult result = engine.run(
                new WorkflowDefinition("tolerant", List.of(boom, other), false), Map.of()).join();

        assertFalse(result.success());
        assertEquals("fine", result.results().get("other"));
        assertTrue(result.errors().containsKey("boom"));
    }

    @Test
    void invalidDefinitionsFailAtConstruction() {
        WorkflowNode a = WorkflowNode.of("a", Set.of("ghost"), st ->
                CompletableFuture.completedFuture("x"));
        assertThrows(IllegalArgumentException.class,
                () -> new WorkflowDefinition("bad", List.of(a)), "未知依赖");

        WorkflowNode x = WorkflowNode.of("x", Set.of("y"), st -> CompletableFuture.completedFuture(1));
        WorkflowNode y = WorkflowNode.of("y", Set.of("x"), st -> CompletableFuture.completedFuture(2));
        assertThrows(IllegalArgumentException.class,
                () -> new WorkflowDefinition("cycle", List.of(x, y)), "成环");

        WorkflowNode dup1 = WorkflowNode.of("dup", Set.of(), st -> CompletableFuture.completedFuture(1));
        WorkflowNode dup2 = WorkflowNode.of("dup", Set.of(), st -> CompletableFuture.completedFuture(2));
        assertThrows(IllegalArgumentException.class,
                () -> new WorkflowDefinition("dup", List.of(dup1, dup2)), "重复 id");
    }

    @Test
    void topologicalOrderIsStable() {
        WorkflowNode a = WorkflowNode.of("a", Set.of(), st -> CompletableFuture.completedFuture(1));
        WorkflowNode b = WorkflowNode.of("b", Set.of("a"), st -> CompletableFuture.completedFuture(1));
        WorkflowNode c = WorkflowNode.of("c", Set.of("a"), st -> CompletableFuture.completedFuture(1));
        WorkflowNode d = WorkflowNode.of("d", Set.of("b", "c"), st -> CompletableFuture.completedFuture(1));

        List<String> order = new WorkflowDefinition("dag", List.of(a, b, c, d)).topologicalOrder();

        assertEquals(0, order.indexOf("a"));
        assertEquals(3, order.indexOf("d"));
        assertTrue(order.indexOf("b") > order.indexOf("a"));
        assertTrue(order.indexOf("c") > order.indexOf("a"));
    }

    private WorkflowNode slow(String id, AtomicInteger running, AtomicInteger maxConcurrent) {
        return WorkflowNode.of(id, Set.of(), st -> CompletableFuture.supplyAsync(() -> {
            int now = running.incrementAndGet();
            maxConcurrent.accumulateAndGet(now, Math::max);
            try {
                Thread.sleep(80);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            running.decrementAndGet();
            return id + "-done";
        }));
    }
}
