/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.workflow;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 工作流引擎：按依赖并行执行节点，失败按策略重试或整体失败。
 *
 * <p>执行模型：</p>
 * <ul>
 *   <li>每个节点 = 等待全部上游完成 → 执行自己（可重试）→ 把结果写进 {@link WorkflowState}；</li>
 *   <li>无依赖关系的节点天然并行（CompletableFuture 组合）；</li>
 *   <li>failFast=true 时任一节点失败，整体失败；false 时记录错误继续跑无依赖分支。</li>
 * </ul>
 *
 * <p>单节点超时由 {@link WorkflowNode#timeout()} 控制，超时按失败处理（可重试）。</p>
 *
 * @author devon
 */
public final class WorkflowEngine {

    /** 执行结果：状态快照 + 错误 + 耗时。 */
    public record WorkflowResult(String workflowId, boolean success,
                                 Map<String, Object> results,
                                 Map<String, String> errors,
                                 long elapsedMs) {
    }

    private final WorkflowCheckpointStore checkpoints;

    public WorkflowEngine() {
        this(null);
    }

    /** @param checkpoints 非空则：启动时跳过已完成节点，每完成一个节点落一次 */
    public WorkflowEngine(WorkflowCheckpointStore checkpoints) {
        this.checkpoints = checkpoints;
    }

    public CompletableFuture<WorkflowResult> run(WorkflowDefinition def, Map<String, Object> input) {
        long t0 = System.currentTimeMillis();
        WorkflowState state = new WorkflowState(input);
        Map<String, CompletableFuture<Object>> futures = new ConcurrentHashMap<>();

        Map<String, Object> done = checkpoints == null ? Map.of() : checkpoints.load(def.id());
        for (WorkflowNode node : def.nodes()) {
            if (done.containsKey(node.id())) {
                state.put(node.id(), done.get(node.id()));
                futures.put(node.id(), CompletableFuture.completedFuture(done.get(node.id())));
                continue;
            }
            futures.put(node.id(), schedule(node, def, state, futures));
        }

        CompletableFuture<?>[] all = futures.values().toArray(new CompletableFuture[0]);
        return CompletableFuture.allOf(all)
                .handle((ignored, error) -> {
                    boolean ok = error == null && state.errors().isEmpty();
                    if (error != null && state.errors().isEmpty()) {
                        state.error("_workflow", String.valueOf(error.getMessage()));
                    }
                    return new WorkflowResult(def.id(), ok, state.results(), state.errors(),
                            System.currentTimeMillis() - t0);
                });
    }

    private CompletableFuture<Object> schedule(WorkflowNode node, WorkflowDefinition def,
                                               WorkflowState state,
                                               Map<String, CompletableFuture<Object>> futures) {
        CompletableFuture<?>[] deps = node.dependsOn().stream()
                .map(futures::get)
                .filter(f -> f != null)
                .toArray(CompletableFuture[]::new);

        return CompletableFuture.allOf(deps)
                .thenCompose(v -> node.shouldRun(state)
                        ? attempt(node, state, 0)
                        : CompletableFuture.completedFuture(WorkflowState.SKIP))
                .orTimeout(node.timeout().toMillis(), TimeUnit.MILLISECONDS)
                .thenApply(value -> {
                    state.put(node.id(), value);
                    if (checkpoints != null) {
                        checkpoints.save(def.id(), node.id(), value);
                    }
                    return value;
                })
                .exceptionally(error -> {
                    String msg = rootMessage(error);
                    state.error(node.id(), msg);
                    if (def.failFast()) {
                        throw new java.util.concurrent.CompletionException(msg, error);
                    }
                    return null;
                });
    }

    private CompletableFuture<Object> attempt(WorkflowNode node, WorkflowState state, int attempt) {
        CompletableFuture<Object> future;
        try {
            future = node.execute(state);
        } catch (RuntimeException e) {
            future = CompletableFuture.failedFuture(e);
        }
        return future.handle((value, error) -> {
            if (error == null) {
                return CompletableFuture.completedFuture(value);
            }
            if (attempt < node.maxRetries()) {
                return attempt(node, state, attempt + 1);
            }
            return CompletableFuture.failedFuture(error);
        }).thenCompose(f -> f);
    }

    private String rootMessage(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getMessage() == null ? cur.getClass().getSimpleName() : cur.getMessage();
    }
}
