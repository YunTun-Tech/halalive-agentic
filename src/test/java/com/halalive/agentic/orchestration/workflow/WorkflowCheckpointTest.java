package com.halalive.agentic.orchestration.workflow;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 检查点续跑：已完成节点不重跑，跳过节点不记录。
 */
class WorkflowCheckpointTest {

    @Test
    void resumeSkipsCompletedNodes() {
        InMemoryWorkflowCheckpointStore store = new InMemoryWorkflowCheckpointStore();
        AtomicInteger ranA = new AtomicInteger();

        WorkflowNode a = WorkflowNode.of("a", Set.of(), st -> {
            ranA.incrementAndGet();
            return CompletableFuture.completedFuture("A-" + ranA.get());
        });
        WorkflowNode b = WorkflowNode.of("b", Set.of("a"), st ->
                CompletableFuture.completedFuture("B"));
        WorkflowDefinition def = new WorkflowDefinition("chain", List.of(a, b), false);

        WorkflowEngine.WorkflowResult first = new WorkflowEngine(store).run(def, Map.of()).join();
        assertTrue(first.success());
        assertEquals(Map.of("a", "A-1", "b", "B"), store.load("chain"));

        WorkflowEngine.WorkflowResult second = new WorkflowEngine(store).run(def, Map.of()).join();
        assertTrue(second.success());
        assertEquals(1, ranA.get(), "已完成节点不重跑");
        assertEquals("A-1", second.results().get("a"));
        assertEquals("B", second.results().get("b"));
    }

    @Test
    void failedNodeIsRetriedOnResume() {
        InMemoryWorkflowCheckpointStore store = new InMemoryWorkflowCheckpointStore();
        AtomicInteger attempts = new AtomicInteger();

        WorkflowNode a = WorkflowNode.of("a", Set.of(), st ->
                CompletableFuture.completedFuture("A"));
        WorkflowNode b = WorkflowNode.of("b", Set.of("a"), st -> {
            if (attempts.incrementAndGet() == 1) {
                return CompletableFuture.failedFuture(new IllegalStateException("temporary"));
            }
            return CompletableFuture.completedFuture("B");
        });
        WorkflowDefinition def = new WorkflowDefinition("retry", List.of(a, b), false);

        WorkflowEngine.WorkflowResult first = new WorkflowEngine(store).run(def, Map.of()).join();
        assertFalse(first.success());
        assertFalse(store.load("retry").containsKey("b"), "失败节点不记检查点");

        WorkflowEngine.WorkflowResult second = new WorkflowEngine(store).run(def, Map.of()).join();
        assertTrue(second.success());
        assertEquals(2, attempts.get(), "失败节点重试");
        assertEquals("B", second.results().get("b"));
    }

    @Test
    void skippedNodesAreNotCheckpointed() {
        InMemoryWorkflowCheckpointStore store = new InMemoryWorkflowCheckpointStore();
        WorkflowNode check = WorkflowNode.of("check", Set.of(), st ->
                CompletableFuture.completedFuture("no"));
        WorkflowNode branch = WorkflowNode.conditional("branch", Set.of("check"),
                st -> false, st -> CompletableFuture.completedFuture("ran"));

        WorkflowEngine.WorkflowResult result = new WorkflowEngine(store)
                .run(new WorkflowDefinition("skip", List.of(check, branch)), Map.of()).join();

        assertTrue(result.success());
        assertFalse(store.load("skip").containsKey("branch"), "SKIP 不写检查点，便于下次条件变化时重评");
    }
}
